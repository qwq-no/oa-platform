package com.example.oa.business.kb.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.kb.client.KbModelClient;
import com.example.oa.business.kb.dto.KbAskRequest;
import com.example.oa.business.kb.entity.KbAskLog;
import com.example.oa.business.kb.mapper.KbAskLogMapper;
import com.example.oa.business.kb.support.AnswerShaper;
import com.example.oa.business.kb.support.CitationChecker;
import com.example.oa.business.kb.support.KbDegradation;
import com.example.oa.business.kb.support.KbEventStream;
import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.business.kb.support.ReasoningFilter;
import com.example.oa.business.kb.support.RefusalReason;
import com.example.oa.business.kb.support.RetrievalMode;
import com.example.oa.business.kb.support.StageTimer;
import com.example.oa.business.kb.vo.KbAskResultVO;
import com.example.oa.business.kb.vo.KbSourceVO;
import com.example.oa.business.kb.vo.KbTraceItemVO;
import com.example.oa.business.kb.vo.KbUsageVO;
import com.example.oa.business.kb.vo.KbVerdictVO;
import com.example.oa.common.dto.KbAnswerRequest;
import com.example.oa.common.dto.KbAnswerResponse;
import com.example.oa.common.dto.KbJudgeRequest;
import com.example.oa.common.dto.KbJudgeResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 问答链路（B48）：召回 → 判定 → 生成 → 引用校验 → 拒答/降级 → 落库。
 * <p>
 * 三条贯穿全流程的原则：
 * <ol>
 *   <li><b>无材料不调生成</b>：判定后没有一条合格块就直接拒答，省钱也省延迟；</li>
 *   <li><b>引用必须是候选子集</b>：模型给的 id 一律过滤，全非法就拒答，不返回无依据的答案；</li>
 *   <li><b>失败不抛 500</b>：降级一律 HTTP 200 + {@code refused}，故障类型落 {@code kb_ask_log}。</li>
 * </ol>
 * 落库失败绝不影响回答：日志是旁路，不是事务的一部分。
 */
