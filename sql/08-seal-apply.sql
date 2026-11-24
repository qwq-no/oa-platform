-- =============================================================
-- 用印申请与授权（M5.5）
-- =============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS doc_seal_apply (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    biz_no          VARCHAR(32)  NOT NULL COMMENT '申请单号 YJ-yyyyMMdd-0001',
    file_id         BIGINT       NOT NULL COMMENT '待盖章文件',
    seal_id         BIGINT       NOT NULL COMMENT '申请使用的印章',
    applicant_id    VARCHAR(64)  NOT NULL,
    dept_id         BIGINT                DEFAULT NULL,
    reason          VARCHAR(255) NOT NULL COMMENT '用印事由',
    copies          INT          NOT NULL DEFAULT 1,
    status          VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    approver_id     VARCHAR(64)           DEFAULT NULL,
    approved_at     DATETIME              DEFAULT NULL,
    reject_reason   VARCHAR(255)          DEFAULT NULL,
    stamped_file_id BIGINT                DEFAULT NULL,
    signed_id       BIGINT                DEFAULT NULL,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_seal_apply_biz_no (biz_no),
    KEY idx_doc_seal_apply_status (status),
    KEY idx_doc_seal_apply_applicant (applicant_id),
    CONSTRAINT ck_doc_seal_apply_status
        CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'USED', 'CANCELED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用印申请';

CREATE TABLE IF NOT EXISTS doc_seal_grant (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    role_id    VARCHAR(36)          DEFAULT NULL COMMENT '按角色授权',
    user_id    VARCHAR(64)          DEFAULT NULL COMMENT '按人授权（优先）',
    seal_id    BIGINT               DEFAULT NULL COMMENT '为空表示该部门全部印章',
    dept_id    BIGINT               DEFAULT NULL,
    mode       VARCHAR(20) NOT NULL DEFAULT 'APPLY' COMMENT 'DIRECT 免审 / APPLY 需申请',
    max_copies INT                  DEFAULT NULL,
    expire_at  DATETIME             DEFAULT NULL,
    created_by VARCHAR(64)          DEFAULT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_seal_grant_user (user_id),
    KEY idx_doc_seal_grant_role (role_id),
    CONSTRAINT ck_doc_seal_grant_mode CHECK (mode IN ('DIRECT', 'APPLY'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用印授权';

-- 审批权限：部门负责人、行政、管理员、总经理
INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-doc-p6', 'm-doc-1', '审批用印', 'button', NULL, NULL, NULL, 'seal:approve', 6, 1, 1);

INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p6-r1', 'r1', 'm-doc-p6'),
    ('rm-doc-p6-r2', 'r2', 'm-doc-p6'),
    ('rm-doc-p6-r3', 'r3', 'm-doc-p6'),
    ('rm-doc-p6-r4', 'r4', 'm-doc-p6');
