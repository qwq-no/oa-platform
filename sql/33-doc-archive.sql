-- =============================================================
-- 33-doc-archive.sql（B63：单证归档闭环）
--
-- 三样东西：
--   ① doc_archive     档案台账 —— 生成成功即登记（file_id 唯一做幂等键），撤销只改状态不删行；
--   ② doc_archive_seq 取号表 —— 按「类别 + 年份」原子取号（SELECT ... FOR UPDATE），
--      绝不用 MAX(archive_no)+1（并发会撞号）；
--   ③ 权限码 document:archive / document:archive:manage（sys_menu 两行 + 授 admin/manager）。
--
-- 口径（plans/63）：
--   * 档案号 = {类别码}-{YYYY}-{6 位序号}，类别码 GW=公文 / DJ=单证；
--   * 保管期：公文 30 年、单证 10 年、0=永久（永久则 due_date 为 NULL）；
--   * 到期提醒靠 notified_at 幂等，重跑不重复发；
--   * 归档失败不影响生成结果（事件标 failed，可 rebuild 补登记）。
--
-- 可重放：CREATE TABLE IF NOT EXISTS + INSERT IGNORE，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 档案台账 ----------
CREATE TABLE IF NOT EXISTS doc_archive (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    archive_no       VARCHAR(32)  NOT NULL COMMENT '档案号：{GW|DJ}-{YYYY}-{6 位序号}',
    file_id          BIGINT       NOT NULL COMMENT '指向 doc_file.id（幂等键）',
    template_id      BIGINT       DEFAULT NULL COMMENT '生成时用的模板 ID（补登记可能为空）',
    template_code    VARCHAR(64)  DEFAULT NULL COMMENT '模板 code 快照',
    template_name    VARCHAR(200) DEFAULT NULL COMMENT '模板名快照',
    title            VARCHAR(200) DEFAULT NULL COMMENT '档案题名，默认「模板名 + 生成日期」',
    category         VARCHAR(16)  NOT NULL COMMENT 'GW=公文 / DJ=单证（由 doc_template.doc_type 映射，未知归 DJ）',
    generated_by     VARCHAR(64)  DEFAULT NULL COMMENT '生成人 employee_no（补登记时为上传者 userId）',
    signer_id        VARCHAR(64)  DEFAULT NULL COMMENT '签名人（来自 doc_signed / 生成事件）',
    cert_fingerprint CHAR(64)     DEFAULT NULL COMMENT '签名证书指纹',
    verify_valid     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '验签是否通过：1 通过 / 0 未签或无效',
    retention_years  INT          NOT NULL DEFAULT 10 COMMENT '保管年限：30 / 10 / 0=永久',
    due_date         DATE         DEFAULT NULL COMMENT '到期日；永久归档为 NULL',
    status           VARCHAR(16)  NOT NULL DEFAULT 'archived' COMMENT 'archived / void（撤销归档）',
    notified_at      DATETIME     DEFAULT NULL COMMENT '到期提醒发送时间；非空即不再发（幂等）',
    remark           VARCHAR(200) DEFAULT NULL COMMENT '备注（撤销原因等）',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_archive_no (archive_no),
    UNIQUE KEY uk_archive_file (file_id),
    KEY idx_archive_status_due (status, due_date),
    KEY idx_archive_category (category),
    KEY idx_archive_template (template_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='文档档案台账';

-- ---------- ② 取号表 ----------
CREATE TABLE IF NOT EXISTS doc_archive_seq (
    category VARCHAR(16) NOT NULL COMMENT 'GW / DJ',
    year     INT         NOT NULL COMMENT '档案年份',
    next_no  INT         NOT NULL DEFAULT 0 COMMENT '已发出的最大序号',
    PRIMARY KEY (category, year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='档案号取号器';

-- ---------- ③ 排序规则对齐（防 ERROR 1267，见 31 批教训） ----------
ALTER TABLE doc_archive     CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE doc_archive_seq CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ---------- ④ 权限码（sys_menu 按钮行） ----------
-- 只授 admin / general_manager / manager：查台账与撤销/扫描都是管理动作，普通员工不该看到。
-- 注意：m-doc-p6 已被 seal:approve 占用，新码从 p8 起编（p7 已由本批插入档案管理）。
INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES
    ('m-doc-p8', 'm-doc-1', '档案台账', 'button', NULL, NULL, NULL, 'document:archive',        8, 1, 1),
    ('m-doc-p7', 'm-doc-1', '档案管理', 'button', NULL, NULL, NULL, 'document:archive:manage', 7, 1, 1);

INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p8-r1', 'r1', 'm-doc-p8'),
    ('rm-doc-p8-r2', 'r2', 'm-doc-p8'),
    ('rm-doc-p8-r4', 'r4', 'm-doc-p8'),
    ('rm-doc-p7-r1', 'r1', 'm-doc-p7'),
    ('rm-doc-p7-r2', 'r2', 'm-doc-p7'),
    ('rm-doc-p7-r4', 'r4', 'm-doc-p7');
