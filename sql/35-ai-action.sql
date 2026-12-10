-- =============================================================
-- 35-ai-action.sql（B72：Agent 执行层 —— 方案 / 版本 / 动作账本）
--
-- 口径（plans/71、D-25）：
--   * 计划服务端持久化：一次目标一个 ai_plan，30 分钟过期；
--   * 方案可改：每改一版存 ai_plan_revision（edited_by = ai / user），旧步不删；
--   * 每步一个动作账本 ai_action：before/after 快照 + 补偿参数 + 幂等键；
--   * 动作状态：proposed / running / executed / failed / compensated / expired / needs_human
--     （needs_human = 事实不足转人工，AI 不执行，单子留在审批页）。
--
-- 三表都 COLLATE=utf8mb4_unicode_ci；不建物理外键（与既有表一致）。
-- 可重放：CREATE TABLE IF NOT EXISTS，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 计划 ----------
CREATE TABLE IF NOT EXISTS ai_plan (
    id              VARCHAR(36)  NOT NULL COMMENT '主键（UUID）',
    user_id         VARCHAR(36)  NOT NULL COMMENT '发起人 employee id（不是 userId）',
    goal            VARCHAR(500) DEFAULT NULL COMMENT '用户原话（≤500）',
    steps_json      JSON         DEFAULT NULL COMMENT '步骤数组 [{no, action, summary, status}]',
    current_step    INT          NOT NULL DEFAULT 1 COMMENT '当前步号',
    revision        INT          NOT NULL DEFAULT 1 COMMENT '方案版本号（每改一次 +1）',
    status          VARCHAR(16)  NOT NULL DEFAULT 'proposed' COMMENT 'proposed/authorized/running/done/cancelled/expired',
    authorize_token VARCHAR(64)  DEFAULT NULL COMMENT '一次性授权令牌（授权后 5 分钟内可执行）',
    authorized_at   DATETIME     DEFAULT NULL COMMENT '授权时间',
    executed_at     DATETIME     DEFAULT NULL COMMENT '执行完成时间',
    expires_at      DATETIME     DEFAULT NULL COMMENT '计划过期时间（创建 + 30 分钟）',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_plan_user (user_id, status),
    KEY idx_plan_expires (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='Agent 执行计划（B72）';

-- ---------- ② 方案历史（每改一版一行） ----------
CREATE TABLE IF NOT EXISTS ai_plan_revision (
    id          VARCHAR(36) NOT NULL COMMENT '主键（UUID）',
    plan_id     VARCHAR(36) NOT NULL COMMENT 'ai_plan.id',
    revision    INT         NOT NULL COMMENT '版本号，1 起',
    steps_json  JSON        DEFAULT NULL COMMENT '该版本的完整步骤（含 rationale / preview / source）',
    edited_by   VARCHAR(8)  NOT NULL DEFAULT 'ai' COMMENT 'ai=初版 / user=授权前修改',
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_plan_revision (plan_id, revision)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='Agent 方案历史版本（B72）';

-- ---------- ③ 动作账本 ----------
CREATE TABLE IF NOT EXISTS ai_action (
    id                VARCHAR(36)   NOT NULL COMMENT '主键（UUID）',
    plan_id           VARCHAR(36)   NOT NULL COMMENT 'ai_plan.id',
    plan_revision     INT           NOT NULL DEFAULT 1 COMMENT '属于哪一版方案（改方案后旧步保留，便于追溯）',
    step_no           INT           NOT NULL COMMENT '步骤号，1 起',
    user_id           VARCHAR(36)   NOT NULL COMMENT '发起人 employee id',
    action_type       VARCHAR(40)   NOT NULL COMMENT '白名单动作：leave.apply/leave.cancel/approval.batch/notice.publish',
    params_json       JSON          DEFAULT NULL COMMENT '原始参数（dryRun 校验后固化）',
    preview_json      JSON          DEFAULT NULL COMMENT '给用户看的摘要',
    source_json       JSON          DEFAULT NULL COMMENT '原文快照：reason 全文 + facts + 申请人/部门/天数（AI 不改写）',
    rationale         VARCHAR(1000) DEFAULT NULL COMMENT '为什么这么建议（只引用客观事实）',
    before_json       JSON          DEFAULT NULL COMMENT '执行前快照',
    after_json        JSON          DEFAULT NULL COMMENT '执行后快照',
    compensation_json JSON          DEFAULT NULL COMMENT '逆操作参数（没有则为 NULL）',
    status            VARCHAR(16)   NOT NULL DEFAULT 'proposed' COMMENT 'proposed/running/executed/failed/compensated/expired/needs_human',
    idempotency_key   VARCHAR(80)   NOT NULL COMMENT 'planId:stepNo，执行入口防重',
    error             VARCHAR(500)  DEFAULT NULL COMMENT '失败/转人工原因',
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    executed_at       DATETIME      DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_action_idem (idempotency_key),
    KEY idx_action_plan (plan_id, plan_revision, step_no),
    KEY idx_action_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='Agent 动作账本（B72）';

-- ---------- ④ 排序规则对齐（防 ERROR 1267，见 31 批教训） ----------
ALTER TABLE ai_plan CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE ai_plan_revision CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE ai_action CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ---------- ⑤ 自检（只读，打印给迁移记录用；首次全为 0） ----------
SELECT 'ai_plan 行数' AS item, COUNT(*) AS cnt FROM ai_plan;
SELECT 'ai_plan_revision 行数' AS item, COUNT(*) AS cnt FROM ai_plan_revision;
SELECT 'ai_action 行数' AS item, COUNT(*) AS cnt FROM ai_action;
SELECT '三表唯一键' AS item, COUNT(*) AS cnt
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'ai_plan_revision' AND INDEX_NAME = 'uk_plan_revision')
     OR (TABLE_NAME = 'ai_action' AND INDEX_NAME = 'uk_action_idem'));
