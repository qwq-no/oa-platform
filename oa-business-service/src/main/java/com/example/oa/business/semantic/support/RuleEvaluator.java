package com.example.oa.business.semantic.support;

import com.example.oa.business.semantic.entity.SemanticRule;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 规则求值（{@code D-23}）。顺序是<b>确定性</b>的，同样的输入连跑两次结果与顺序完全一致：
 * <ol>
 *   <li>过滤：enabled=1 且在生效区间内（{@code effective_from/to}）；</li>
 *   <li>求 when：先算出哪些规则命中——"被其它<b>命中</b>规则 supersedes 点名"才有资格剔除旧规；</li>
 *   <li>剔除：记录 {@code suppressed:[{key, by, reason}]}；</li>
 *   <li>排序：exception → constraint → 其余按 priority 降 / effective_from 新 / rule_key 字典序；</li>
 *   <li>求值：按序输出命中项，{@code exception} 命中即终局；</li>
 *   <li>取严：多条 requirement 同时命中时，审批级数多者胜出（explain 注明）。</li>
 * </ol>
 */
public final class RuleEvaluator {

    /** 排序权重：exception 最先，constraint 其次，requirement 最后。 */
    private static final Map<String, Integer> KIND_RANK = Map.of("exception", 0, "constraint", 1, "requirement", 2);

    private RuleEvaluator() {
    }

    public record Hit(String key, String label, boolean matched, String conclusion,
                      String source, String kind, int priority, List<String> require) {
    }

    public record Suppressed(String key, String by, String reason) {
    }

    public record Conflict(String keyA, String keyB, String whenText,
                           String conclusionA, String conclusionB) {
    }

    public record Evaluation(List<Hit> hits, List<Suppressed> suppressed,
                             Hit strictest, String strictestNote) {
    }

    public static Evaluation evaluate(List<SemanticRule> rules, Map<String, Object> vars,
                                      LocalDate today, Collection<String> wanted) {
        List<SemanticRule> active = new ArrayList<>();
        for (SemanticRule rule : rules) {
            if (!isActive(rule, today)) {
                continue;
            }
            if (wanted != null && !wanted.isEmpty() && !wanted.contains(rule.getRuleKey())) {
                continue;
            }
            active.add(rule);
        }
        if (wanted != null && !wanted.isEmpty()) {
            for (String key : wanted) {
                boolean found = active.stream().anyMatch(r -> key.equals(r.getRuleKey()));
                if (!found) {
                    throw new SemanticRequestException("未知或未生效的规则：" + key);
                }
            }
        }

        Map<String, SemanticRule> byKey = new LinkedHashMap<>();
        Map<String, Boolean> matched = new LinkedHashMap<>();
        Map<String, Map<String, Object>> whens = new LinkedHashMap<>();
        for (SemanticRule rule : active) {
            Map<String, Object> when = Json.read(rule.getWhenJson(), Map.class);
            whens.put(rule.getRuleKey(), when == null ? Map.of() : when);
            matched.put(rule.getRuleKey(), RuleDsl.eval(when, vars));
            byKey.put(rule.getRuleKey(), rule);
        }

        List<Suppressed> suppressed = new ArrayList<>();
        Set<String> suppressedKeys = new LinkedHashSet<>();
        for (SemanticRule rule : active) {
            if (!Boolean.TRUE.equals(matched.get(rule.getRuleKey()))) {
                continue;
            }
            for (String target : supersedesOf(rule)) {
                if (!byKey.containsKey(target) || target.equals(rule.getRuleKey())
                        || !suppressedKeys.add(target)) {
                    continue;
                }
                suppressed.add(new Suppressed(target, rule.getRuleKey(),
                        "被「" + rule.getLabelZh() + "」显式覆盖"));
            }
        }

        List<SemanticRule> ordered = new ArrayList<>();
        for (SemanticRule rule : active) {
            if (!suppressedKeys.contains(rule.getRuleKey())) {
                ordered.add(rule);
            }
        }
        ordered.sort(ORDER);

        List<Hit> hits = new ArrayList<>();
        Hit strictest = null;
        int matchedRequirements = 0;
        Set<Integer> requireSizes = new LinkedHashSet<>();
        for (SemanticRule rule : ordered) {
            boolean hit = Boolean.TRUE.equals(matched.get(rule.getRuleKey()));
            Map<String, Object> then = Json.read(rule.getThenJson(), Map.class);
            Hit h = new Hit(rule.getRuleKey(), rule.getLabelZh(), hit, RuleText.thenText(then),
                    rule.getSource(), rule.getKind(), rule.getPriority(), requireOf(then));
            hits.add(h);
            if (!hit) {
                continue;
            }
            if ("exception".equals(rule.getKind())) {
                break;
            }
            if ("requirement".equals(rule.getKind())) {
                matchedRequirements++;
                requireSizes.add(h.require().size());
                if (strictest == null || stricter(h, strictest)) {
                    strictest = h;
                }
            }
        }

        String note = null;
        if (matchedRequirements > 1 && requireSizes.size() > 1) {
            note = "同类叠加：" + matchedRequirements + " 条 requirement 同时命中，按更严格（"
                    + strictest.key() + "，需 " + strictest.require().size() + " 级）执行";
        }
        return new Evaluation(hits, suppressed, strictest, note);
    }

