package com.example.oa.business.kb.support;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 引用校验（B48 第五步）。
 * <p>
 * 模型给的引用一律当作<b>不可信输入</b>：只能取候选集合的子集。两种非法情况都当剔除：
 * 编造的 id（不在候选里）、重复 id。
 * <p>
 * 单独成类是因为它是"宁可拒答"这条原则的落点：剔除后为空就必须拒答（ALL_INVALID_CITATION），
 * 不许把没有引用的答案当正常答案返回。
 */
public final class CitationChecker {

    private CitationChecker() {
    }

    /** 保留候选集合内的引用，去重保序。 */
    public static List<Long> valid(Collection<Long> citations, Collection<Long> candidateIds) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        Set<Long> allowed = candidateIds == null ? Set.of() : new LinkedHashSet<>(candidateIds);
        Set<Long> out = new LinkedHashSet<>();
        for (Long citation : citations) {
            if (citation != null && allowed.contains(citation)) {
                out.add(citation);
            }
        }
        return new ArrayList<>(out);
    }

    /** 有正文却一条引用都不合法：这是必须拒答的硬条件。 */
    public static boolean mustRefuse(String answer, List<Long> validCitations) {
        return answer != null && !answer.isBlank()
                && (validCitations == null || validCitations.isEmpty());
    }
}
