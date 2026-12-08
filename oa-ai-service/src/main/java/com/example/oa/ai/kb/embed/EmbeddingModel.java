package com.example.oa.ai.kb.embed;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import com.example.oa.ai.support.AiCallException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 本地 embedding（B49）：ONNX `bge-small-zh-v1.5`，CLS 池化 + L2 归一化，进程内跑。
 * <p>
 * 三条刻意的设计：
 * <ol>
 *   <li><b>懒加载</b>：首次调用才建 session（实测 ~530ms）。ai 服务被别人当"字段配对"用时
 *       不该先付这 530ms，更不该因为没模型起不来；</li>
 *   <li><b>模型缺失 → 抛 {@code NOT_CONFIGURED}</b>，不抛 NPE、不静默返回零向量：
 *       调用方（business）要靠这个信号退回 BM25，而不是把零向量当"全都相关"；</li>
 *   <li><b>单条一条一条跑</b>：本地 4ms/条，拼 batch 的收益抵不上 pad 与长度排序的复杂度。</li>
 * </ol>
 * 线程安全：加载用双检锁，session 建好之后 ORT 的 {@code run} 本身可并发。
 */
@Slf4j
@Component
public class EmbeddingModel {

    private final String modelPath;
    private final String modelName;
    private final String version;
    private final int dim;
    private final int maxTokens;

    private final Object lock = new Object();
    private volatile Loaded loaded;

    private record Loaded(OrtEnvironment env, OrtSession session, BertWordPiece tokenizer,
                          boolean needsTokenType) {
    }

    public EmbeddingModel(@Value("${ai.embed.model-path:./data/models/bge-small-zh-v1.5}") String modelPath,
                          @Value("${ai.embed.model-name:bge-small-zh-v1.5}") String modelName,
                          @Value("${ai.embed.version:v1}") String version,
                          @Value("${ai.embed.dim:512}") int dim,
                          @Value("${ai.embed.max-tokens:512}") int maxTokens) {
        this.modelPath = modelPath;
        this.modelName = modelName;
        this.version = version;
        this.dim = dim;
        this.maxTokens = maxTokens;
    }

    public String modelName() {
        return modelName;
    }

    public String version() {
        return version;
    }

    public int dim() {
        return dim;
    }

    /** 模型在不在（不抛异常）。接口层用它决定 200 还是 503。 */
    public boolean available() {
        try {
            ensureLoaded();
            return true;
        } catch (AiCallException e) {
            return false;
        }
    }

    /** 缺失时的原话，供 503 响应体使用。 */
    public String unavailableMessage() {
        Path dir = Paths.get(modelPath).toAbsolutePath().normalize();
        return "embedding 模型缺失：" + dir + "（需要 onnx_model.onnx 与 vocab.txt；"
                + "配置项 ai.embed.model-path 可改路径，模型文件不入库）";
    }

    /**
     * 单条编码。空串/全空白 → 全 0 向量（调用方跳过，不进余弦）。
     */
    public float[] embed(String text) {
        Loaded l = ensureLoaded();
        if (text == null || text.isBlank()) {
            return new float[dim];
        }
        return infer(l, text);
    }

    /** 批量编码：逐条循环，保持入参顺序与长度一致。 */
    public List<float[]> embedAll(List<String> texts) {
        Loaded l = ensureLoaded();
        List<float[]> out = new ArrayList<>(texts.size());
        for (String text : texts) {
            out.add(text == null || text.isBlank() ? new float[dim] : infer(l, text));
        }
        return out;
    }

    private float[] infer(Loaded l, String text) {
        int[] ids = l.tokenizer().encode(text);
        long[] inputIds = new long[ids.length];
        long[] mask = new long[ids.length];
        long[] types = new long[ids.length];
        for (int i = 0; i < ids.length; i++) {
            inputIds[i] = ids[i];
            mask[i] = 1L;
        }
        long[] shape = {1, ids.length};
        try (OnnxTensor tIds = OnnxTensor.createTensor(l.env(), LongBuffer.wrap(inputIds), shape);
             OnnxTensor tMask = OnnxTensor.createTensor(l.env(), LongBuffer.wrap(mask), shape);
             OnnxTensor tTypes = OnnxTensor.createTensor(l.env(), LongBuffer.wrap(types), shape)) {
            Map<String, OnnxTensor> feed = new LinkedHashMap<>();
            feed.put("input_ids", tIds);
            feed.put("attention_mask", tMask);
            if (l.needsTokenType()) {
                feed.put("token_type_ids", tTypes);
            }
            try (OrtSession.Result result = l.session().run(feed)) {
                float[][][] hidden = (float[][][]) result.get(0).getValue();
                float[] vector = new float[hidden[0][0].length];
                // bge 系列是 CLS 池化：取第 1 个 token 的隐状态，再用 L2 归一化
                System.arraycopy(hidden[0][0], 0, vector, 0, vector.length);
                VectorMath.normalizeInPlace(vector);
                return vector;
            }
        } catch (Exception e) {
            throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX, "embedding 推理失败：" + e.getMessage());
        }
    }

    private Loaded ensureLoaded() {
        Loaded current = loaded;
        if (current != null) {
            return current;
        }
        synchronized (lock) {
            if (loaded != null) {
                return loaded;
            }
            Path dir = Paths.get(modelPath).toAbsolutePath().normalize();
            Path onnx = dir.resolve("onnx_model.onnx");
            Path vocab = dir.resolve("vocab.txt");
            if (!Files.isRegularFile(onnx) || !Files.isRegularFile(vocab)) {
                throw new AiCallException(AiCallException.Kind.NOT_CONFIGURED, unavailableMessage());
            }
            long startedAt = System.nanoTime();
            try {
                BertWordPiece tokenizer = new BertWordPiece(vocab, maxTokens);
                OrtEnvironment env = OrtEnvironment.getEnvironment();
                OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                options.setIntraOpNumThreads(4);
                OrtSession session;
                try {
                    session = env.createSession(onnx.toString(), options);
                } finally {
                    options.close();
                }
                Set<String> inputs = session.getInputNames();
                loaded = new Loaded(env, session, tokenizer, inputs.contains("token_type_ids"));
                log.info("embedding 模型已加载：{}（dim={}，{}ms，输入={}）",
                        modelName, dim, (System.nanoTime() - startedAt) / 1_000_000, inputs);
                return loaded;
            } catch (AiCallException e) {
                throw e;
            } catch (Exception e) {
                throw new AiCallException(AiCallException.Kind.NOT_CONFIGURED,
                        "embedding 模型加载失败：" + e.getMessage());
            }
        }
    }

    @PreDestroy
    public void close() {
        Loaded current = loaded;
        if (current == null) {
            return;
        }
        try {
            current.session().close();
        } catch (Exception e) {
            log.warn("关闭 ONNX session 失败：{}", e.getMessage());
        }
        loaded = null;
    }
}
