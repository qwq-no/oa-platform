-- =============================================================
-- 31-leave-loop.sql（B61：请假业务闭环）
--
-- 三张账：
--   ① leave_balance    额度账 —— 只对 annual 建账，按工龄给 total_days，used_days + version 乐观锁；
--   ② leave_status_log 状态迁移账 —— 每次状态变化一行，记谁/什么身份/为什么；
--   ③ domain_event     可靠事件 —— 审批通过同事务落一行 pending，AFTER_COMMIT 消费，失败标 failed + retry++。
--
-- 口径（plans/61）：
--   * leave_request.status 沿用既有小写取值，只**新增取值** cancelled / closed，不改列定义：
--       pending → approved / rejected / cancelled
--       approved → cancelled / closed
--       rejected / cancelled / closed 为终态
--   * 额度：满 1 年 5 天 / 满 10 年 10 天 / 满 20 年 15 天；不满 1 年 0 天（按本公司入职日期算）；
--   * 本批只对 annual 限额，sick / personal / marriage 不限额（仍保留 leave_type 维度）；
--   * 跨年按 start_date 所在年份计入（不做按天拆分）。
--
-- 可重放：CREATE TABLE IF NOT EXISTS / 回填 INSERT ... ON DUPLICATE KEY UPDATE id=id，连跑两次 exit=0。
-- 回填只补"缺账"：已有账行一律不动（避免把应用扣减的 used_days 覆盖回去）。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 额度账 ----------
CREATE TABLE IF NOT EXISTS leave_balance (
    id          VARCHAR(36)   NOT NULL COMMENT '主键',
    employee_id VARCHAR(36)   NOT NULL COMMENT '员工 ID',
    leave_type  VARCHAR(16)   NOT NULL COMMENT '假期类型，本批只建 annual',
    year        INT           NOT NULL COMMENT '按 start_date 所在年份计',
    total_days  DECIMAL(5,1)  NOT NULL COMMENT '按工龄算的年度总额度',
    used_days   DECIMAL(5,1)  NOT NULL DEFAULT 0 COMMENT '已批准占用天数',
    version     INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_employee_type_year (employee_id, leave_type, year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='请假额度账（按员工+类型+年度）';

-- ---------- ② 状态迁移账 ----------
CREATE TABLE IF NOT EXISTS leave_status_log (
    id            VARCHAR(36)  NOT NULL COMMENT '主键',
    leave_id      VARCHAR(36)  NOT NULL COMMENT '请假单 ID',
    from_status   VARCHAR(20)  DEFAULT NULL COMMENT '迁移前状态，提交申请时为 NULL',
    to_status     VARCHAR(20)  NOT NULL COMMENT '迁移后状态',
    operator_id   VARCHAR(36)  DEFAULT NULL COMMENT '操作人（员工 ID）',
    operator_role VARCHAR(32)  DEFAULT NULL COMMENT '操作人身份（网关 X-User-Roles 原值）',
    reason        VARCHAR(500) DEFAULT NULL COMMENT '原因/审批意见',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_leave_time (leave_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='请假状态迁移日志';

-- ---------- ③ 可靠事件 ----------
CREATE TABLE IF NOT EXISTS domain_event (
    id           VARCHAR(36)  NOT NULL COMMENT '主键',
    event_type   VARCHAR(64)  NOT NULL COMMENT '事件类型，如 leave.approved',
    payload      JSON         DEFAULT NULL COMMENT '事件载荷',
    status       VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'pending / done / failed',
    retry        INT          NOT NULL DEFAULT 0 COMMENT '消费重试次数',
    error        VARCHAR(500) DEFAULT NULL COMMENT '最近一次失败原因',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at DATETIME     DEFAULT NULL COMMENT '消费完成时间',
    PRIMARY KEY (id),
    KEY idx_type_status_time (event_type, status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='领域事件（事务内落表 + AFTER_COMMIT 消费）';

-- ---------- ④ 排序规则对齐（既有表都是 utf8mb4_unicode_ci） ----------
-- MySQL 8 新建表默认落 utf8mb4_0900_ai_ci，与 leave_request.id / sys_employee.id 比较会报
-- ERROR 1267 "Illegal mix of collations"。这里统一回 utf8mb4_unicode_ci；
-- 对已经是该排序规则的表是空操作，重跑安全（表很小，重写代价可忽略）。
ALTER TABLE leave_balance   CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE leave_status_log CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE domain_event    CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ---------- ⑤ 回填：既有"已批准年假"折算 used_days ----------
-- 只补缺账（ON DUPLICATE KEY UPDATE id=id），重跑不会重复累加。
INSERT INTO leave_balance (id, employee_id, leave_type, year, total_days, used_days, version)
SELECT CONCAT('lb-', MD5(CONCAT(t.employee_id, '-annual-', t.y))) AS id,
       t.employee_id,
       'annual',
       t.y,
       GREATEST(
           CASE
               WHEN t.yrs >= 20 THEN 15.0
               WHEN t.yrs >= 10 THEN 10.0
               WHEN t.yrs >= 1 THEN 5.0
               ELSE 0.0
           END,
           t.used_days
       ) AS total_days,
       t.used_days,
       0
FROM (
    SELECT lr.employee_id                                   AS employee_id,
           YEAR(lr.start_date)                              AS y,
           TIMESTAMPDIFF(YEAR, e.hire_date, CURDATE())      AS yrs,
           SUM(lr.duration_days)                            AS used_days
    FROM leave_request lr
    JOIN sys_employee e ON e.id = lr.employee_id
    WHERE lr.leave_type = 'annual'
      AND lr.status IN ('approved', 'closed')
      AND YEAR(lr.start_date) = YEAR(CURDATE())
    GROUP BY lr.employee_id, YEAR(lr.start_date), TIMESTAMPDIFF(YEAR, e.hire_date, CURDATE())
) t
ON DUPLICATE KEY UPDATE id = id;

