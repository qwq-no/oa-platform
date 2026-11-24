-- =============================================================
-- 文档智能处理模块（M0 建表）
-- 归属：oa-business-service 的 document 包
-- 说明：与既有业务表同库（oa_platform），以 doc_ 前缀隔离
-- =============================================================

SET NAMES utf8mb4;

-- 上传文件
CREATE TABLE IF NOT EXISTS doc_file (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    file_name    VARCHAR(255) NOT NULL COMMENT '原始文件名',
    file_path    VARCHAR(500) NOT NULL COMMENT '相对存储根目录的路径',
    sha256       CHAR(64)     NOT NULL COMMENT '文件内容 SHA-256，用于幂等与去重',
    size_bytes   BIGINT       NOT NULL DEFAULT 0 COMMENT '字节数',
    mime         VARCHAR(128)          DEFAULT NULL COMMENT 'MIME 类型',
    uploader_id  VARCHAR(64)           DEFAULT NULL COMMENT '上传人 userId',
    dept_id      BIGINT                DEFAULT NULL COMMENT '上传人部门，用于可见范围',
    deleted      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_file_sha256 (sha256),
    KEY idx_doc_file_uploader (uploader_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='文档文件';

-- 单据类型
CREATE TABLE IF NOT EXISTS doc_type (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    code       VARCHAR(64) NOT NULL COMMENT '类型编码，如 CONTRACT / INVOICE / BOOKING',
    name       VARCHAR(64) NOT NULL COMMENT '显示名',
    active     TINYINT     NOT NULL DEFAULT 1,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_type_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='单据类型';

-- 字段名录与字段字典（名录 = recall 的分母，按单据类型固定，不随模板变化）
CREATE TABLE IF NOT EXISTS doc_field_dict (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    doc_type    VARCHAR(64)  NOT NULL COMMENT '所属单据类型编码',
    field_key   VARCHAR(64)  NOT NULL COMMENT '字段键，如 contractNo',
    label       VARCHAR(64)  NOT NULL COMMENT '中文标签，如 合同编号',
    synonyms    JSON                  DEFAULT NULL COMMENT '同义词数组，支撑别名匹配',
    value_type  VARCHAR(32)  NOT NULL DEFAULT 'STRING' COMMENT 'STRING/DATE/AMOUNT/QUANTITY/ENUM',
    format_rule VARCHAR(255)          DEFAULT NULL COMMENT '格式约束，如 ^\\d{4}-\\d{2}-\\d{2}$',
    sample      VARCHAR(255)          DEFAULT NULL COMMENT '示例值，供模型 few-shot 使用',
    required    TINYINT      NOT NULL DEFAULT 0,
    sort_no     INT          NOT NULL DEFAULT 0,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_field_dict (doc_type, field_key),
    KEY idx_doc_field_dict_type (doc_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='字段名录与字段字典';

-- 模板（模板字段映射以 jsonb 形式存一列，不单开表）
CREATE TABLE IF NOT EXISTS doc_template (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    code         VARCHAR(64)  NOT NULL COMMENT '模板编码',
    name         VARCHAR(128) NOT NULL COMMENT '模板名称',
    doc_type     VARCHAR(64)  NOT NULL COMMENT '适用单据类型',
    docx_file_id BIGINT       NOT NULL COMMENT '模板 docx 文件 ID',
    field_map    JSON                  DEFAULT NULL COMMENT '模板占位符 -> doc_field_dict.field_key 的映射',
    status       TINYINT      NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
    created_by   VARCHAR(64)           DEFAULT NULL,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_template_code (code),
    KEY idx_doc_template_type (doc_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='文档模板';

-- 抽取任务（状态机 + 幂等键）
CREATE TABLE IF NOT EXISTS doc_extract_task (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    file_id     BIGINT       NOT NULL COMMENT 'doc_file.id',
    doc_type    VARCHAR(64)  NOT NULL,
    template_id BIGINT                DEFAULT NULL,
    status      VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/SUCCESS/FAILED',
    idem_key    CHAR(64)     NOT NULL COMMENT '幂等键：sha256(fileHash|docType|templateId)',
    error_msg   VARCHAR(500)          DEFAULT NULL,
    cost_ms     BIGINT                DEFAULT NULL,
    created_by  VARCHAR(64)           DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_extract_task_idem (idem_key),
    KEY idx_doc_extract_task_file (file_id),
    CONSTRAINT ck_doc_extract_task_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCESS', 'FAILED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='抽取任务';

-- 抽取结果（结构约束：字段名录 = 命中 ∪ unrecognized；无证据不落库）
CREATE TABLE IF NOT EXISTS doc_extract_result (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    task_id           BIGINT        NOT NULL,
    field_key         VARCHAR(64)   NOT NULL,
    quote             VARCHAR(1000)          DEFAULT NULL COMMENT '原文片段，空则表示未命中',
    page              INT                    DEFAULT NULL COMMENT '页码，从 1 开始',
    t                 INT                    DEFAULT NULL COMMENT '表序号，文档内从 0 开始',
    r                 INT                    DEFAULT NULL COMMENT '逻辑行号',
    c                 INT                    DEFAULT NULL COMMENT '逻辑起始列',
    span              INT           NOT NULL DEFAULT 1 COMMENT '横向合并占列数',
    row_span          INT           NOT NULL DEFAULT 1 COMMENT '纵向合并续行数',
    confidence        DECIMAL(4, 3)          DEFAULT NULL,
    status            VARCHAR(20)   NOT NULL COMMENT 'MATCHED/UNRECOGNIZED/REJECTED',
    reject_reason     VARCHAR(255)           DEFAULT NULL COMMENT '一致性校验失败原因',
    extractor_version VARCHAR(32)   NOT NULL COMMENT '规则版本，如 docx-grid-v1.0',
    extraction_mode   VARCHAR(20)   NOT NULL COMMENT 'RULE_BASED / LLM_ASSISTED',
    text_hash         CHAR(64)               DEFAULT NULL COMMENT '文档文本 sha256，保证可复现',
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_extract_result_task (task_id),
    CONSTRAINT ck_doc_extract_result_status
        CHECK (status IN ('MATCHED', 'UNRECOGNIZED', 'REJECTED')),
    CONSTRAINT ck_doc_extract_result_mode
        CHECK (extraction_mode IN ('RULE_BASED', 'LLM_ASSISTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='抽取结果';

-- 印章
CREATE TABLE IF NOT EXISTS doc_seal (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    name       VARCHAR(64)  NOT NULL COMMENT '印章名称，如 合同专用章',
    dept_id    BIGINT                DEFAULT NULL COMMENT '归属部门',
    image_path VARCHAR(500) NOT NULL COMMENT '印章图（透明底 PNG）相对路径',
    owner_id   VARCHAR(64)           DEFAULT NULL COMMENT '保管人 userId',
    active     TINYINT      NOT NULL DEFAULT 1,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_seal_dept (dept_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='电子印章';

-- 盖章坐标（模板级，百分比，换纸张/DPI 不失效）
CREATE TABLE IF NOT EXISTS doc_seal_pos (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    template_id  BIGINT        NOT NULL,
    seal_id      BIGINT        NOT NULL,
    page         INT           NOT NULL DEFAULT 1 COMMENT '页码，从 1 开始',
    x_pct        DECIMAL(6, 3) NOT NULL COMMENT '左上角 X 百分比',
    y_pct        DECIMAL(6, 3) NOT NULL COMMENT '左上角 Y 百分比（自页面顶部算）',
    diameter_pct DECIMAL(6, 3) NOT NULL COMMENT '直径占页面宽度的百分比',
    opacity      DECIMAL(4, 2) NOT NULL DEFAULT 1.00,
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_seal_pos_template (template_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='模板盖章坐标';

-- 已签文件
CREATE TABLE IF NOT EXISTS doc_signed (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    source_file_id   BIGINT                DEFAULT NULL COMMENT '来源文件',
    file_path        VARCHAR(500) NOT NULL,
    file_hash        CHAR(64)     NOT NULL COMMENT '签名后文件 SHA-256',
    cert_fingerprint CHAR(64)              DEFAULT NULL COMMENT '证书指纹 SHA-256，验签时说明用了哪张证书',
    signer_id        VARCHAR(64)           DEFAULT NULL,
    signed_at        DATETIME              DEFAULT NULL,
    verify_status    VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'VALID/INVALID/UNKNOWN',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_signed_hash (file_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='已签文件';

-- 基础知识数据：单据类型
INSERT IGNORE INTO doc_type (code, name, active) VALUES
    ('CONTRACT', '合同', 1),
    ('INVOICE',  '发票', 1),
    ('BOOKING',  '托运单', 1);
