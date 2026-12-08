-- =============================================================
-- 多轮上下文（批次 B52，D-22）
--
-- 服务端不存会话：历史与摘要由前端持有、每轮回传，可重放、无过期、无隐私留存。
-- 本文件只给 25 号的 kb_ask_log 补三列，用于事后回答三个问题：
--   ① 这一轮到底拿什么去检索的？（rewritten_question）
--   ② 多轮是不是真的在用？（used_rounds）
--   ③ 摘要有没有生效？（summary_used）
--
-- 值与口径：
--   rewritten_question  改写后的独立问题（varchar 255，超过 80 字由 business 硬截）
--                       单轮请求或改写失败 → NULL（不是空串：空串和"没改写"在 SQL 里要能区分）
--   used_rounds         本次带入的历史轮数，0 = 单轮
--   summary_used        1 = 本轮用到了摘要（前端回传或服务端兜底压缩）
--
-- 25 号里 B48 留下的 rewritten_queries（JSON 占位）本批仍然不用：
-- 它会变成"两个列记同一件事"，建议下一批连同注释一起删掉（本批不动，避免和 25 的
-- CREATE TABLE 表述打架）。
--
-- 幂等：同样用 information_schema 判存在再 ALTER，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_ask_log ADD COLUMN rewritten_question VARCHAR(255) DEFAULT NULL COMMENT ''B52 改写后的独立问题（单轮/失败为 NULL）'' AFTER rewritten_queries',
    'SELECT ''rewritten_question 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_ask_log' AND COLUMN_NAME = 'rewritten_question');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_ask_log ADD COLUMN used_rounds INT NOT NULL DEFAULT 0 COMMENT ''B52 本次带入的历史轮数（0=单轮）'' AFTER rewritten_question',
    'SELECT ''used_rounds 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_ask_log' AND COLUMN_NAME = 'used_rounds');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_ask_log ADD COLUMN summary_used TINYINT NOT NULL DEFAULT 0 COMMENT ''B52 是否用到摘要'' AFTER used_rounds',
    'SELECT ''summary_used 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_ask_log' AND COLUMN_NAME = 'summary_used');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
