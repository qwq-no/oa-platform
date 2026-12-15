package com.example.oa.ai.act;

import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B72：模型正文 → 结构化动作；不可信输出必须降级成 clarify，绝不猜参数。 */
class AiActProtocolTest {

    @Test
    void parses_action_with_params() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("""
                {"actionType":"leave.apply","params":{"leaveType":"annual","startDate":"2027-12-01","endDate":"2027-12-02"},"clarify":""}
                """, response);
        assertEquals("leave.apply", response.getActionType());
        assertEquals("annual", response.getParams().get("leaveType"));
        assertNull(response.getClarify());
    }

    @Test
    void strips_code_fence_and_explanation() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("好的，结果如下：\n```json\n{\"actionType\":\"approval.batch\",\"params\":{}}\n```\n以上。",
                response);
        assertEquals("approval.batch", response.getActionType());
    }

    @Test
    void unknown_action_becomes_clarify() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("{\"actionType\":\"sql.exec\",\"params\":{},\"clarify\":\"\"}", response);
        assertNull(response.getActionType());
        assertNotNull(response.getClarify());
        assertTrue(response.getClarify().contains("动作"));
    }

    @Test
    void invalid_json_becomes_clarify() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("我不太确定", response);
        assertNull(response.getActionType());
        assertTrue(response.getClarify().contains("JSON"));
    }

    @Test
    void revise_keeps_only_valid_patches() {
        AiActReviseResponse response = new AiActReviseResponse();
        AiActProtocol.fillRevise("""
                {"patch":[
                  {"stepNo":2,"action":"approval.batch","params":{"items":[{"leaveId":"L1","decision":"approve"}]},"rationale":"改为通过"},
                  {"stepNo":0,"action":"notice.publish"},
                  {"rationale":"没有步号"}
                ]}
                """, response);
        assertEquals(1, response.getPatch().size());
        assertEquals(2, response.getPatch().get(0).getStepNo());
        assertEquals("改为通过", response.getPatch().get(0).getRationale());
    }

    @Test
    void revise_without_patch_returns_empty() {
        AiActReviseResponse response = new AiActReviseResponse();
        AiActProtocol.fillRevise("{\"nothing\":1}", response);
        assertNotNull(response.getPatch());
        assertTrue(response.getPatch().isEmpty());
    }

    @Test
    void route_act() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"act\"}", response);
        assertEquals("act", response.getKind());
    }

    @Test
    void route_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"ask\"}", response);
        assertEquals("ask", response.getKind());
    }

    @Test
    void route_invalid_kind_becomes_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"execute\"}", response);
        assertEquals("ask", response.getKind());
    }

    @Test
    void route_strips_code_fence() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("好的：\n```json\n{\"kind\":\"act\"}\n```", response);
        assertEquals("act", response.getKind());
    }

    @Test
    void route_empty_content_becomes_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("", response);
        assertEquals("ask", response.getKind());
    }
}
