-- =============================================================
-- 骑缝方向（批次 B12）
--   给方案条目加 ridge_side：NONE = 普通章 / RIGHT = page 右缘 + page+1 左缘 /
--   LEFT = page 左缘 + page-1 右缘。
-- 可重放：列已存在则跳过，重复执行不报 Duplicate column。
-- ridge 列保留（双写兼容），等确认无人用再删。
-- =============================================================

SET NAMES utf8mb4;

SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_seal_scheme_item ADD COLUMN ridge_side VARCHAR(8) NOT NULL DEFAULT ''NONE'' COMMENT ''NONE=普通章 / RIGHT=page 右缘+page+1 左缘 / LEFT=page 左缘+page-1 右缘''',
    'SELECT 1')
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'doc_seal_scheme_item'
    AND COLUMN_NAME = 'ridge_side');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 存量回填：旧 ridge=1 的语义固定是"第 page 页右缘 + 第 page+1 页左缘"
UPDATE doc_seal_scheme_item
   SET ridge_side = 'RIGHT'
 WHERE ridge = 1
   AND ridge_side <> 'RIGHT';
