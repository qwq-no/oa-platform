-- =============================================================
-- 段落锚点（TEXT 绑定）：替换正文段落里的一段字符，不依赖占位符
-- 例：模板里写 "委托编号："，锚点记为 段落12 字符5 长度0，生成时把值写在冒号后面
-- =============================================================

SET NAMES utf8mb4;

-- 段落内字符区间；CELL/BOX 绑定这两列为 NULL
ALTER TABLE doc_layout_field
    ADD COLUMN char_start INT NULL COMMENT 'TEXT：段落内字符起点（相对段落纯文本）' AFTER c,
    ADD COLUMN char_len INT NULL COMMENT 'TEXT：段落内占位长度，0 表示插在起点处' AFTER char_start;

-- 段落锚点的唯一性靠"段落 + 起点"：同一处只保留一条
-- （char_start 可为 NULL，MySQL 唯一索引允许多个 NULL，不影响 CELL/BOX 行）
ALTER TABLE doc_layout_field
    ADD UNIQUE KEY uk_doc_layout_text (template_id, r, char_start);

-- 旧数据：CELL/BOX 行的新列留空即可，无需回填
