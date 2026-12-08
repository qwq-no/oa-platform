-- =============================================================
-- 知识库向量列 —— 批次 B49（ONNX embedding + 混合召回）
--
-- 为什么加在 kb_chunk 而不是新表：一条块 = 一个检索单元 = 一个向量，1:1 关系；
-- 另建 kb_chunk_vector 表只是多一次 join，还会出现"块删了向量还在"的孤儿行。
--
-- 四列口径（plans/40 第四章 + D-19：本地 ONNX、不引向量库）：
--   embedding     float32 小端数组（512×4 = 2048 字节）。选 blob 不选 JSON：
--                 固定长度、不用解析字符串、Python 侧 np.frombuffer 直接对账。
--   embed_model   bge-small-zh-v1.5
--   embed_dim     512（冗余存一份，将来换维度时能立刻发现脏数据）
--   embed_version v1（换模型/换池化方式就换版本；检索只认同版本，老向量自动失效）
--
-- 幂等：MySQL 8 的 ADD COLUMN 不支持 IF NOT EXISTS，所以逐列查 information_schema
-- 再决定执行哪条 DDL（与 24/25 的"连跑两次 exit=0"口径一致）。
-- =============================================================

USE oa_platform;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_chunk ADD COLUMN embedding LONGBLOB NULL COMMENT ''向量：float32 小端，512 维''',
    'SELECT ''embedding 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embedding');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_chunk ADD COLUMN embed_model VARCHAR(64) NULL COMMENT ''bge-small-zh-v1.5''',
    'SELECT ''embed_model 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embed_model');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_chunk ADD COLUMN embed_dim INT NULL COMMENT ''512''',
    'SELECT ''embed_dim 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embed_dim');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE kb_chunk ADD COLUMN embed_version VARCHAR(16) NULL COMMENT ''v1：换模型/池化就换版本''',
    'SELECT ''embed_version 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embed_version');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
