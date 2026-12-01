-- =============================================================
-- 值框可覆盖底稿内容
--   底稿里预印的字（KGS / CBM / 单位 / 旧值）不该让识别去猜，
--   由用户自己画框，并勾上"盖住底稿"，生成时先用白底盖掉再写字。
-- =============================================================

SET NAMES utf8mb4;

ALTER TABLE doc_layout_field
    ADD COLUMN cover_bg TINYINT NOT NULL DEFAULT 0 COMMENT '1=先用白色矩形盖住底稿内容' AFTER h_pct;
