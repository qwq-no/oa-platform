package com.example.oa.business.agent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * B72：审批类动作的「事实 → 建议」规则表——**纯函数，0 次模型调用**。
 * <p>
 * 三条硬规则（plans/71 §四 4.5、§六）：
 * <ol>
 *   <li>只谈事实：额度够不够、时间冲不冲突、材料齐不齐、审批链能不能确认；</li>
 *   <li>不判断「急不急」、不评价人——这些交给人在原文里自己看；</li>
 *   <li>事实不足一律 {@code needs_human}（转人工），<b>不表态、不执行</b>。</li>
 * </ol>
 * 原因文案由事实模板拼接，模型不参与；因此同一份事实永远得到同一句话，可核对。
 */
public final class ApprovalAdvisor {

    public static final String APPROVE = "approve";
    public static final String REJECT = "reject";
    public static final String NEEDS_HUMAN = "needs_human";

    /** 制度要求材料、但系统没有附件字段的假期类型（→ 事实不足，转人工）。 */
    private static final java.util.Map<String, String> MATERIALS = java.util.Map.of(
            "sick", "病假条",
            "marriage", "结婚证");

    private ApprovalAdvisor() {
    }

    /**
     * 一次判定的输入：都是**客观事实**，{@code null} 表示查不到/不适用。
     */
    public record Facts(
            String leaveId,
            String employeeName,
            String departmentName,
            String leaveType,
            double days,
            String startDate,
            String endDate,
            String reason,
            BigDecimal annualRemaining,
            String conflictId,
            String conflictRange,
            boolean chainComplete,
            String chainProblem) {
    }

    /** 判定结果：{@code decision} + 给用户看的可核对原因 + 事实数组（原文快照用）。 */
    public record Advice(String decision, String rationale, List<String> facts, String error) {
    }

    public static String materialsFor(String leaveType) {
        return MATERIALS.get(leaveType);
    }

    public static Advice advise(Facts f) {
        List<String> facts = new ArrayList<>();
        facts.add("假期类型：" + leaveTypeLabel(f.leaveType()));
        facts.add("请假天数：" + plain(f.days()) + " 天（" + f.startDate() + " ~ " + f.endDate() + "）");
        if (f.annualRemaining() != null) {
            facts.add("年假余额：" + plain(f.annualRemaining().doubleValue()) + " 天");
        }
        if (f.conflictId() != null) {
            facts.add("时间冲突单：" + f.conflictId() + "（" + f.conflictRange() + "）");
        }
        if (!f.chainComplete()) {
            facts.add("审批链：无法确认（" + f.chainProblem() + "）");
            return new Advice(NEEDS_HUMAN, "审批链不完整：" + f.chainProblem() + "，请人工核对", facts,
                    "审批链不完整：" + f.chainProblem());
        }
        String material = materialsFor(f.leaveType());
        if (material != null) {
            facts.add("制度材料：" + material + "（系统无附件字段，无法核对）");
            return new Advice(NEEDS_HUMAN,
                    "该假期类型需《" + material + "》，系统没有附件字段、无法核对材料，转人工", facts,
                    "制度要求《" + material + "》，但系统无附件字段，请人工核对材料");
        }
        if (f.conflictId() != null) {
            return new Advice(REJECT,
                    "与已有请假时间冲突：" + f.conflictId() + "（" + f.conflictRange() + "）", facts, null);
        }
        if ("annual".equals(f.leaveType())) {
            if (f.annualRemaining() == null) {
                return new Advice(NEEDS_HUMAN, "年假余额查不到（未建账），请人工核对", facts,
                        "年假余额查不到");
            }
            if (BigDecimal.valueOf(f.days()).compareTo(f.annualRemaining()) > 0) {
                return new Advice(REJECT,
                        "年假余额 " + plain(f.annualRemaining().doubleValue()) + " 天 < 本次 "
                                + plain(f.days()) + " 天", facts, null);
            }
            return new Advice(APPROVE,
                    "年假余额 " + plain(f.annualRemaining().doubleValue()) + " 天 ≥ 本次 "
                            + plain(f.days()) + " 天；无时间冲突", facts, null);
        }
        return new Advice(APPROVE, leaveTypeLabel(f.leaveType()) + "无需额度；无时间冲突；审批链完整", facts,
                null);
    }

    public static String leaveTypeLabel(String leaveType) {
        if (leaveType == null) {
            return "未知假期";
        }
        return switch (leaveType) {
            case "annual" -> "年假";
            case "sick" -> "病假";
            case "personal" -> "事假";
            case "marriage" -> "婚假";
            default -> leaveType;
        };
    }

    /** 5 天而不是 5.0 天；0.5 保留一位。 */
    public static String plain(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.format("%.1f", value);
    }
}
