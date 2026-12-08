package com.example.oa.business.kb.support;

import java.util.List;

/**
 * 思考区去噪（B51）。
 * <p>
 * 现象（用户 12-08 截图）：桌面档"深度思考"的第一句是把提示词里的格式约束念一遍——
 * "我们需要回答中文不超过400字，直接正文，不输出JSON/markdown标题。要依据材料。问题：…"。
 * 根因是模型把 system 里的格式要求当成待办先复述；提示词已加"思考只分析问题本身"，
 * 这里再做一层服务端兜底：<b>首句命中格式特征词就丢掉该句</b>。
 * <p>
 * 为什么不整段过滤：后面的分析（材料够不够、要点在第几段）对用户是有价值的，
 * 只丢首句才既去掉噪声又不误伤内容。所以：
 * <ul>
 *   <li>只判首句（以 {@code 。} 或换行结尾）；</li>
 *   <li>只丢首句，其余原文透传；</li>
 *   <li>首句没命中特征词 → 一个字都不丢（单测钉住这条）。</li>
 * </ul>
 * 流式下首句可能被切成好几个 delta，所以要先把首句攒齐再决定；
 * 攒到 {@link #MAX_HOLD} 个字符还没出现句末标点，就按"整段"判一次，避免思考区长时间空白。
 */
public final class ReasoningFilter {

    /** 格式约束的特征词：出现在首句里就认为模型在复述提示词。 */
    static final List<String> MARKERS = List.of("不超过", "JSON", "json", "markdown", "Markdown", "字数", "要求");

    static final int MAX_HOLD = 160;

    private final StringBuilder buffer = new StringBuilder();
    private boolean decided;
    private boolean droppedFirst;

    /**
     * 喂入一个 reasoning delta，返回<b>可以透传</b>的文本；首句还没攒齐时返回空串（调用方不要发空事件）。
     */
    public String feed(String delta) {
        if (delta == null || delta.isEmpty()) {
            return "";
        }
        if (decided) {
            return delta;
        }
        buffer.append(delta);
        int end = firstSentenceEnd(buffer);
        if (end < 0 && buffer.length() < MAX_HOLD) {
            return "";
        }
        String head = end < 0 ? buffer.toString() : buffer.substring(0, end);
        String rest = buffer.substring(head.length());
        buffer.setLength(0);
        decided = true;
        droppedFirst = containsMarker(head);
        return droppedFirst ? rest : head + rest;
    }

    /** 思考结束时调用：把还没判定的残余交出来（未命中就原样透传，命中就丢掉）。 */
    public String flush() {
        if (decided || buffer.length() == 0) {
            return "";
        }
        String head = buffer.toString();
        buffer.setLength(0);
        decided = true;
        droppedFirst = containsMarker(head);
        return droppedFirst ? "" : head;
    }

    /** 只给测试/日志用：首句是否被判成噪声。 */
    public boolean droppedFirst() {
        return droppedFirst;
    }

    static boolean containsMarker(String sentence) {
        if (sentence == null || sentence.isEmpty()) {
            return false;
        }
        for (String marker : MARKERS) {
            if (sentence.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** 第一个句末标点的下标 + 1；没有则 -1。 */
    private static int firstSentenceEnd(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '。' || c == '\n') {
                return i + 1;
            }
        }
        return -1;
    }
}
