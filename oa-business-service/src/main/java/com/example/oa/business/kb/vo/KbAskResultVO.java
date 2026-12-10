package com.example.oa.business.kb.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 问答结果（非流式，B48）。
 * <p>
 * {@code refused=true} 时 {@code answer} 为空、{@code refuseReason} 有值，
 * HTTP 仍是 200（任务书：降级/拒答一律 200 + refused，不抛 500）。
 * <p>
 * {@code citations} 是<b>校验后</b>的引用，且必然都是 {@code sources} 里的 chunkId；
 * {@code trace} 保留召回全貌，方便前端展示"看了哪些材料、为什么没用"。
 */
@Data
public class KbAskResultVO {

    private String analysis;
    private String answer;
    private List<Long> citations = new ArrayList<>();
    private List<KbSourceVO> sources = new ArrayList<>();
    private List<KbTraceItemVO> trace = new ArrayList<>();
    private List<KbVerdictVO> verdicts = new ArrayList<>();
    private boolean refused;
    private String refuseReason;
    private boolean degraded;
    private KbUsageVO usage = new KbUsageVO();
    private long elapsedMs;
    /** B52：实际用于检索的问题（改写结果）；单轮或改写失败时为空 */
    private String rewrittenQuestion;
    /** B52：本轮使用的摘要（可能是前端回传的，也可能是本轮压出来的）；单轮为空 */
    private String summary;
    /** B52：本次带入的历史轮数 */
    private int usedRounds;
    /** B59：意图（policy / instance / mixed）；判不出时为 policy */
    private String intent;
    /** B59：推导链（instance/mixed 时有值，前端折叠区直接展示） */
    private String explain;
}
