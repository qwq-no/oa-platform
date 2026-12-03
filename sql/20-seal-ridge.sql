-- =============================================================
-- 骑缝章（批次 B04）
--   给方案条目加 ridge：1 = 本章跨第 page 页右缘与第 page+1 页左缘，各显示一半。
-- 可重放：列已存在则跳过，重复执行不报 Duplicate column。
-- =============================================================

SET NAMES utf8mb4;

SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_seal_scheme_item ADD COLUMN ridge TINYINT NOT NULL DEFAULT 0 COMMENT ''1=骑缝章：本章跨 page 与 page+1 的页缝，各显示一半''',
    'SELECT 1')
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'doc_seal_scheme_item'
    AND COLUMN_NAME = 'ridge');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
