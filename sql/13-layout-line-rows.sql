-- =============================================================
-- 锚点行数：一条红线 = 1 行；值需要换行时把行数调大
-- 说明：坐标框（BOX）是主锚点，行数决定框高与最多画几行
-- =============================================================

SET NAMES utf8mb4;

ALTER TABLE doc_layout_field
    ADD COLUMN line_rows INT NOT NULL DEFAULT 1 COMMENT '值区域可容纳的行数（1=单行红线）' AFTER h_pct;

-- 旧数据统一按单行处理
UPDATE doc_layout_field SET line_rows = 1 WHERE line_rows IS NULL OR line_rows < 1;
