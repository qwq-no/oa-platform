-- =============================================================
-- 知识库（RAG 前半段：语料 + 切分块）—— 批次 B47
--
-- 口径（plans/40 第四章，D-19 解禁本地向量但仍不引向量库）：
--   ① kb_doc   一篇语料；doc_key = 相对 data/kb 的路径去掉 .md（如 制度/差旅费管理办法），
--              重导入按 doc_key 幂等，所以它是唯一键。
--   ② kb_chunk 检索单元；id 就是答案里的引用编号，seq 是篇内顺序。
--              本批不建 embedding / embed_model / bm25_terms 列（49 再加迁移 25），
--              避免空列长期存在；BM25 倒排只活在进程内存里，重启从 kb_chunk 全量重建。
--   ③ kb_ask_log 不建（48 随问答日志一起建）。
--
-- 可重放：全部 CREATE TABLE IF NOT EXISTS + INSERT IGNORE，连跑两次 exit=0。
--
-- 命名说明：任务书写 create_time/update_time，但本库既有 24 张表（含 doc_*）统一用
-- created_at/updated_at，为免同一库里两套时间列命名，这里沿用 created_at/updated_at。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- 语料 ----------
CREATE TABLE IF NOT EXISTS kb_doc (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    doc_key        VARCHAR(64)  NOT NULL COMMENT '稳定键：相对 data/kb 的路径去掉 .md',
    title          VARCHAR(200) NOT NULL COMMENT '标题（front-matter title，缺省取首个 H1）',
    category       VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '类别：制度 / 系统说明',
    dept_scope     VARCHAR(128)          DEFAULT NULL COMMENT '可见部门范围，空 = 全员',
    role_scope     VARCHAR(128)          DEFAULT NULL COMMENT '可见角色范围，空 = 全员',
    effective_date DATE                  DEFAULT NULL COMMENT '生效日期（front-matter）',
    version        VARCHAR(32)  NOT NULL DEFAULT 'v1' COMMENT '版本（front-matter）',
    chunk_count    INT          NOT NULL DEFAULT 0 COMMENT '导入后回填的切分块数',
    deleted        TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kb_doc_key (doc_key),
    KEY idx_kb_doc_category (category)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库语料';

-- ---------- 切分块（检索单元） ----------
-- 不建 (doc_id, seq) 唯一键：重导入是先软删旧块再插新块，软删行仍占着 seq，唯一键会撞。
CREATE TABLE IF NOT EXISTS kb_chunk (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键，兼引用编号',
    doc_id       BIGINT       NOT NULL COMMENT 'kb_doc.id',
    seq          INT          NOT NULL COMMENT '篇内顺序，从 1 开始',
    heading_path VARCHAR(255) NOT NULL DEFAULT '' COMMENT '章节路径，如 差旅费管理办法 §3 住宿标准',
    content      TEXT         NOT NULL COMMENT '原文（送进 prompt 的就是它）',
    content_len  INT          NOT NULL DEFAULT 0 COMMENT '字数（去空白后的长度）',
    deleted      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_kb_chunk_doc (doc_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库切分块';

-- ---------- 权限：kb:ask（检索）/ kb:manage（导入，仅管理员） ----------
-- 父菜单 visible=0：本批不做前端入口（51 再做），但权限行必须 status=1 —— 登录时
-- AuthServiceImpl 只收集 status=1 的菜单权限，visible=0 只影响 /menus 返回。
INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-kb-1', NULL, '知识库问答', 'menu', '/kb', NULL, 'ChatDotRound', NULL, 55, 1, 0);

INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES
    ('m-kb-p1', 'm-kb-1', '知识库检索', 'button', NULL, NULL, NULL, 'kb:ask',    1, 1, 1),
    ('m-kb-p2', 'm-kb-1', '知识库导入', 'button', NULL, NULL, NULL, 'kb:manage', 2, 1, 1);

-- kb:ask：所有角色（问答入口对全员开放）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-kb-p1-r1', 'r1', 'm-kb-p1'),
    ('rm-kb-p1-r2', 'r2', 'm-kb-p1'),
    ('rm-kb-p1-r3', 'r3', 'm-kb-p1'),
    ('rm-kb-p1-r4', 'r4', 'm-kb-p1'),
    ('rm-kb-p1-r5', 'r5', 'm-kb-p1');

-- kb:manage：仅管理员（单人系统，语料导入是运维动作）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-kb-p2-r1', 'r1', 'm-kb-p2');
