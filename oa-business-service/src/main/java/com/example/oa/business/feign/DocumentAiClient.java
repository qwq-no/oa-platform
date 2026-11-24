package com.example.oa.business.feign;

import com.example.oa.common.dto.MatchRequest;
import com.example.oa.common.dto.MatchResponse;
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
}
