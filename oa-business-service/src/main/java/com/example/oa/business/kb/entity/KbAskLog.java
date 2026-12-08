package com.example.oa.business.kb.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 问答日志（B48）。一条 = 一次 {@code /kb/ask}，含拒答与降级。
 * <p>
 * JSON 列（candidates / stage_ms / rewritten_queries）在实体里当字符串存：
 * 它们只用于事后复盘，不参与查询条件，用 MySQL 的 JSON 函数没有收益，
 * 反而要在 MyBatis 里挂类型处理器。序列化在写入前由 service 完成。
 */
@TableName("kb_ask_log")
@Data
public class KbAskLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** sys_user.id 是 VARCHAR(36)（如 u1），任务书的 BIGINT 与本库不符，按实际建表 */
    private String userId;
    /** 本批 UserContext 不带部门（网关只转发用户与权限），留空 */
    private String deptId;
    private String question;
    /** 查询改写二期才有值，本批恒 null */
    private String rewrittenQueries;
    /** B52：本轮的改写结果（能独立检索的问题）；单轮/改写失败为 NULL */
    private String rewrittenQuestion;
    /** B52：本次带入的历史轮数（单轮为 0） */
    private Integer usedRounds;
    /** B52：本轮是否用到了摘要（回传的或本轮压的） */
    private Integer summaryUsed;
    /** [{chunkId,bm25Score,rank,kept,reason}] */
    private String candidates;
    /** 实际送进生成的材料，逗号分隔 */
    private String usedChunkIds;
    private String answer;
    /** B51：答案汉字数（拒答记 0），用于统计"答案是不是太长" */
    private Integer answerLen;
    /** B51：模型原始输出的段数（1 = 本来就是一段话） */
    private Integer answerParagraphs;
    /** 校验后的引用，逗号分隔 */
    private String citations;
    private Integer refused;
    private String refuseReason;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer reasoningTokens;
    private Integer elapsedMs;
    /** {"retrieve":12,"judge":830,"generate":5210,"verify":1} */
    private String stageMs;
    private Integer degraded;
    private LocalDateTime createdAt;
}
