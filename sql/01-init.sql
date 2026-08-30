-- ============================================
-- OA 办公系统 — 数据库初始化脚本（全新建库用）
-- Database: oa_platform
-- 15 张表 + 预置角色/菜单数据
--
-- 已集成历史迁移（原 sql/15-op-log-and-cleanup.sql，已删除合并至此）：
--   - 新建业务操作日志表 oa_operation_log（按月 RANGE 分区，保留 180 天定时清理）
--   - sys_user 去除冗余列 user_code（username/employee_no 已唯一）
--   - attendance_record 去除死字段 check_in_location / remark
-- 全新建库执行本脚本 + 02-seed.sql 即可，无需再跑任何迁移脚本。
-- ============================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS oa_platform
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE oa_platform;

-- ============================================
-- 一、系统服务表（oa-system-service）
-- ============================================

-- 1. 用户登录账号（从 snake 迁移）
DROP TABLE IF EXISTS sys_user_role;
DROP TABLE IF EXISTS sys_role_menu;
DROP TABLE IF EXISTS sys_refresh_token;
DROP TABLE IF EXISTS sys_employee;
DROP TABLE IF EXISTS sys_department;
DROP TABLE IF EXISTS sys_user;
DROP TABLE IF EXISTS sys_role;
DROP TABLE IF EXISTS sys_menu;
DROP TABLE IF EXISTS attendance_record;
DROP TABLE IF EXISTS leave_request;
DROP TABLE IF EXISTS notification_user;
DROP TABLE IF EXISTS notification;
DROP TABLE IF EXISTS oa_operation_log;
DROP TABLE IF EXISTS attendance_time_config;
DROP TABLE IF EXISTS employee_report_relation;

