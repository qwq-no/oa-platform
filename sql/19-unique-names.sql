-- =============================================================
-- 印章名与模板名唯一（批次 B01）
--
-- 可重放：重复执行不报错。索引已存在则跳过（information_schema 判断），
-- 同名记录删过则为 0 行；因此在“已应用的库”上再跑一次是安全的。
--
-- 清理依据（2026-12-03 查库实测）：
--   doc_seal 同名 'seal'      ：id 2/19/20/21/22/23，其中只有 22 被 doc_seal_scheme_item 引用
--                               → 保留 22，删 2/19/20/21/23
--   doc_seal 同名 'E2E 印章'  ：id 18/24，两张都未被引用 → 保留 18（id 较小），删 24
--   doc_template              ：无重名（id 1/2/11/12），只加唯一键
-- 保留规则：同名组里留“被方案引用”的那条；都没被引用就留 id 最小的。
-- 删除条件里带 NOT IN 二次确认，即便将来这些 id 被引用也不会误删。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- 1) 清 doc_seal 同名多余记录 ----------
-- 子查询外面再包一层派生表：MySQL 不允许在 DELETE 的子查询里直接引用目标表（1093）。
DELETE FROM doc_seal
WHERE id IN (2, 19, 20, 21, 23)
  AND id NOT IN (SELECT seal_id FROM (SELECT seal_id FROM doc_seal_scheme_item) AS ref);

DELETE FROM doc_seal
WHERE id = 24
  AND id NOT IN (SELECT seal_id FROM (SELECT seal_id FROM doc_seal_scheme_item) AS ref);

-- ---------- 2) 印章名唯一（已存在则跳过） ----------
SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_seal ADD UNIQUE KEY uk_doc_seal_name (name)',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'doc_seal' AND INDEX_NAME = 'uk_doc_seal_name');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 3) 模板名唯一（已存在则跳过） ----------
SET @ddl := (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE doc_template ADD UNIQUE KEY uk_doc_template_name (name)',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'doc_template' AND INDEX_NAME = 'uk_doc_template_name');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
