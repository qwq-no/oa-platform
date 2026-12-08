package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbModelClient;
import com.example.oa.business.kb.support.ConversationContext;
import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.common.dto.KbRewriteRequest;
import com.example.oa.common.dto.KbRound;
import com.example.oa.common.dto.KbSummarizeRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 多轮上下文的<b>编排</b>（B52）：什么时候改写、什么时候压摘要、生成侧带哪几轮。
 * <p>
 * 服务端无状态：历史与摘要都由前端持有并回传，这里只做一次性的"翻译"——
 * 把"那要谁批"翻译成能独立检索的问题，把旧的轮次折成一段摘要。刷新即丢是这个方案的
 * 已知代价（换来的好处是可重放、无会话过期、无隐私留存）。
 * <p>
 * <b>降级顺序</b>：改写失败 → 用原问题检索/生成，{@code rewrittenQuestion} 留空；
 * 摘要失败 → 保留前端回传的旧摘要。两处都只记 WARN，绝不让多轮把主链路拖挂。
 */
@Slf4j
@Service
public class KbContextService {

    private final KbModelClient modelClient;
    /** 两个开关让每一步单独可关、可测（验收要"把改写端点打挂"） */
    private final boolean rewriteEnabled;
    private final boolean summaryEnabled;

    public KbContextService(KbModelClient modelClient,
                            @Value("${kb.multiturn.rewrite-enabled:true}") boolean rewriteEnabled,
                            @Value("${kb.multiturn.summary-enabled:true}") boolean summaryEnabled) {
        this.modelClient = modelClient;
        this.rewriteEnabled = rewriteEnabled;
        this.summaryEnabled = summaryEnabled;
    }

    /**
     * 一次问答用到的上下文。
     *
     * @param searchQuestion     实际用于检索与判定的问题（改写失败时 = 原问题）
     * @param rewrittenQuestion  改写结果；没历史或没改写成功时为 {@code null}（落库 NULL）
     * @param rounds             送进生成的最近几轮（已按预算裁过）
     * @param summary            本轮使用的摘要（可能是回传的，也可能是本轮压出来的）
     * @param usedRounds         本次带入的历史轮数（落库统计用）
     * @param summaryCompressed  本轮是否真的压了摘要
     */
    public record Plan(String searchQuestion, String rewrittenQuestion, List<KbRound> rounds,
                       String summary, int usedRounds, boolean summaryCompressed) {

        public static Plan single(String question) {
            return new Plan(question, null, List.of(), "", 0, false);
        }
    }

    public Plan plan(String question, List<KbRound> history, String summary) {
        List<KbRound> rounds = ConversationContext.normalize(history);
        if (rounds.isEmpty()) {
            // 单轮：一次模型调用都不发，提示词与 B51 逐字一致（回归口径）
            return Plan.single(question);
        }
        String cleanSummary = summary == null ? "" : summary.trim();
        String rewritten = rewrite(rounds, cleanSummary, question);
        String searchQuestion = rewritten == null || rewritten.isBlank() ? question : rewritten;

        String effectiveSummary = cleanSummary;
        boolean compressed = false;
        if (ConversationContext.shouldCompress(rounds.size(), cleanSummary)) {
            String merged = compress(rounds, cleanSummary);
            if (merged != null) {
                effectiveSummary = merged;
                compressed = true;
            }
        }
        List<KbRound> forGeneration = ConversationContext.fitBudget(ConversationContext.recent(rounds));
        log.info("多轮上下文：历史 {} 轮，生成带 {} 轮，改写={}，摘要{}（{} 字）",
                rounds.size(), forGeneration.size(),
                rewritten == null ? "未做" : rewritten, compressed ? "已更新" : "沿用",
                effectiveSummary.length());
        return new Plan(searchQuestion, rewritten, forGeneration, effectiveSummary,
                rounds.size(), compressed);
    }

    // ---------------------------------------------------------------- 改写

    private String rewrite(List<KbRound> rounds, String summary, String question) {
        if (!rewriteEnabled) {
            log.warn("查询改写已关闭（kb.multiturn.rewrite-enabled=false），本轮用原问题检索：{}", question);
            return null;
        }
        KbRewriteRequest request = new KbRewriteRequest();
        request.setSummary(summary);
        request.setRounds(ConversationContext.recent(rounds));
        request.setQuestion(question);
        try {
            String rewritten = ConversationContext.cleanRewrite(modelClient.rewrite(request).getQuestion());
            if (rewritten.isBlank()) {
                log.warn("改写返回空，退回原问题：{}", question);
                return null;
            }
            return rewritten;
        } catch (KbModelException e) {
            // 多轮增强失败不能拖挂主链路：退回原问题，日志留痕（任务书"降级"口径）
            log.warn("查询改写失败（{}: {}），退回原问题：{}", e.getKind(), e.getMessage(), question);
            return null;
        }
    }

    // ---------------------------------------------------------------- 摘要

    private String compress(List<KbRound> rounds, String oldSummary) {
        if (!summaryEnabled) {
            log.warn("摘要压缩已关闭（kb.multiturn.summary-enabled=false），沿用旧摘要");
            return null;
        }
        KbSummarizeRequest request = new KbSummarizeRequest();
        request.setSummary(oldSummary);
        // 只折最早的 2 轮：最近的原文本来就会带进生成，折进来反而重复
        request.setRounds(ConversationContext.earliest(rounds, ConversationContext.RECENT_ROUNDS));
        try {
            String merged = ConversationContext.cleanSummary(modelClient.summarize(request).getSummary());
            if (merged.isBlank()) {
                log.warn("摘要返回空，保留旧摘要（{} 轮）", rounds.size());
                return null;
            }
            return merged;
        } catch (KbModelException e) {
            log.warn("摘要压缩失败（{}: {}），保留旧摘要", e.getKind(), e.getMessage());
            return null;
        }
    }
}
