-- =============================================================
-- 印章方案（一个文档模板可以有多套印章组合）
--   每个方案 = 若干"印章 + 位置"，盖章时整方案套用。
--   旧的 doc_seal_pos（一模板一条）不再使用，数据清空、表保留。
-- =============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS doc_seal_scheme (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    template_id BIGINT       NOT NULL COMMENT '文档模板',
    name        VARCHAR(64)  NOT NULL COMMENT '方案名（用户自己取）',
    sort_no     INT          NOT NULL DEFAULT 0,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_scheme_template (template_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='印章方案';

CREATE TABLE IF NOT EXISTS doc_seal_scheme_item (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    scheme_id    BIGINT        NOT NULL COMMENT '方案',
    seal_id      BIGINT        NOT NULL COMMENT '印章',
    page         INT           NOT NULL DEFAULT 1,
    x_pct        DECIMAL(6,3)  NOT NULL,
    y_pct        DECIMAL(6,3)  NOT NULL,
    diameter_pct DECIMAL(6,3)  NULL,
    diameter_mm  DECIMAL(5,1)  NULL,
    opacity      DECIMAL(4,2)  NOT NULL DEFAULT 1.00,
    PRIMARY KEY (id),
    KEY idx_item_scheme (scheme_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='印章方案里的每个章';

-- 旧的一模板一条位置数据：按约定直接丢弃（表留着，代码不再写它）
DELETE FROM doc_seal_pos;