    /** 当前库里"可能冲突但未声明覆盖"的规则对（只读诊断，不阻断）。 */
    public static List<Conflict> conflicts(List<SemanticRule> rules) {
        Map<String, List<SemanticRule>> groups = new LinkedHashMap<>();
        for (SemanticRule rule : rules) {
            if (rule.getEnabled() == null || rule.getEnabled() == 0) {
                continue;
            }
            Map<String, Object> when = Json.read(rule.getWhenJson(), Map.class);
            groups.computeIfAbsent(Json.canonical(when), k -> new ArrayList<>()).add(rule);
        }
        List<Conflict> conflicts = new ArrayList<>();
        for (List<SemanticRule> group : groups.values()) {
            for (int i = 0; i < group.size(); i++) {
                for (int j = i + 1; j < group.size(); j++) {
                    SemanticRule a = group.get(i);
                    SemanticRule b = group.get(j);
                    if (Objects.equals(Json.canonical(Json.read(a.getThenJson(), Map.class)),
                            Json.canonical(Json.read(b.getThenJson(), Map.class)))) {
                        continue;
                    }
                    if (supersedesOf(a).contains(b.getRuleKey()) || supersedesOf(b).contains(a.getRuleKey())) {
                        continue;
                    }
                    conflicts.add(new Conflict(a.getRuleKey(), b.getRuleKey(),
                            RuleText.whenText(Json.read(a.getWhenJson(), Map.class)),
                            RuleText.thenText(Json.read(a.getThenJson(), Map.class)),
                            RuleText.thenText(Json.read(b.getThenJson(), Map.class))));
                }
            }
        }
        return conflicts;
    }

    /** 导入期校验：有任何一对冲突就拒绝导入，不许静默按优先级挑一个。 */
    public static void assertNoConflict(List<SemanticRule> rules) {
        List<Conflict> conflicts = conflicts(rules);
        if (!conflicts.isEmpty()) {
            StringBuilder sb = new StringBuilder("规则冲突，拒绝导入：");
            for (Conflict c : conflicts) {
                sb.append("\n  - ").append(c.keyA()).append(" 与 ").append(c.keyB())
                        .append(" 的 when 等价（").append(c.whenText()).append("），结论却是「")
                        .append(c.conclusionA()).append("」vs「").append(c.conclusionB())
                        .append("」，且没有任何一方声明 supersedes");
            }
            throw new SemanticConflictException(sb.toString());
        }
    }

    public static List<String> supersedesOf(SemanticRule rule) {
        if (rule.getSupersedes() == null || rule.getSupersedes().isBlank()) {
            return List.of();
        }
        List<String> list = Json.read(rule.getSupersedes(), List.class);
        return list == null ? List.of() : list.stream().map(String::valueOf).toList();
    }

    private static boolean stricter(Hit candidate, Hit current) {
        if (candidate.require().size() != current.require().size()) {
            return candidate.require().size() > current.require().size();
        }
        if (candidate.priority() != current.priority()) {
            return candidate.priority() > current.priority();
        }
        return candidate.key().compareTo(current.key()) < 0;
    }

    private static List<String> requireOf(Map<String, Object> then) {
        if (then == null) {
            return List.of();
        }
        Object require = then.get("require");
        if (require instanceof Collection<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private static boolean isActive(SemanticRule rule, LocalDate today) {
        if (rule.getEnabled() == null || rule.getEnabled() == 0) {
            return false;
        }
        if (rule.getEffectiveFrom() != null && today.isBefore(rule.getEffectiveFrom())) {
            return false;
        }
        return rule.getEffectiveTo() == null || !today.isAfter(rule.getEffectiveTo());
    }

    private static final Comparator<SemanticRule> ORDER = (a, b) -> {
        int rank = Integer.compare(KIND_RANK.getOrDefault(a.getKind(), 9),
                KIND_RANK.getOrDefault(b.getKind(), 9));
        if (rank != 0) {
            return rank;
        }
        int prio = Integer.compare(nullSafe(b.getPriority()), nullSafe(a.getPriority()));
        if (prio != 0) {
            return prio;
        }
        int from = compareDates(b.getEffectiveFrom(), a.getEffectiveFrom());
        if (from != 0) {
            return from;
        }
        return a.getRuleKey().compareTo(b.getRuleKey());
    };

    private static int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }

    private static int compareDates(LocalDate a, LocalDate b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return a.compareTo(b);
    }
}