CREATE TABLE sys_user (
    id                VARCHAR(36)  PRIMARY KEY,
    username          VARCHAR(50)  NOT NULL UNIQUE,
    password_hash     VARCHAR(255) NOT NULL,
    failed_login_count INT         DEFAULT 0,
    lockout_until     DATETIME     DEFAULT NULL,
    password_changed_at DATETIME   DEFAULT NULL,
    is_active         TINYINT(1)   DEFAULT 1,
    last_login_at     DATETIME     DEFAULT NULL,
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. Refresh Token 轮转（从 snake 迁移）
CREATE TABLE sys_refresh_token (
    id            VARCHAR(36)  PRIMARY KEY,
    user_id       VARCHAR(36)  NOT NULL,
    token_hash    VARCHAR(64)  NOT NULL,
    issued_at     DATETIME     NOT NULL,
    expires_at    DATETIME     NOT NULL,
    revoked       TINYINT(1)   DEFAULT 0,
    revoked_at    DATETIME     DEFAULT NULL,
    replaced_by   VARCHAR(36)  DEFAULT NULL,
    device_info   VARCHAR(255) DEFAULT NULL,
    ip            VARCHAR(45)  DEFAULT NULL,
    last_used_at  DATETIME     DEFAULT NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user_id (user_id),
    INDEX idx_token_hash (token_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. 部门（树形结构）
CREATE TABLE sys_department (
    id          VARCHAR(36)  PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    parent_id   VARCHAR(36)  DEFAULT NULL,
    sort_order  INT          DEFAULT 0,
    manager_id  VARCHAR(36)  DEFAULT NULL,
    status      TINYINT(1)   DEFAULT 1,
    deleted_at  DATETIME     DEFAULT NULL COMMENT '删除时间',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_parent_id (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. 员工档案
CREATE TABLE sys_employee (
    id            VARCHAR(36)  PRIMARY KEY,
    user_id       VARCHAR(36)  NOT NULL UNIQUE,
    department_id VARCHAR(36)  DEFAULT NULL,
    employee_no   VARCHAR(20)  NOT NULL UNIQUE,
    real_name     VARCHAR(50)  NOT NULL,
    gender        TINYINT(1)   DEFAULT NULL,
    phone         VARCHAR(20)  DEFAULT NULL,
    email         VARCHAR(100) DEFAULT NULL,
    hire_date     DATE         DEFAULT NULL,
    position      VARCHAR(100) DEFAULT NULL,
    status        TINYINT(1)   DEFAULT 1,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_department_id (department_id),
    INDEX idx_employee_no (employee_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5. 角色
CREATE TABLE sys_role (
    id          VARCHAR(36)  PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL UNIQUE,
    name        VARCHAR(50)  NOT NULL,
    description VARCHAR(200) DEFAULT NULL,
    scope       TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '数据范围: 1=仅个人, 2=管辖内, 3=整个公司',
    status      TINYINT(1)   DEFAULT 1,
    deleted_at  DATETIME     DEFAULT NULL COMMENT '删除时间',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6. 用户-角色关联
CREATE TABLE sys_user_role (
    id      VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL,
    role_id VARCHAR(36) NOT NULL,
    UNIQUE KEY uk_user_role (user_id, role_id),
    INDEX idx_role_id (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 7. 菜单权限
CREATE TABLE sys_menu (
    id          VARCHAR(36)  PRIMARY KEY,
    parent_id   VARCHAR(36)  DEFAULT NULL,
    name        VARCHAR(50)  NOT NULL,
    type        VARCHAR(20)  NOT NULL DEFAULT 'menu',
    path        VARCHAR(200) DEFAULT NULL,
    component   VARCHAR(200) DEFAULT NULL,
    icon        VARCHAR(50)  DEFAULT NULL,
    permission  VARCHAR(100) DEFAULT NULL,
    sort_order  INT          DEFAULT 0,
    status      TINYINT(1)   DEFAULT 1,
    visible     TINYINT(1)   DEFAULT 1,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_parent_id (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 8. 角色-菜单关联
CREATE TABLE sys_role_menu (
    id      VARCHAR(36) PRIMARY KEY,
    role_id VARCHAR(36) NOT NULL,
    menu_id VARCHAR(36) NOT NULL,
    UNIQUE KEY uk_role_menu (role_id, menu_id),
    INDEX idx_menu_id (menu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================
-- 二、业务服务表（oa-business-service）
-- ============================================

-- 9. 考勤时间段配置
CREATE TABLE attendance_time_config (
    id          VARCHAR(36)  PRIMARY KEY,
    label       VARCHAR(50)  NOT NULL,
    type        VARCHAR(20)  NOT NULL DEFAULT 'check_in',
    start_time  TIME         NOT NULL,
    end_time    TIME         NOT NULL,
    sort_order  INT          DEFAULT 1,
    status      TINYINT(1)   DEFAULT 1,
    deleted_at  DATETIME     DEFAULT NULL COMMENT '删除时间',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10. 考勤记录
CREATE TABLE attendance_record (
    id               VARCHAR(36)  PRIMARY KEY,
    employee_id      VARCHAR(36)  NOT NULL,
    time_config_id   VARCHAR(36)  NOT NULL,
    check_in_date    DATE         NOT NULL,
    check_in_time    DATETIME     NOT NULL,
    check_in_type    VARCHAR(20)  NOT NULL DEFAULT 'normal',
    check_in_ip      VARCHAR(45)  DEFAULT NULL,
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_employee_date (employee_id, check_in_date),
    UNIQUE KEY uk_employee_date_config (employee_id, check_in_date, time_config_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 11. 请假申请
CREATE TABLE leave_request (
    id              VARCHAR(36)  PRIMARY KEY,
    employee_id     VARCHAR(36)  NOT NULL,
    department_id   VARCHAR(36)  DEFAULT NULL,
    leave_type      VARCHAR(20)  NOT NULL,
    start_date      DATE         NOT NULL,
    end_date        DATE         NOT NULL,
    duration_days   DECIMAL(5,1) NOT NULL,
    reason          TEXT         DEFAULT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'pending',
    approver_id     VARCHAR(36)  DEFAULT NULL,
    approve_time    DATETIME     DEFAULT NULL,
    approve_comment VARCHAR(500) DEFAULT NULL,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_employee_status (employee_id, status),
    INDEX idx_department_status (department_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 12. 通知公告
CREATE TABLE notification (
    id           VARCHAR(36)  PRIMARY KEY,
    title        VARCHAR(200) NOT NULL,
    content      TEXT         NOT NULL,
    type         VARCHAR(20)  NOT NULL DEFAULT 'notice',
    target_type  VARCHAR(20)  NOT NULL DEFAULT 'all' COMMENT 'all=全员广播, specific=定向推送',
    target_info  VARCHAR(500) DEFAULT NULL COMMENT '推送目标描述',
    publisher_id VARCHAR(36)  NOT NULL,
    publish_time DATETIME     NOT NULL,
    status       TINYINT(1)   DEFAULT 1,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_publish_time (publish_time DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 13. 通知已读状态
CREATE TABLE notification_user (
    id              VARCHAR(36) PRIMARY KEY,
    notification_id VARCHAR(36) NOT NULL,
    user_id         VARCHAR(36) NOT NULL,
    is_read         TINYINT(1)  DEFAULT 0,
    read_at         DATETIME    DEFAULT NULL,
    UNIQUE KEY uk_notification_user (notification_id, user_id),
    INDEX idx_user_read (user_id, is_read)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 14. 员工汇报关系
CREATE TABLE employee_report_relation (
    id             VARCHAR(36)  PRIMARY KEY,
    superior_id    VARCHAR(36)  NOT NULL COMMENT '上级员工ID (sys_employee.id)',
    subordinate_id VARCHAR(36)  NOT NULL COMMENT '下属员工ID (sys_employee.id)',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_superior_subordinate (superior_id, subordinate_id),
    INDEX idx_superior_id (superior_id),
    INDEX idx_subordinate_id (subordinate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================
-- 三、业务操作日志（oa-operation-log）
-- ============================================
-- 15. 业务操作日志（按月 RANGE 分区，供管理员查询，保留 180 天定时清理）
--    注意：分区键 created_at 必须包含在主键中，故主键 = (id, created_at)
CREATE TABLE oa_operation_log (
    id           BIGINT UNSIGNED AUTO_INCREMENT,
    user_id      VARCHAR(36)  DEFAULT NULL COMMENT '操作人登录账号ID (sys_user.id)',
    user_name    VARCHAR(50)  DEFAULT NULL COMMENT '操作人姓名（冗余）',
    module       VARCHAR(50)  NOT NULL COMMENT '模块: auth/employee/department/role/menu/attendance/leave/notification',
    action       VARCHAR(50)  NOT NULL COMMENT '动作: create/update/delete/disable/restore/assign/apply/approve/publish/login/logout...',
    business_id  VARCHAR(100) DEFAULT NULL COMMENT '业务对象ID',
    detail       VARCHAR(500) DEFAULT NULL COMMENT '一句话摘要',
    ip           VARCHAR(45)  DEFAULT NULL COMMENT '来源IP（登录/敏感操作记录）',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录时间',
    KEY idx_user (user_id),
    KEY idx_module_action (module, action),
    KEY idx_business (business_id),
    PRIMARY KEY (id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
PARTITION BY RANGE (TO_DAYS(created_at)) (
    PARTITION p000000 VALUES LESS THAN (TO_DAYS('2026-01-01')),
    PARTITION p202601 VALUES LESS THAN (TO_DAYS('2026-02-01')),
    PARTITION p202602 VALUES LESS THAN (TO_DAYS('2026-03-01')),
    PARTITION p202603 VALUES LESS THAN (TO_DAYS('2026-04-01')),
    PARTITION p202604 VALUES LESS THAN (TO_DAYS('2026-05-01')),
    PARTITION p202605 VALUES LESS THAN (TO_DAYS('2026-06-01')),
    PARTITION p202606 VALUES LESS THAN (TO_DAYS('2026-07-01')),
    PARTITION p202607 VALUES LESS THAN (TO_DAYS('2026-08-01')),
    PARTITION p202608 VALUES LESS THAN (TO_DAYS('2026-09-01')),
    PARTITION p202609 VALUES LESS THAN (TO_DAYS('2026-10-01')),
    PARTITION p202610 VALUES LESS THAN (TO_DAYS('2026-11-01')),
    PARTITION p202611 VALUES LESS THAN (TO_DAYS('2026-12-01')),
    PARTITION p202612 VALUES LESS THAN (TO_DAYS('2027-01-01'))
);
