-- =============================================================
-- 绑定内容模板：一个格子写"AAA${字段}BCD"，也支持纯常量（无字段）
-- =============================================================

SET NAMES utf8mb4;

-- 内容模板：含 ${fieldKey} 占位；不含占位时整段按常量输出
ALTER TABLE doc_layout_field
    ADD COLUMN content_template VARCHAR(255) NULL COMMENT '内容模板，如 ¥${amount} 元；无占位则为常量' AFTER suffix_text;

-- 同一模板下允许出现多个常量绑定，字段键不再唯一
ALTER TABLE doc_layout_field DROP INDEX uk_doc_layout_field;

-- 常量绑定没有字段键
ALTER TABLE doc_layout_field MODIFY COLUMN field_key VARCHAR(64) NULL COMMENT '绑定字段键；为空表示常量';

-- 兼容旧数据：前缀+值+后缀 拼成内容模板
UPDATE doc_layout_field
SET content_template = CONCAT(COALESCE(prefix_text, ''), '${', field_key, '}', COALESCE(suffix_text, ''))
WHERE content_template IS NULL AND FIELD_KEY IS NOT NULL;
