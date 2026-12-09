-- =============================================================
-- 语义层（B55：模型层第一步）—— 实体 / 关系 / 结构化规则
--
-- 口径（plans/55）：
--   ① semantic_entity   一张表或视图 = 一个可查询实体，searchable_columns 是唯一白名单；
--   ② semantic_relation 实体之间的跳转，kind = fk / join_table / recursive；
--                        sql_fragment 只允许占位符，执行器做白名单校验后替换，拼不出任意 SQL；
--   ③ semantic_rule     条件 DSL + 结论，冲突语义见 D-23（覆盖 / 取严 / 例外 / 导入期校验）；
--   ④ 种子数据不放这里，由 oa-business-service 启动时从 resources/semantic/seed.json 幂等 upsert
--      （改规则只改 json，不改代码，也不用重跑迁移）。
--
-- 与任务书的三处必要扩展（报告里逐条说明）：
--   1) semantic_relation 多两列 from_col / to_col —— 任务书占位符表里有 {from_col}/{to_col}，
--      但列定义里没有存放它们的字段，不加这两列占位符就没值可替；
--   2) 额外的 {from_pk}/{to_pk} 占位符 —— join_table 形态需要引用两端主键；
--   3) 模板字段数用视图 v_semantic_template 暴露 —— "模板 12 有几个字段"要的是 JSON 长度，
--      不是某一列的原值，视图比在代码里写函数安全。
--
-- 可重放：CREATE TABLE IF NOT EXISTS / CREATE OR REPLACE VIEW / INSERT IGNORE，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- 实体 ----------
CREATE TABLE IF NOT EXISTS semantic_entity (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    entity_key         VARCHAR(64)  NOT NULL COMMENT '实体键，如 employee',
    table_name         VARCHAR(64)  NOT NULL COMMENT '物理表或视图，如 sys_employee',
    pk_column          VARCHAR(64)  NOT NULL DEFAULT 'id' COMMENT '主键列',
    label_zh           VARCHAR(64)  NOT NULL COMMENT '中文名，如 员工',
    description        VARCHAR(500)          DEFAULT NULL COMMENT '给模型看的一句话说明',
    searchable_columns VARCHAR(512) NOT NULL COMMENT '可过滤/可返回的列，逗号分隔（白名单）',
    enabled            TINYINT      NOT NULL DEFAULT 1,
    updated_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_semantic_entity_key (entity_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='语义层：可查询实体';

-- ---------- 关系 ----------
CREATE TABLE IF NOT EXISTS semantic_relation (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    relation_key VARCHAR(64)   NOT NULL COMMENT '关系键，如 employee_in_department',
    from_entity  VARCHAR(64)   NOT NULL COMMENT '起点实体键',
    to_entity    VARCHAR(64)   NOT NULL COMMENT '终点实体键',
    kind         VARCHAR(16)   NOT NULL COMMENT 'fk / join_table / recursive',
    from_col     VARCHAR(64)            DEFAULT NULL COMMENT '起点侧连接列（fk 外键；recursive 父指针）',
    to_col       VARCHAR(64)            DEFAULT NULL COMMENT '终点侧连接列（通常是被连接表主键）',
    sql_fragment VARCHAR(1024) NOT NULL COMMENT '只允许占位符：{from_table}/{to_table}/{from_col}/{to_col}/{from_pk}/{to_pk}',
    label_zh     VARCHAR(64)   NOT NULL COMMENT '中文名，如 员工所属部门',
    description  VARCHAR(500)           DEFAULT NULL,
    enabled      TINYINT       NOT NULL DEFAULT 1,
    updated_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_semantic_relation_key (relation_key),
    CONSTRAINT ck_semantic_relation_kind CHECK (kind IN ('fk', 'join_table', 'recursive'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='语义层：实体关系';

-- ---------- 规则 ----------
CREATE TABLE IF NOT EXISTS semantic_rule (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    rule_key       VARCHAR(64)  NOT NULL COMMENT '规则键',
    when_json      JSON         NOT NULL COMMENT '条件 DSL：all/any + {field,op,value}',
    then_json      JSON         NOT NULL COMMENT '结论：{require:[...], conclusion, reason}',
    scope          VARCHAR(32)  NOT NULL DEFAULT 'policy' COMMENT 'system=系统硬约束 / policy=公司制度',
    label_zh       VARCHAR(64)  NOT NULL COMMENT '规则中文名',
    source         VARCHAR(200)          DEFAULT NULL COMMENT '依据，如《请假与休假管理办法》§3.2',
    kind           VARCHAR(16)  NOT NULL DEFAULT 'requirement' COMMENT 'requirement / exception / constraint',
    priority       INT          NOT NULL DEFAULT 100 COMMENT '越大越优先（同类叠加取更严时用）',
    effective_from DATE                  DEFAULT NULL COMMENT '生效起（含），空 = 一直有效',
    effective_to   DATE                  DEFAULT NULL COMMENT '生效止（含），空 = 长期有效',
    supersedes     JSON                  DEFAULT NULL COMMENT '显式覆盖的 rule_key 列表',
    enabled        TINYINT      NOT NULL DEFAULT 1,
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_semantic_rule_key (rule_key),
    CONSTRAINT ck_semantic_rule_kind CHECK (kind IN ('requirement', 'exception', 'constraint'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='语义层：结构化规则';

-- ---------- 模板视图：对外暴露 JSON 长度，避免在代码里为一条规则写函数 ----------
CREATE OR REPLACE VIEW v_semantic_template AS
SELECT t.id,
       t.code,
       t.name,
       t.doc_type,
       t.status,
       COALESCE(JSON_LENGTH(t.field_map), 0) AS field_count
FROM doc_template t;

-- ---------- 权限：semantic:read（仅管理员） ----------
-- 父菜单 visible=0：本批只有只读接口，没有前端入口；但权限行必须 status=1 才会被登录时收集。
INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-sem-1', NULL, '语义查询', 'menu', NULL, NULL, NULL, NULL, 60, 1, 0);

INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-sem-p1', 'm-sem-1', '语义只读查询', 'button', NULL, NULL, NULL, 'semantic:read', 1, 1, 1);

INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-sem-p1-r1', 'r1', 'm-sem-p1');
