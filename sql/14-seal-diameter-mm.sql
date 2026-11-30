-- =============================================================
-- 印章物理尺寸：印章按 mm 计（公章 42mm、财务章 40mm…），
-- 存 mm 后按实际页面尺寸换算，A4/A3/Letter 都不会变形
-- =============================================================

SET NAMES utf8mb4;

ALTER TABLE doc_seal_pos
    ADD COLUMN diameter_mm DECIMAL(5, 1) NULL COMMENT '印章边长(mm)，为空时回退到 diameter_pct' AFTER diameter_pct;

-- 旧数据按 A4 宽 210mm 反推毫米数
UPDATE doc_seal_pos
SET diameter_mm = ROUND(diameter_pct / 100 * 210, 1)
WHERE diameter_mm IS NULL;