@Slf4j
@Service
public class KbAskService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 召回上限：判定一次最多判 20 条（与 ai-service 的 MAX_ITEMS 对齐） */
    private static final int MAX_TOP_K = 20;
    /** SSE 超时：比整轮预算（20s）多留 10s，让 done 事件有机会写出去 */
    private static final long SSE_TIMEOUT_MS = 30_000L;

    private final KbIndexService indexService;
    private final KbModelClient modelClient;
    private final KbAskLogMapper askLogMapper;
    private final KbContextService contextService;
    private final ExecutorService kbAskExecutor;
    private final double judgeThreshold;
    private final int maxMaterials;
    /** B49：召回模式，默认混合。向量不可用时 KbIndexService 内部自动退回 BM25。 */
    private final RetrievalMode retrievalMode;
    /**
     * B54：思考区去噪开关。只在"能不能把原文透传出去"这一层生效——
     * 关掉是为了看模型原文（验收"过滤前"、判断提示词还要不要收紧），不影响答案与 usage。
     */
    private final boolean reasoningFilterEnabled;
    /** B54：把模型思考原文写进日志（默认关），用于对照"过滤前后"和调提示词。 */
    private final boolean reasoningLogRaw;

    public KbAskService(KbIndexService indexService,
                        KbModelClient modelClient,
                        KbAskLogMapper askLogMapper,
                        KbContextService contextService,
                        @Qualifier("kbAskExecutor") ExecutorService kbAskExecutor,
                        @Value("${kb.judge.threshold:0.6}") double judgeThreshold,
                        @Value("${kb.ask.max-materials:8}") int maxMaterials,
                        @Value("${kb.retrieval.mode:hybrid}") String retrievalMode,
                        @Value("${kb.reasoning.filter-enabled:true}") boolean reasoningFilterEnabled,
                        @Value("${kb.reasoning.log-raw:false}") boolean reasoningLogRaw) {
        this.indexService = indexService;
        this.modelClient = modelClient;
        this.askLogMapper = askLogMapper;
        this.contextService = contextService;
        this.kbAskExecutor = kbAskExecutor;
        this.judgeThreshold = judgeThreshold;
        this.maxMaterials = Math.max(1, Math.min(MAX_TOP_K, maxMaterials));
        this.retrievalMode = RetrievalMode.parse(retrievalMode, RetrievalMode.HYBRID);
        this.reasoningFilterEnabled = reasoningFilterEnabled;
        this.reasoningLogRaw = reasoningLogRaw;
    }

    // ================================================================ 非流式

    public KbAskResultVO ask(KbAskRequest request) {
        AskContext ctx = new AskContext(question(request), UserContext.getUserId());
        if (ctx.question.isEmpty()) {
            return finish(ctx, RefusalReason.NO_MATERIAL);
        }
        applyContext(ctx, request);
        Judged judged = retrieveAndJudge(ctx, null, request.resolveTopK());
        if (judged.kept().isEmpty()) {
            return finish(ctx, RefusalReason.NO_MATERIAL);
        }
        Generation gen = generateOnce(ctx.searchQuestion, judged.kept(), request.isDeepThink(), ctx.plan);
        ctx.generation = gen;
        ctx.usage = gen.usage();
        ctx.timer.mark("generate");
        if (!gen.ok()) {
            ctx.degraded = true;
            return finish(ctx, RefusalReason.DEGRADED);
        }
        ctx.analysis = gen.analysis();
        ctx.answer = gen.answer();
        if (gen.modelRefused()) {
            return finish(ctx, RefusalReason.MODEL_REFUSED);
        }
        List<Long> valid = CitationChecker.valid(gen.citations(), chunkIds(judged.kept()));
        ctx.timer.mark("verify");
        if (CitationChecker.mustRefuse(gen.answer(), valid)) {
            return finish(ctx, RefusalReason.ALL_INVALID_CITATION);
        }
        ctx.citations = valid;
        ctx.refused = false;
        ctx.vo.setRefused(false);
        ctx.vo.setAnswer(shapeAnswer(ctx, gen.answer(), valid));
        ctx.vo.setAnalysis(gen.analysis());
        ctx.vo.setCitations(valid);
        ctx.vo.setSources(toSources(judged.kept()));
        return finish(ctx, null);
    }

    // ================================================================== 流式

    public SseEmitter askStream(KbAskRequest request) {
        // UserContext 是 ThreadLocal：必须在请求线程上取，工作线程里读不到
        String userId = UserContext.getUserId();
        String question = question(request);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        KbEventStream stream = KbEventStream.forEmitter(emitter);
        emitter.onTimeout(() -> {
            log.info("SSE 超时，主动关闭");
            emitter.complete();
        });
        emitter.onError(e -> log.info("SSE 连接异常: {}", e.getMessage()));
        kbAskExecutor.execute(() -> runStream(question, request, stream, emitter, userId));
        return emitter;
    }

    private void runStream(String question, KbAskRequest request, KbEventStream stream,
                           SseEmitter emitter, String userId) {
        // userId 必须从请求线程带进来：UserContext 是 ThreadLocal，工作线程里读不到
        AskContext ctx = new AskContext(question, userId);
        try {
            applyContext(ctx, request);
            stream.event("stage", stage("retrieve", "start"));
            Judged judged = retrieveAndJudge(ctx, stream, request.resolveTopK());
            if (judged.kept().isEmpty()) {
                finishStream(ctx, RefusalReason.NO_MATERIAL, stream, emitter);
                return;
            }
            stream.event("stage", stage("generate", "start"));
            Generation gen = generateStream(ctx.searchQuestion, judged.kept(), request.isDeepThink(), stream, ctx);
            ctx.timer.mark("generate");
            stream.event("stage", stageWithMs("generate", "done", ctx.timer.stageMs("generate")));
            if (!gen.ok()) {
                ctx.degraded = true;
                finishStream(ctx, RefusalReason.DEGRADED, stream, emitter);
                return;
            }
            ctx.usage = gen.usage();
            stream.event("stage", stage("verify", "start"));
            if (gen.modelRefused()) {
                finishStream(ctx, RefusalReason.MODEL_REFUSED, stream, emitter);
                return;
            }
            ctx.answer = gen.answer();
            List<Long> valid = CitationChecker.valid(gen.citations(), chunkIds(judged.kept()));
            ctx.timer.mark("verify");
            if (CitationChecker.mustRefuse(gen.answer(), valid)) {
                finishStream(ctx, RefusalReason.ALL_INVALID_CITATION, stream, emitter);
                return;
            }
            ctx.citations = valid;
            ctx.refused = false;
            ctx.vo.setRefused(false);
            // 流式下正文已经逐字推给前端了，这里收口的是落库/最终事件里的文本（B51）
            ctx.vo.setAnswer(shapeAnswer(ctx, gen.answer(), valid));
            ctx.vo.setCitations(valid);
            ctx.vo.setSources(toSources(judged.kept()));
            stream.event("sources", Map.of("items", ctx.vo.getSources()));
            stream.event("stage", stageWithMs("verify", "done", ctx.timer.stageMs("verify")));
            finishStream(ctx, null, stream, emitter);
        } catch (Exception e) {
            log.error("流式问答异常", e);
            ctx.degraded = true;
            try {
                stream.event("done", donePayload(ctx, RefusalReason.DEGRADED));
                emitter.complete();
            } catch (Exception ignored) {
                // 已经断开就算了
            }
            persist(ctx, ctx.userId);
        }
    }

    // ---------------------------------------------------------------- 上下文

    /**
     * B52：套多轮上下文。改写与摘要都在这里发生，{@code ctx.searchQuestion} 是此后
     * 检索/判定/生成统一使用的那个问题——<b>三者同口径</b>，否则"改成甲、检索乙、答丙"。
     * 没有历史时 {@link KbContextService#plan} 直接返回单轮计划，一次模型调用都不发。
     */
    private void applyContext(AskContext ctx, KbAskRequest request) {
        ctx.plan = contextService.plan(ctx.question, request.getHistory(), request.getSummary());
        ctx.searchQuestion = ctx.plan.searchQuestion();
        ctx.timer.mark("rewrite");
        ctx.vo.setRewrittenQuestion(ctx.plan.rewrittenQuestion());
        ctx.vo.setSummary(ctx.plan.summary());
        ctx.vo.setUsedRounds(ctx.plan.usedRounds());
    }

    // ---------------------------------------------------------------- 召回+判定

    private Judged retrieveAndJudge(AskContext ctx, KbEventStream stream, int topK) {
        // B49：召回改走混合（默认 hybrid）；向量不可用时 indexService 内部自动退回 BM25
        List<KbIndexService.Retrieved> hits = indexService.retrieve(ctx.searchQuestion,
                Math.min(MAX_TOP_K, topK), retrievalMode);
        ctx.timer.mark("retrieve");
        if (stream != null) {
            stream.event("stage", stageWithMs("retrieve", "done", ctx.timer.stageMs("retrieve")));
            stream.event("stage", stage("judge", "start"));
        }
        List<KbJudgeResponse.Verdict> verdicts;
        boolean degraded = false;
        if (hits.isEmpty()) {
            verdicts = List.of();
        } else {
            try {
                verdicts = modelClient.judge(judgeRequest(ctx.searchQuestion, hits)).getVerdicts();
            } catch (KbModelException e) {
                // 判定失败不是"没有材料"：退回词法前 3 条并标记降级。
                // 生成后还有引用校验兜底，比整轮直接拒答更有用。
                log.warn("判定失败（{}），降级为词法前 3 条: {}", e.getKind(), e.getMessage());
                degraded = true;
                verdicts = List.of();
            }
        }
        ctx.timer.mark("judge");

        Map<Long, KbJudgeResponse.Verdict> byChunk = new LinkedHashMap<>();
        for (KbJudgeResponse.Verdict verdict : verdicts) {
            byChunk.putIfAbsent(verdict.getChunkId(), verdict);
        }
        List<KbIndexService.Retrieved> kept = new ArrayList<>();
        List<KbTraceItemVO> trace = new ArrayList<>();
        List<KbVerdictVO> verdictVOs = new ArrayList<>();
        int rank = 0;
        for (KbIndexService.Retrieved hit : hits) {
            rank++;
            KbJudgeResponse.Verdict verdict = byChunk.get(hit.chunkId());
            boolean relevant = verdict != null && verdict.isRelevant();
            double score = verdict == null ? 0d : verdict.getScore();
            boolean keep;
            String reason;
            if (degraded) {
                keep = rank <= 3;
                reason = keep ? "判定失败，按词法分保留" : "判定失败，超出前 3";
            } else if (verdict == null) {
                keep = false;
                reason = "模型未判定";
            } else {
                keep = relevant && score >= judgeThreshold;
                reason = verdict.getReason() == null || verdict.getReason().isBlank()
                        ? (keep ? "相关" : "不相关") : verdict.getReason();
            }
            KbTraceItemVO traceItem = new KbTraceItemVO();
            traceItem.setChunkId(hit.chunkId());
            traceItem.setBm25Score(round3(hit.score()));
            traceItem.setRank(rank);
            traceItem.setKept(keep);
            traceItem.setReason(reason);
            trace.add(traceItem);

            KbVerdictVO verdictVO = new KbVerdictVO();
            verdictVO.setChunkId(hit.chunkId());
            verdictVO.setRelevant(relevant);
            verdictVO.setScore(score);
            verdictVO.setReason(reason);
            verdictVOs.add(verdictVO);
            if (keep) {
                kept.add(hit);
            }
        }
        // 材料编号按判定分从高到低，让 [1] 就是最该引用的那段
        kept.sort(Comparator
                .comparingDouble((KbIndexService.Retrieved hit) -> {
                    KbJudgeResponse.Verdict verdict = byChunk.get(hit.chunkId());
                    return verdict == null ? 0d : verdict.getScore();
                }).reversed()
                .thenComparingLong(KbIndexService.Retrieved::chunkId));
        if (kept.size() > maxMaterials) {
            kept = new ArrayList<>(kept.subList(0, maxMaterials));
        }

        ctx.hits = hits;
        ctx.kept = kept;
        ctx.trace = trace;
        ctx.verdicts = verdictVOs;
        ctx.degraded = degraded;
        ctx.vo.setTrace(trace);
        ctx.vo.setVerdicts(verdictVOs);

        if (stream != null) {
            stream.event("verdict", Map.of("items", verdictVOs));
            stream.event("trace", Map.of("items", trace));
            stream.event("stage", stageWithMs("judge", "done", ctx.timer.stageMs("judge")));
        }
        log.info("召回+判定：召回 {}，保留 {}，阈值 {}，降级={}",
                hits.size(), kept.size(), judgeThreshold, degraded);
        return new Judged(kept, trace, verdictVOs, degraded);
    }

    private KbJudgeRequest judgeRequest(String question, List<KbIndexService.Retrieved> hits) {
        KbJudgeRequest request = new KbJudgeRequest();
        request.setQuestion(question);
        for (KbIndexService.Retrieved hit : hits) {
            KbJudgeRequest.Item item = new KbJudgeRequest.Item();
            item.setChunkId(hit.chunkId());
            item.setHeadingPath(hit.headingPath());
            item.setContent(hit.content());
            request.getItems().add(item);
        }
        return request;
    }

    /**
     * B51：答案收成一段话（去 Markdown 标记、多段合并），并量汉字数。
     * 超过硬上限 {@link AnswerShaper#HARD_HANZI} 只记 WARN，<b>不截断</b>——
     * 硬截会切坏句子，超长本身是"提示词没收敛"的信号，要能从日志里发现。
     */
    private String shapeAnswer(AskContext ctx, String raw, List<Long> valid) {
        AnswerShaper.Shaped shaped = AnswerShaper.shape(false, raw);
        if (shaped.tooLong()) {
            log.warn("答案超长：{} 个汉字（硬上限 {}），题={}",
                    shaped.hanzi(), AnswerShaper.HARD_HANZI, ctx.question);
        }
        if (!shaped.singleParagraph()) {
            log.info("答案原本 {} 段，已合并为一段（B51）", shaped.paragraphs());
        }
        log.info("答案形态：{} 汉字 / 原 {} 段 / 引用 {}",
                shaped.hanzi(), shaped.paragraphs(), valid == null ? 0 : valid.size());
        ctx.shaped = shaped;
        return shaped.text();
    }

    // ---------------------------------------------------------------- 生成

    private Generation generateOnce(String question, List<KbIndexService.Retrieved> kept, boolean deepThink,
                                    KbContextService.Plan plan) {
        try {
            KbAnswerResponse response = modelClient.answer(answerRequest(question, kept, false, deepThink, plan));
            KbUsageVO usage = new KbUsageVO();
            usage.setPromptTokens(response.getPromptTokens());
            usage.setCompletionTokens(response.getCompletionTokens());
            usage.setReasoningTokens(response.getReasoningTokens());
            return new Generation(true, response.getAnalysis(), response.getAnswer(),
                    response.getCitations(), usage, null, response.isRefused());
        } catch (KbModelException e) {
            log.warn("非流式生成失败（{}）: {}", e.getKind(), e.getMessage());
            return new Generation(false, null, "", List.of(), new KbUsageVO(), e.getMessage(), false);
        }
    }

    /**
     * 流式生成 + 降级：首 token 超时/整轮超时/截断空正文时，<b>只要还没往外推过答案</b>
     * 就用非流式重来一次（任务书"重试 1 次"）。已经推过正文就不再重试——
     * 否则客户端会看到两段重复答案。
     */
    private Generation generateStream(String question, List<KbIndexService.Retrieved> kept,
                                      boolean deepThink, KbEventStream stream, AskContext ctx) {        AtomicBoolean emitted = new AtomicBoolean(false);
        // B54：思考里会中途复述格式约束（"字数≤120""最多2处依据[1]""注意不要Markdown"），
        // 按句判、命中噪声整句丢；过滤后不足 20 字则整段不展示
        ReasoningFilter reasoningFilter = new ReasoningFilter();
        // 默认不攒原文（成本为零）；开了 log-raw 才留一份，用来对照过滤前后
        StringBuilder rawReasoning = reasoningLogRaw ? new StringBuilder() : null;
        KbModelClient.StreamOutcome outcome = modelClient.answerStream(
                answerRequest(question, kept, true, deepThink, ctx.plan), delta -> {
                    if (!delta.reasoning().isEmpty()) {
                        if (rawReasoning != null) {
                            rawReasoning.append(delta.reasoning());
                        }
                        if (deepThink) {
                            if (!reasoningFilterEnabled) {
                                stream.event("reasoning", Map.of("delta", delta.reasoning()));
                            } else {
                                String clean = reasoningFilter.feed(delta.reasoning());
                                if (!clean.isEmpty()) {
                                    stream.event("reasoning", Map.of("delta", clean));
                                }
                            }
                        }
                    } else if (!delta.content().isEmpty()) {
                        emitted.set(true);
                        stream.event("answer", Map.of("delta", delta.content()));
                    }
                });
        if (deepThink) {
            if (rawReasoning != null) {
                // 换行要转义：否则一条日志被切成多行，抓取时就只剩第一行
                String raw = rawReasoning.toString().replace("\r", "").replace("\n", "⏎");
                log.info("思考原文（{} 字，q={}）：{}", rawReasoning.length(), question, raw);
            }
            if (!reasoningFilterEnabled) {
                log.warn("思考区去噪已关闭（kb.reasoning.filter-enabled=false），原文透传（B54）");
            } else {
                String tail = reasoningFilter.flush();
                if (!tail.isEmpty()) {
                    stream.event("reasoning", Map.of("delta", tail));
                }
                // 一行日志说清"丢了几句、还剩几字"：丢了就 WARN（提示词可能还要收紧），没丢就 INFO
                int dropped = reasoningFilter.droppedSentences();
                int keptChars = reasoningFilter.keptChars();
                if (reasoningFilter.suppressed()) {
                    log.warn("思考去噪：过滤掉 {} 句 / 剩余 {} 字，不足 {} 字整段不展示（B54）",
                            dropped, keptChars, ReasoningFilter.MIN_SHOWN);
                } else if (dropped > 0) {
                    log.warn("思考去噪：过滤掉 {} 句 / 剩余 {} 字（B54）", dropped, keptChars);
                } else {
                    log.info("思考去噪：过滤掉 0 句 / 剩余 {} 字（B54）", keptChars);
                }
            }
        }
        if (outcome.ok()) {
            return new Generation(true, "", outcome.text(), outcome.citations(), outcome.usage(),
                    null, false);
        }
        KbDegradation.Action action = KbDegradation.decide(outcome.failure(), false);
        if (action == KbDegradation.Action.RETRY_NON_STREAM && !emitted.get()) {
            log.warn("流式生成失败（{}），改非流式重试一次", outcome.failure());
            Generation retry = generateOnce(question, kept, deepThink, ctx.plan);
            if (retry.ok() && !retry.modelRefused()) {
                // 重试成功：客户端还没看到任何正文，整段补推一次
                stream.event("answer", Map.of("delta", retry.answer()));
            }
            return retry;
        }
        if (action == KbDegradation.Action.RETRY_NON_STREAM) {
            log.warn("流式生成失败（{}）且已推过正文，不重试", outcome.failure());
        }
        return new Generation(false, null, "", List.of(), new KbUsageVO(),
                outcome.failure() + ": " + outcome.failureDetail(), false);
    }

    private KbAnswerRequest answerRequest(String question, List<KbIndexService.Retrieved> kept,
                                          boolean stream, boolean deepThink, KbContextService.Plan plan) {
        KbAnswerRequest request = new KbAnswerRequest();
        request.setQuestion(question);
        request.setStream(stream);
        request.setDeepThink(deepThink);
        // B52：历史只用于理解指代，事实仍来自材料（ai-service 侧提示词有同样约束）
        if (plan != null && !plan.rounds().isEmpty()) {
            request.setHistory(new ArrayList<>(plan.rounds()));
            request.setSummary(plan.summary());
        }
        for (int i = 0; i < kept.size(); i++) {
            KbIndexService.Retrieved hit = kept.get(i);
            KbAnswerRequest.Material material = new KbAnswerRequest.Material();
            material.setIndex(i + 1);
            material.setChunkId(hit.chunkId());
            material.setHeadingPath(hit.headingPath());
            material.setContent(hit.content());
            request.getMaterials().add(material);
        }
        return request;
    }

    // ---------------------------------------------------------------- 收尾

    private KbAskResultVO finish(AskContext ctx, RefusalReason reason) {
        if (reason != null) {
            ctx.refused = true;
            ctx.vo.setRefused(true);
            ctx.vo.setRefuseReason(reason.name());
        }
        ctx.vo.setDegraded(ctx.degraded);
        ctx.vo.setUsage(ctx.usage);
        ctx.vo.setElapsedMs(ctx.timer.elapsedMs());
        ctx.timer.mark("total");
        persist(ctx, UserContext.getUserId());
        return ctx.vo;
    }

    private void finishStream(AskContext ctx, RefusalReason reason, KbEventStream stream, SseEmitter emitter) {
        ctx.vo.setDegraded(ctx.degraded);
        ctx.vo.setElapsedMs(ctx.timer.elapsedMs());
        if (reason == null) {
            ctx.vo.setRefused(false);
        } else {
            ctx.refused = true;
            ctx.vo.setRefused(true);
            ctx.vo.setRefuseReason(reason.name());
            ctx.vo.setAnswer("");
            ctx.vo.setCitations(List.of());
        }
        ctx.timer.mark("total");
        stream.event("done", donePayload(ctx, reason));
        emitter.complete();
        persist(ctx, ctx.userId);
        log.info("问答完成（流式）：refused={}，原因={}，引用 {}，耗时 {}ms",
                ctx.refused, reason, ctx.citations.size(), ctx.vo.getElapsedMs());
    }

    private Map<String, Object> donePayload(AskContext ctx, RefusalReason reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("citations", ctx.citations);
        payload.put("refused", reason != null);
        payload.put("refuseReason", reason == null ? null : reason.name());
        payload.put("degraded", ctx.degraded);
        payload.put("usage", ctx.usage);
        payload.put("elapsedMs", ctx.vo.getElapsedMs());
        // B52：前端要把这三样存下来（改写问题可展示"实际检索的是…"，summary 下一轮回传）
        payload.put("rewrittenQuestion", ctx.plan == null ? null : ctx.plan.rewrittenQuestion());
        payload.put("summary", ctx.plan == null ? "" : ctx.plan.summary());
        payload.put("usedRounds", ctx.plan == null ? 0 : ctx.plan.usedRounds());
        return payload;
    }

    // ---------------------------------------------------------------- 落库

    private void persist(AskContext ctx, String userId) {
        try {
            KbAskLog row = new KbAskLog();
            row.setUserId(userId);
            row.setQuestion(truncate(ctx.question, 2000));
            row.setCandidates(MAPPER.writeValueAsString(ctx.trace));
            row.setUsedChunkIds(joinIds(chunkIds(ctx.kept)));
            boolean refused = ctx.vo.isRefused() || ctx.refused;
            // 拒答不写正文与长度：answer_len 的均值只统计真正给出的答案（B51）
            AnswerShaper.Shaped shaped = AnswerShaper.shape(refused, ctx.vo.getAnswer());
            row.setAnswer(shaped.text());
            row.setAnswerLen(shaped.hanzi());
            row.setAnswerParagraphs(shaped.paragraphs());
            row.setCitations(joinIds(ctx.citations));
            row.setRefused(refused ? 1 : 0);
            row.setRefuseReason(ctx.vo.getRefuseReason());
            // B52：改写结果 / 带入轮数 / 是否用了摘要（单轮时分别为 NULL / 0 / 0）
            row.setRewrittenQuestion(ctx.vo.getRewrittenQuestion());
            row.setUsedRounds(ctx.plan == null ? 0 : ctx.plan.usedRounds());
            row.setSummaryUsed(ctx.plan != null && !ctx.plan.summary().isBlank() ? 1 : 0);
            KbUsageVO usage = ctx.usage == null ? new KbUsageVO() : ctx.usage;
            row.setPromptTokens(usage.getPromptTokens());
            row.setCompletionTokens(usage.getCompletionTokens());
            row.setReasoningTokens(usage.getReasoningTokens());
            row.setElapsedMs((int) ctx.vo.getElapsedMs());
            row.setStageMs(MAPPER.writeValueAsString(ctx.timer.stages()));
            row.setDegraded(ctx.degraded ? 1 : 0);
            askLogMapper.insert(row);
        } catch (Exception e) {
            // 日志是旁路：写不进去只记一行，绝不影响已经拿到的答案
            log.warn("问答日志落库失败（不影响回答）: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 小工具

    private String question(KbAskRequest request) {
        if (request == null || request.getQuestion() == null) {
            return "";
        }
        return request.getQuestion().trim();
    }

    private List<Long> chunkIds(List<KbIndexService.Retrieved> hits) {
        List<Long> ids = new ArrayList<>(hits.size());
        for (KbIndexService.Retrieved hit : hits) {
            ids.add(hit.chunkId());
        }
        return ids;
    }

    private List<KbSourceVO> toSources(List<KbIndexService.Retrieved> kept) {
        List<KbSourceVO> sources = new ArrayList<>(kept.size());
        for (KbIndexService.Retrieved hit : kept) {
            KbSourceVO source = new KbSourceVO();
            source.setChunkId(hit.chunkId());
            source.setDocId(hit.docId());
            source.setDocTitle(hit.docTitle());
            source.setHeadingPath(hit.headingPath());
            source.setScore(round3(hit.score()));
            sources.add(source);
        }
        return sources;
    }

    private static Map<String, Object> stage(String name, String status) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("stage", name);
        payload.put("status", status);
        return payload;
    }

    private static Map<String, Object> stageWithMs(String name, String status, long ms) {
        Map<String, Object> payload = stage(name, status);
        payload.put("ms", ms);
        return payload;
    }

    private static String joinIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    private static double round3(double value) {
        return Math.round(value * 1000d) / 1000d;
    }

    private static String truncate(String raw, int max) {
        if (raw == null) {
            return "";
        }
        return raw.length() <= max ? raw : raw.substring(0, max);
    }

    // ---------------------------------------------------------------- 内部结构

    private record Judged(List<KbIndexService.Retrieved> kept, List<KbTraceItemVO> trace,
                          List<KbVerdictVO> verdicts, boolean degraded) {
    }

    private record Generation(boolean ok, String analysis, String answer, List<Long> citations,
                              KbUsageVO usage, String detail, boolean modelRefused) {
    }

    /** 一次问答的可变状态：流式与非流式共用，避免同一条流程写两遍 */
    private static final class AskContext {
        final String question;
        /** 请求线程上取的 sys_user.id；SSE 工作线程里读 UserContext 会是 null */
        final String userId;
        final StageTimer timer = new StageTimer();
        final KbAskResultVO vo = new KbAskResultVO();
        /** B52：本轮上下文计划（没有历史时是单轮计划），落库与 done 事件都取它 */
        KbContextService.Plan plan;
        /** B52：实际用于检索/判定/生成的问题（= 改写结果，改写失败则 = 原问题） */
        String searchQuestion;
        List<KbIndexService.Retrieved> hits = List.of();
        List<KbIndexService.Retrieved> kept = List.of();
        List<KbTraceItemVO> trace = List.of();
        List<KbVerdictVO> verdicts = List.of();
        Generation generation;
        KbUsageVO usage = new KbUsageVO();
        List<Long> citations = List.of();
        String analysis;
        String answer;
        boolean degraded;
        boolean refused = true;
        /** B51：收口后的答案（正文 / 汉字数 / 原始段数），落库用 */
        AnswerShaper.Shaped shaped;

        AskContext(String question, String userId) {
            this.question = question;
            this.userId = userId;
        }
    }
}
