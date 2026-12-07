package com.example.oa.business.feign;

import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.dto.MatchRequest;
import com.example.oa.common.dto.MatchResponse;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
import com.example.oa.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 调用 ai-service 的语义配对接口。
 * <p>
 * 单向依赖：business → ai。ai 不反向调用，也不访问数据库。
 */
@FeignClient(name = "oa-ai-service", path = "/extract", contextId = "documentAiClient")
public interface DocumentAiClient {

    @PostMapping("/match")
    Result<MatchResponse> match(@RequestBody MatchRequest request);

    /**
     * 批量生成英文键建议（B23）：一次最多 50 个标签。
     * ai-service 侧已按置信度 ≥ 80 与格式规则清洗，business 拿到的都是可用条目。
     */
    @PostMapping("/suggest-keys")
    Result<SuggestKeysResponse> suggestKeys(@RequestBody SuggestKeysRequest request);

    /**
     * 文本摘录（B34）：从一段原文里按字段摘值；只许摘录、不许改写。
     */
    @PostMapping("/extract-text")
    Result<ExtractTextResponse> extractText(@RequestBody ExtractTextRequest request);
}
