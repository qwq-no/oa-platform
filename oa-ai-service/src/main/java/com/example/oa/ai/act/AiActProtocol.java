package com.example.oa.ai.act;

import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActPatch;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * B72：动作解析 / 修订的 JSON 协议；B105 增加「问 or 办」路由结果解析。
 * <p>
 * 只做三件事：剥代码围栏、解析 JSON、把结果收敛成**调用方可以直接判空**的结构。
 * 模型输出不可信：动作不在白名单、参数不是对象、patch 步号缺失，一律降级成 clarify / 空 patch，
 * 由 business 侧再校验一遍（plans/71 §六「绝不猜参数」）。
 */
public final class AiActProtocol {

    /** 唯一白名单，与 business 侧 ActionRegistry 保持一致。 */
    public static final Set<String> ACTION_TYPES = Set.of(
            "leave.apply", "leave.cancel", "approval.batch", "notice.publish");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AiActProtocol() {
    }

    /** 解析 `POST /ai/act/parse` 的正文；失败时写 clarify，不抛异常。 */
    public static void fillParse(String content, AiActParseResponse response) {
        JsonNode node = read(content);
        if (node == null) {
            response.setClarify("解析结果不是合法 JSON，请换个说法");
            return;
        }
        String actionType = text(node, "actionType");
        String clarify = text(node, "clarify");
        if (actionType == null || actionType.isBlank() || !ACTION_TYPES.contains(actionType)) {
            response.setActionType(null);
            response.setClarify(clarify == null || clarify.isBlank()
                    ? "没听出要执行哪个动作（支持：提交请假、撤回请假、批量审批、发通知）"
                    : clarify);
            return;
        }
        response.setActionType(actionType);
        response.setParams(map(node.get("params")));
        response.setClarify(clarify == null || clarify.isBlank() ? null : clarify);
    }

    /** 解析 `POST /ai/act/revise` 的正文；失败时返回空 patch（business 报「没听懂怎么改」）。 */
    public static void fillRevise(String content, AiActReviseResponse response) {
        JsonNode node = read(content);
        JsonNode patchNode = node == null ? null : node.get("patch");
        if (patchNode == null || !patchNode.isArray()) {
            response.setPatch(List.of());
            return;
        }
        List<AiActPatch> patches = new ArrayList<>();
        for (JsonNode item : patchNode) {
            if (item == null || !item.isObject()) {
                continue;
            }
            Integer stepNo = item.hasNonNull("stepNo") && item.get("stepNo").canConvertToInt()
                    ? item.get("stepNo").asInt() : null;
            if (stepNo == null || stepNo < 1) {
                continue;
            }
            AiActPatch patch = new AiActPatch();
            patch.setStepNo(stepNo);
            String action = text(item, "action");
            patch.setAction(action == null || action.isBlank() ? null : action);
            patch.setParams(map(item.get("params")));
            patch.setRationale(text(item, "rationale"));
            patches.add(patch);
        }
        response.setPatch(patches);
    }

    /**
     * B105：解析 `POST /ai/act/route` 的正文——只认 {@code act}，其余（非法值/空内容/不是 JSON）一律当 {@code ask}。
     * <p>
     * 降级是安全的：误判成提问只会走知识库检索，不产生任何写操作。
     */
    public static void fillRoute(String content, AiActRouteResponse response) {
        JsonNode node = read(content);
        String kind = node == null ? null : text(node, "kind");
        response.setKind("act".equals(kind) ? "act" : "ask");
    }

    /** 从模型正文里抽 JSON：容忍 ```json 围栏与前后解释文字。 */
    static JsonNode read(String content) {
        if (content == null) {
            return null;
        }
        String cleaned = stripFence(content.trim());
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return MAPPER.readTree(cleaned.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static String stripFence(String value) {
        if (!value.startsWith("```")) {
            return value;
        }
        int firstLine = value.indexOf('\n');
        if (firstLine < 0) {
            return value;
        }
        String body = value.substring(firstLine + 1);
        int fence = body.lastIndexOf("```");
        return fence >= 0 ? body.substring(0, fence) : body;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Map<String, Object> map(JsonNode node) {
        if (node == null || !node.isObject()) {
            return new LinkedHashMap<>();
        }
        return MAPPER.convertValue(node, MAPPER.getTypeFactory()
                .constructMapType(LinkedHashMap.class, String.class, Object.class));
    }
}
