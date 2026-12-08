package com.example.oa.business.kb.support;

import java.util.List;

/**
 * 检索结果摘要（接口里 120 字、命中词两侧）。
 * <p>
 * 摘要按**字**截，不按字节：中文块 120 字足够判断相关与否，再长前端也放不下。
 */
public final class Snippet {

    /** 命中词前面留多少字。 */
    private static final int LEAD = 40;

    private Snippet() {
    }

    public static String of(String content, List<String> terms, int maxChars) {
        if (content == null || content.isEmpty()) {
            return "";
        }
        String flat = content.replaceAll("\\s+", " ").strip();
        String lower = flat.toLowerCase();
        int hit = -1;
        if (terms != null) {
            for (String term : terms) {
                if (term == null || term.isEmpty()) {
                    continue;
                }
                int idx = lower.indexOf(term.toLowerCase());
                if (idx >= 0 && (hit < 0 || idx < hit)) {
                    hit = idx;
                }
            }
        }
        int start = hit < 0 ? 0 : Math.max(0, hit - LEAD);
        int end = Math.min(flat.length(), start + maxChars);
        if (end - start < maxChars) {
            start = Math.max(0, end - maxChars);
        }
        String body = flat.substring(start, end);
        return (start > 0 ? "…" : "") + body + (end < flat.length() ? "…" : "");
    }
}
