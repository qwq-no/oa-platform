-- =============================================================
-- 32-attendance-makeup.sql（B62：考勤补卡闭环）
--
-- 两张账：
--   ① attendance_makeup     补卡申请单 —— 员工发起 → 直属上级审批 → 通过后插 attendance_record(type=makeup)；
--   ② attendance_makeup_log 状态迁移账 —— 同 leave_status_log 风格，每次状态变化一行。
--
-- 口径（plans/62）：
--   * 提醒式：月度扫描只写 notification(type='attendance_reminder')，不自动建单；
--   * 状态：pending → approved / rejected / cancelled（三者均为终态）；
--   * 唯一键 (employee_id, check_date, check_type) 防重复——已驳回/已撤销的单也占这个键，
--     重新申请要先由人事处理（任务书 §四.4 明确"撞了给友好文案"）；
--   * 月度上限默认 3 次，与知识库《考勤打卡使用说明》「每人每月 3 次」一致（配置项
--     attendance.makeup.monthly-limit 可调）。
--
-- 可重放：CREATE TABLE IF NOT EXISTS + INSERT IGNORE，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 补卡申请单 ----------
CREATE TABLE IF NOT EXISTS attendance_makeup (
    id              VARCHAR(36)  NOT NULL COMMENT '主键',
    employee_id     VARCHAR(36)  NOT NULL COMMENT '申请人（员工 ID）',
    department_id   VARCHAR(36)  DEFAULT NULL COMMENT '申请人部门',
    check_date      DATE         NOT NULL COMMENT '要补的那一天',
    check_type      VARCHAR(16)  NOT NULL COMMENT 'check_in / check_out（对齐 attendance_time_config.type）',
    reason          VARCHAR(200) DEFAULT NULL COMMENT '员工填写的原因',
    status          VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'pending / approved / rejected / cancelled',
    approver_id     VARCHAR(36)  DEFAULT NULL COMMENT '实际办理人（员工 ID）',
    approve_time    DATETIME     DEFAULT NULL,
    approve_comment VARCHAR(500) DEFAULT NULL,
    source          VARCHAR(16)  NOT NULL DEFAULT 'manual' COMMENT 'reminder=从提醒进 / manual=自己发起',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_makeup_emp_date_type (employee_id, check_date, check_type),
    KEY idx_makeup_status_date (status, check_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='考勤补卡申请单';

-- ---------- ② 状态迁移账 ----------
CREATE TABLE IF NOT EXISTS attendance_makeup_log (
    id            VARCHAR(36)  NOT NULL COMMENT '主键',
    makeup_id     VARCHAR(36)  NOT NULL COMMENT '补卡单 ID',
    from_status   VARCHAR(20)  DEFAULT NULL COMMENT '迁移前状态，提交申请时为 NULL',
    to_status     VARCHAR(20)  NOT NULL COMMENT '迁移后状态',
    operator_id   VARCHAR(36)  DEFAULT NULL COMMENT '操作人（员工 ID）',
    operator_role VARCHAR(32)  DEFAULT NULL COMMENT '操作人身份（网关 X-User-Roles 原值）',
    reason        VARCHAR(500) DEFAULT NULL COMMENT '原因/审批意见',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_makeup_log_time (makeup_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='考勤补卡状态迁移日志';

-- ---------- ③ 排序规则对齐（防 ERROR 1267，见 31 批教训） ----------
ALTER TABLE attendance_makeup     CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE attendance_makeup_log CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ---------- ④ 权限码（sys_menu 按钮行） ----------
-- 现有考勤只有 checkin/list/config，缺审批权限；不插这两行 + 不授给 manager，
-- 网关层就会把审批接口挡成 403（任务书 §二 明确要求）。
INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES
    ('m-att-mk1', 'm3', '补卡申请', 'button', NULL, NULL, NULL, 'attendance:makeup',         4, 1, 1),
    ('m-att-mk2', 'm3', '补卡审批', 'button', NULL, NULL, NULL, 'attendance:makeup:approve', 5, 1, 1);

-- 补卡申请：全员（员工自己发起）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-att-mk1-r1', 'r1', 'm-att-mk1'),
    ('rm-att-mk1-r2', 'r2', 'm-att-mk1'),
    ('rm-att-mk1-r3', 'r3', 'm-att-mk1'),
    ('rm-att-mk1-r4', 'r4', 'm-att-mk1'),
    ('rm-att-mk1-r5', 'r5', 'm-att-mk1');

-- 补卡审批：管理员 / 总经理 / 部门主管（直属上级）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-att-mk2-r1', 'r1', 'm-att-mk2'),
    ('rm-att-mk2-r2', 'r2', 'm-att-mk2'),
    ('rm-att-mk2-r4', 'r4', 'm-att-mk2');
