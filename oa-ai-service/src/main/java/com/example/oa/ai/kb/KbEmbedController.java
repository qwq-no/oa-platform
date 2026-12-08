package com.example.oa.ai.kb;

import com.example.oa.ai.kb.embed.EmbeddingModel;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本向量化（B49）。business 只在两处调用：导入时批量、查询时单条。
 * <p>
 * <b>模型缺失必须回 503 而不是 500/200</b>：
 * <ul>
 *   <li>500 会让 business 以为"服务坏了"，其实只是本机没下模型（clone 后没跑下载脚本）；</li>
 *   <li>200 + 空向量更糟：余弦全 0，看起来像"库里没有相关内容"，问题会被误判成语料缺失。</li>
 * </ul>
 * business 收到非 2xx 就退回纯 BM25 并打 WARN。
 */
@Slf4j
@RestController
@RequestMapping("/kb")
@RequiredArgsConstructor
public class KbEmbedController {

    /** 一批上限：与任务书一致，business 侧按同一口径拆分。 */
    static final int MAX_BATCH = 32;
    /** 单条上限：512 token 已经截断，这里只防"一次塞 10 万字"把请求体撑爆。 */
    static final int MAX_CHARS = 4000;

    private final EmbeddingModel embeddingModel;

    @PostMapping("/embed")
    public ResponseEntity<Result<KbEmbedResponse>> embed(@RequestBody(required = false) KbEmbedRequest request) {
        List<String> texts = request == null || request.getTexts() == null ? List.of() : request.getTexts();
        if (texts.isEmpty()) {
            return ResponseEntity.badRequest().body(Result.error("texts 不能为空"));
        }
        if (texts.size() > MAX_BATCH) {
            return ResponseEntity.badRequest()
                    .body(Result.error("单批最多 " + MAX_BATCH + " 条，收到 " + texts.size()));
        }
        if (!embeddingModel.available()) {
            log.warn("embedding 请求被拒：模型不可用（{}）", embeddingModel.unavailableMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Result.error(embeddingModel.unavailableMessage()));
        }

        long startedAt = System.nanoTime();
        List<String> cleaned = new ArrayList<>(texts.size());
        for (String text : texts) {
            cleaned.add(text == null ? "" : truncate(text));
        }
        List<float[]> vectors = embeddingModel.embedAll(cleaned);

        KbEmbedResponse response = new KbEmbedResponse();
        response.setVectors(vectors);
        response.setDim(embeddingModel.dim());
        response.setModel(embeddingModel.modelName());
        response.setVersion(embeddingModel.version());
        response.setElapsedMs((System.nanoTime() - startedAt) / 1_000_000);
        return ResponseEntity.ok(Result.success(response));
    }

    private static String truncate(String text) {
        return text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS);
    }
}
