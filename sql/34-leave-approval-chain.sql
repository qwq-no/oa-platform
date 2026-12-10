-- =============================================================
-- 34-leave-approval-chain.sql（B60：请假审批链落地）
--
-- 口径（plans/60）：
--   * 提交时按 semantic_rule 算出审批链并**快照**存库：组织架构以后再改，不影响在途单；
--   * 逐级批：当前级候选人之一（或签，D-24）批了才进下一级，最后一级批完才 approved；
--   * 额度只在**终态**扣一次（年假），中间级只推进不扣；
--   * 历史单不破：chain_json IS NULL 的老单继续走「直属上级一次批完」的旧逻辑，
--     所以**不做历史回填**——leave_approval_step 里老单一根行都没有。
--
-- 两张东西：
--   ① leave_request 加三列 current_level / total_levels / chain_json（都有默认值，老单不受影响）；
--   ② 新表 leave_approval_step —— 一单一级一行，candidates_json 存的是**当时**的候选人快照。
--
-- 可重放：ADD COLUMN 逐列查 information_schema，表用 CREATE TABLE IF NOT EXISTS，
-- 连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① leave_request 三列 ----------
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE leave_request ADD COLUMN current_level INT NOT NULL DEFAULT 1 COMMENT ''B60 当前审批级（1 起，与 leave_approval_step.level 对应）'' AFTER status',
    'SELECT ''current_level 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'leave_request' AND COLUMN_NAME = 'current_level');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE leave_request ADD COLUMN total_levels INT NOT NULL DEFAULT 1 COMMENT ''B60 提交时快照的总级数（老单=1）'' AFTER current_level',
    'SELECT ''total_levels 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'leave_request' AND COLUMN_NAME = 'total_levels');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE leave_request ADD COLUMN chain_json JSON NULL COMMENT ''B60 提交时的审批链快照；NULL=历史单（走旧逻辑）'' AFTER total_levels',
    'SELECT ''chain_json 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'leave_request' AND COLUMN_NAME = 'chain_json');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- ② 逐级审批行 ----------
CREATE TABLE IF NOT EXISTS leave_approval_step (
    id              VARCHAR(36)  NOT NULL COMMENT '主键（UUID）',
    leave_id        VARCHAR(36)  NOT NULL COMMENT 'leave_request.id',
    level           INT          NOT NULL COMMENT '审批级序，1 起',
    approver_type   VARCHAR(40)  DEFAULT NULL COMMENT 'resolver 原文：dept_manager / parent_dept_manager / role:xxx / position:xxx',
    label           VARCHAR(40)  DEFAULT NULL COMMENT '中文名，前端直接用（部门负责人 / 上级部门负责人 / 人事总监 / 总经理）',
    candidates_json JSON         DEFAULT NULL COMMENT '候选人快照 [{employeeId, employeeNo, realName, deptName}]',
    decision        VARCHAR(16)  NOT NULL DEFAULT 'waiting' COMMENT 'waiting=未到 / pending=当前级 / approved / rejected / cancelled',
    decided_by      VARCHAR(36)  DEFAULT NULL COMMENT '实际审批人 employee id（D-24：记实际是谁批的）',
    comment         VARCHAR(500) DEFAULT NULL COMMENT '审批意见',
    decided_at      DATETIME     DEFAULT NULL COMMENT '处理时间',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_leave_level (leave_id, level),
    KEY idx_step_decision (decision)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='请假逐级审批行（B60）';

-- ---------- ③ 排序规则对齐（防 ERROR 1267，见 31 批教训） ----------
ALTER TABLE leave_approval_step CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ---------- ④ 自检（只读，打印给迁移记录用） ----------
SELECT 'leave_request +3 列' AS item,
       (SELECT COUNT(*) FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'leave_request'
           AND COLUMN_NAME IN ('current_level', 'total_levels', 'chain_json')) AS cnt;
SELECT '历史 pending 单（chain_json 应为 NULL）' AS item, COUNT(*) AS cnt
  FROM leave_request WHERE status = 'pending';
SELECT 'leave_approval_step 行数（首次为 0）' AS item, COUNT(*) AS cnt
  FROM leave_approval_step;
