package com.example.oa.business.feign;

import com.example.oa.common.dto.AiActParseRequest;
import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActQueryPlanRequest;
import com.example.oa.common.dto.AiActQueryPlanResponse;
import com.example.oa.common.dto.AiActReviseRequest;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteRequest;
import com.example.oa.common.dto.AiActRouteResponse;
import com.example.oa.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * B72：调用 ai-service 的动作解析 / 方案修订。
 * <p>
 * 单向依赖 business → ai；ai 不知道 planId，也不写任何表。
 */
@FeignClient(name = "oa-ai-service", path = "/ai/act", contextId = "aiActClient")
public interface AiActClient {

    @PostMapping("/parse")
    Result<AiActParseResponse> parse(@RequestBody AiActParseRequest request);

    @PostMapping("/revise")
    Result<AiActReviseResponse> revise(@RequestBody AiActReviseRequest request);

    /** B105：判断一句话是提问（ask）还是办事（act）。 */
    @PostMapping("/route")
    Result<AiActRouteResponse> route(@RequestBody AiActRouteRequest request);

    /** B121：把员工数据问题解析成受白名单约束的查询计划（不查库、不鉴权）。 */
    @PostMapping("/query-plan")
    Result<AiActQueryPlanResponse> queryPlan(@RequestBody AiActQueryPlanRequest request);
}
