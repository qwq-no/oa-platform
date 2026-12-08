package com.example.oa.ai.kb;

import com.example.oa.ai.kb.embed.EmbeddingModel;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型缺失的降级契约（B49）：**503 + 明确 message**，既不是 500 也不是"200 + 空向量"。
 * 这里刻意把 model-path 指向不存在的目录，全程不加载 ONNX（测的是契约，不是模型）。
 */
class KbEmbedControllerTest {

    @TempDir
    Path tmp;

    private KbEmbedController controller() {
        EmbeddingModel model = new EmbeddingModel(
                tmp.resolve("no-such-model").toString(), "bge-small-zh-v1.5", "v1", 512, 512);
        return new KbEmbedController(model);
    }

    private static KbEmbedRequest request(String... texts) {
        KbEmbedRequest request = new KbEmbedRequest();
        request.setTexts(new ArrayList<>(List.of(texts)));
        return request;
    }

    @Test
    void 模型缺失返回503且消息含路径与文件名() {
        ResponseEntity<Result<KbEmbedResponse>> response = controller().embed(request("出差住宿标准"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertTrue(response.getBody().getMsg().contains("onnx_model.onnx"));
        assertTrue(response.getBody().getMsg().contains("ai.embed.model-path"));
        assertNull(response.getBody().getData());
    }

    @Test
    void 空文本列表返回400() {
        ResponseEntity<Result<KbEmbedResponse>> response = controller().embed(request());
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void 请求体为空返回400() {
        ResponseEntity<Result<KbEmbedResponse>> response = controller().embed(null);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(0, response.getBody().getCode());
    }

    @Test
    void 超过单批上限返回400且提示上限() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < KbEmbedController.MAX_BATCH + 1; i++) {
            many.add("text-" + i);
        }
        KbEmbedRequest request = new KbEmbedRequest();
        request.setTexts(many);
        ResponseEntity<Result<KbEmbedResponse>> response = controller().embed(request);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertTrue(response.getBody().getMsg().contains(String.valueOf(KbEmbedController.MAX_BATCH)));
    }
}
