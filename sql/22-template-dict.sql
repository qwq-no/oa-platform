-- =============================================================
-- 字典改为「一个模板一个字典」（批次 B25）
--
-- 口径：别名有语境，同一个词在不同文件里近义词不同，所以字典属于模板，
--       不再是"按 doc_type 全局一套"。
-- 做法：单表 + template_id（NULL = 种子，供新建模板复制）。
--       旧行不删，降级为种子；每个模板复制一份自己的。
--
-- 可重放：
--   ① 列已存在则跳过（information_schema.COLUMNS）；
--   ② 旧唯一键不存在则跳过（information_schema.STATISTICS）；
--   ③ 回填按 (template_id, field_key) NOT EXISTS 去重，重复执行插 0 行；
--   ④ 新唯一键已存在则跳过。
--
-- 顺序说明：必须先删旧唯一键 uk_doc_field_dict (doc_type, field_key) 再回填——
-- 同一 doc_type 的种子要复制给多个模板，(doc_type, field_key) 必然重复，旧键拦着插不进去
-- （2026-12-04 实测：ERROR 1062 Duplicate entry 'CONTRACT-contractNo'）。
--
-- 注意：表名是 doc_field_dict（任务书里写的 bl_field_dict 是旧称，库里不存在）。
-- 新唯一键 (template_id, field_key)：NULL 不参与唯一性，正好放"种子"（每个 doc_type 一套，
-- 不同 doc_type 的同名字段因此可以共存）。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 加 template_id ----------
SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_field_dict ADD COLUMN template_id BIGINT NULL COMMENT ''所属模板；NULL=种子（供新建模板复制）'' AFTER id',
    'SELECT 1')
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'doc_field_dict'
    AND COLUMN_NAME = 'template_id');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- ② 删旧唯一键 (doc_type, field_key) ----------
SET @ddl := (SELECT IF(COUNT(*) > 0,
    'ALTER TABLE doc_field_dict DROP INDEX uk_doc_field_dict',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'doc_field_dict'
    AND INDEX_NAME = 'uk_doc_field_dict');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- ③ 回填：种子行复制给同 doc_type 的每个模板 ----------
-- 只复制 template_id IS NULL 的种子；已有 (template_id, field_key) 的不再插，保证可重放。
INSERT INTO doc_field_dict
    (template_id, doc_type, field_key, label, synonyms, value_type,
     format_rule, sample, required, sort_no, created_at)
SELECT t.id, d.doc_type, d.field_key, d.label, d.synonyms, d.value_type,
       d.format_rule, d.sample, d.required, d.sort_no, NOW()
  FROM doc_field_dict d
  JOIN doc_template t ON t.doc_type = d.doc_type
 WHERE d.template_id IS NULL
   AND NOT EXISTS (
       SELECT 1
         FROM (SELECT template_id, field_key FROM doc_field_dict WHERE template_id IS NOT NULL) x
        WHERE x.template_id = t.id
          AND x.field_key = d.field_key);

-- ---------- ④ 加新唯一键 (template_id, field_key) ----------
SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_field_dict ADD UNIQUE KEY uk_doc_dict_template_key (template_id, field_key)',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'doc_field_dict'
    AND INDEX_NAME = 'uk_doc_dict_template_key');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
