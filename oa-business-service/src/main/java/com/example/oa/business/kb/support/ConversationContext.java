package com.example.oa.business.kb.support;

import com.example.oa.common.dto.KbRound;

import java.util.ArrayList;
import java.util.List;

/**
 * 多轮上下文的<b>纯口径</b>（B52）：截断、取最近几轮、预算裁剪、摘要触发条件。
 * <p>
 * 全部是静态纯函数，不碰模型也不碰库——这样"历史最多 6 轮""单轮截 200 字"
 * "超预算先砍最早的历史轮"这些规则可以单独测，不用把问答链路整体跑起来。
 * <p>
 * 四个数字的来源：
 * <ul>
 *   <li>{@link #MAX_ROUNDS}=6：前端持有上限，服务端再兜一次（不信任入参）；</li>
 *   <li>{@link #ROUND_CHARS}=200：一轮问答各截 200 字，够还指代，又不至于把 prompt 撑爆；</li>
 *   <li>{@link #RECENT_ROUNDS}=2：只给最近 2 轮原文，更早的靠摘要；</li>
 *   <li>{@link #HISTORY_CHARS}=600：生成侧"历史 600 token"预算折成汉字后的保守值，
 *       超了从<b>最早</b>的轮次开始砍——最近一轮最可能含指代对象。</li>
 * </ul>
 */
public final class ConversationContext {

    /** 历史轮数上限（前端也按 6 轮持有） */
    public static final int MAX_ROUNDS = 6;
    /** 单轮问答各自截断长度 */
    public static final int ROUND_CHARS = 200;
    /** 送进改写与生成的"最近几轮" */
    public static final int RECENT_ROUNDS = 2;
    /** 生成侧历史总字数预算 */
    public static final int HISTORY_CHARS = 600;
    /** 改写结果上限（汉字） */
    public static final int MAX_QUESTION_CHARS = 80;
    /** 摘要上限（汉字） */
    public static final int MAX_SUMMARY_CHARS = 120;
    /** 轮数超过这个值才触发摘要压缩 */
    public static final int SUMMARY_TRIGGER_ROUNDS = 3;
    /** 历史到达上限时，最早那一轮已被前端挤掉，摘要必须重压一次 */
    public static final int SUMMARY_EVICT_ROUNDS = 6;

    private ConversationContext() {
    }

    /**
     * 规整入参：丢掉空问题、两侧各截 {@value #ROUND_CHARS} 字、只留最近 {@value #MAX_ROUNDS} 轮。
     * 顺序按时间正序（最后一个是最新的一轮）。
     */
    public static List<KbRound> normalize(List<KbRound> raw) {
        List<KbRound> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (KbRound round : raw) {
            if (round == null || round.getQ() == null || round.getQ().isBlank()) {
                continue;
            }
            KbRound clean = new KbRound();
            clean.setQ(cut(round.getQ().trim(), ROUND_CHARS));
            clean.setA(round.getA() == null ? "" : cut(round.getA().trim(), ROUND_CHARS));
            out.add(clean);
        }
        if (out.size() > MAX_ROUNDS) {
            return new ArrayList<>(out.subList(out.size() - MAX_ROUNDS, out.size()));
        }
        return out;
    }

    /** 最近 {@value #RECENT_ROUNDS} 轮（不足就全给） */
    public static List<KbRound> recent(List<KbRound> rounds) {
        if (rounds == null || rounds.isEmpty()) {
            return List.of();
        }
        int from = Math.max(0, rounds.size() - RECENT_ROUNDS);
        return new ArrayList<>(rounds.subList(from, rounds.size()));
    }

    /** 最早 n 轮（摘要压缩的输入：只折旧的，不折最近的） */
    public static List<KbRound> earliest(List<KbRound> rounds, int n) {
        if (rounds == null || rounds.isEmpty()) {
            return List.of();
        }
        int to = Math.min(rounds.size(), Math.max(0, n));
        return new ArrayList<>(rounds.subList(0, to));
    }

    /**
     * 生成侧历史预算：超过 {@value #HISTORY_CHARS} 字就从最早的一轮开始砍，
     * 直到放得下。一轮都放不下时返回空表（宁可不给历史，也不给半截）。
     */
    public static List<KbRound> fitBudget(List<KbRound> rounds) {
        if (rounds == null || rounds.isEmpty()) {
            return List.of();
        }
        List<KbRound> kept = new ArrayList<>(rounds);
        while (kept.size() > 1 && chars(kept) > HISTORY_CHARS) {
            kept.remove(0);
        }
        if (kept.size() == 1 && chars(kept) > HISTORY_CHARS) {
            return List.of();
        }
        return kept;
    }

    public static int chars(List<KbRound> rounds) {
        int total = 0;
        for (KbRound round : rounds == null ? List.<KbRound>of() : rounds) {
            total += round.getQ() == null ? 0 : round.getQ().length();
            total += round.getA() == null ? 0 : round.getA().length();
        }
        return total;
    }

    /**
     * 是否要压摘要：轮数 &gt; {@value #SUMMARY_TRIGGER_ROUNDS}，并且满足其一——
     * <ol>
     *   <li>前端没回传摘要（服务端兜底压一次）；</li>
     *   <li>历史已到上限 {@value #SUMMARY_EVICT_ROUNDS}，说明最早那轮被挤掉了，
     *       旧摘要不再覆盖它，必须重压。</li>
     * </ol>
     * 中间态（4–5 轮且已有摘要）不压：同一批轮次不重复进摘要，省一次模型调用。
     */
    public static boolean shouldCompress(int rounds, String summary) {
        if (rounds <= SUMMARY_TRIGGER_ROUNDS) {
            return false;
        }
        if (summary == null || summary.isBlank()) {
            return true;
        }
        return rounds >= SUMMARY_EVICT_ROUNDS;
    }

    /** 改写结果收口：去空白、去"改写后："前缀、超 80 字硬截（模型不听话时兜底） */
    public static String cleanRewrite(String raw) {
        return cut(stripPrefix(raw), MAX_QUESTION_CHARS);
    }

    /** 摘要收口：去空白；超 120 字时优先切在最后一个句末标点上，切不到才硬截 */
    public static String cleanSummary(String raw) {
        String text = stripPrefix(raw);
        if (text.length() <= MAX_SUMMARY_CHARS) {
            return text;
        }
        String head = text.substring(0, MAX_SUMMARY_CHARS);
        int last = Math.max(Math.max(head.lastIndexOf('。'), head.lastIndexOf('；')),
                Math.max(head.lastIndexOf('！'), head.lastIndexOf('？')));
        // 句末标点太靠前（不到一半）就不要了，否则摘要会短得没有信息
        if (last >= MAX_SUMMARY_CHARS / 2) {
            return head.substring(0, last + 1);
        }
        return head;
    }

    private static String stripPrefix(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replaceAll("\\s+", " ").trim();
        return text.replaceAll("^(改写后|改写结果|摘要)[:：]", "").trim();
    }

    private static String cut(String raw, int max) {
        return raw.length() <= max ? raw : raw.substring(0, max);
    }
}
