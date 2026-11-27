-- =============================================================
-- 模板字段绑定（v2：单元格 / 绝对坐标框 两种模式）
-- 复用 doc_template 作为模板头（docx_file_id 即底稿）
-- =============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS doc_layout_field (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    template_id  BIGINT       NOT NULL COMMENT '所属模板（doc_template.id）',
    field_key    VARCHAR(64)  NOT NULL COMMENT '绑定字段键，如 amount',
    label        VARCHAR(64)           DEFAULT NULL COMMENT '显示名',
    bind_type    VARCHAR(10)  NOT NULL DEFAULT 'CELL' COMMENT 'CELL 表格单元格 / BOX 绝对坐标框',

    -- CELL 模式：逻辑坐标（与抽取结果的 t/r/c 一致）
    t            INT                   DEFAULT NULL COMMENT '表序号，从 0 开始',
    r            INT                   DEFAULT NULL COMMENT '逻辑行号',
    c            INT                   DEFAULT NULL COMMENT '逻辑起始列',

    -- BOX 模式：百分比坐标
    page         INT          NOT NULL DEFAULT 1,
    x_pct        DECIMAL(6,3)          DEFAULT NULL,
    y_pct        DECIMAL(6,3)          DEFAULT NULL,
    w_pct        DECIMAL(6,3)          DEFAULT NULL,
    h_pct        DECIMAL(6,3)          DEFAULT NULL,

    -- 附加文字：放前放后由用户决定，如 ¥ + 值 + 元
    prefix_text  VARCHAR(64)           DEFAULT NULL,
    suffix_text  VARCHAR(64)           DEFAULT NULL,

    -- 样式
    font_family  VARCHAR(64)           DEFAULT NULL,
    font_size    DECIMAL(4,1)          DEFAULT NULL,
    bold         TINYINT      NOT NULL DEFAULT 0,
    align        VARCHAR(10)  NOT NULL DEFAULT 'LEFT' COMMENT 'LEFT/CENTER/RIGHT',
    color        VARCHAR(9)   NOT NULL DEFAULT '#000000',

    sort_no      INT          NOT NULL DEFAULT 0,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_doc_layout_field_template (template_id),
    UNIQUE KEY uk_doc_layout_field (template_id, field_key),
    CONSTRAINT ck_doc_layout_field_bind CHECK (bind_type IN ('CELL', 'BOX')),
    CONSTRAINT ck_doc_layout_field_align CHECK (align IN ('LEFT', 'CENTER', 'RIGHT'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='模板字段绑定';
