-- =============================================================
-- 印章形状与物理尺寸：圆形/方形 1:1，长方形按宽高
-- 尺寸由规格决定，图片只决定"长什么样"，裁剪松紧不影响盖章大小
-- =============================================================

SET NAMES utf8mb4;

ALTER TABLE doc_seal
    ADD COLUMN shape VARCHAR(16) NOT NULL DEFAULT 'CIRCLE'
        COMMENT 'CIRCLE / SQUARE / RECT' AFTER name,
    ADD COLUMN width_mm DECIMAL(5, 1) NULL COMMENT '印章宽(mm)' AFTER shape,
    ADD COLUMN height_mm DECIMAL(5, 1) NULL COMMENT '印章高(mm)：圆形/方形与宽相同' AFTER width_mm;

-- 旧数据按正方形 42mm 处理（当时是按页宽百分比算的，没有形状概念）
UPDATE doc_seal SET width_mm = 42, height_mm = 42 WHERE width_mm IS NULL;
