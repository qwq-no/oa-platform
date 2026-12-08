-- =============================================================
-- 知识库问答日志 —— 批次 B48
--
-- 一条记录 = 一次 /kb/ask（含拒答与降级）。用途三件：
--   ① 成本核算：prompt/completion/reasoning token 与 elapsed_ms；
--   ② 错误复盘：candidates 里每个块是否被判定保留（kept）、理由；
--   ③ 引用可追溯：used_chunk_ids 是实际送进生成的材料，citations 是校验后的引用。
--
-- 与 24 的口径一致：语料/块用 created_at，本表也用 created_at（任务书写 create_time，
-- 但同库既有 25 张表统一 created_at，B47 已按此验收）。
--
-- 另一处与任务书不同：user_id / dept_id 用 VARCHAR(36) 而不是 BIGINT ——
-- 本库 sys_user.id 与 sys_dept.id 都是 VARCHAR(36)（见 01-init.sql），
-- 写 BIGINT 会因为 'u1' 这类 id 直接插入失败，日志表就白建了。

--
-- rewritten_queries 本批恒为 NULL：查询改写是二期，列先占位（可空，不写默认值）。
--
-- 可重放：CREATE TABLE IF NOT EXISTS，连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS kb_ask_log (
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id           VARCHAR(36)           DEFAULT NULL COMMENT '提问人 sys_user.id',
    dept_id           VARCHAR(36)           DEFAULT NULL COMMENT '部门（本批 UserContext 无部门，留空）',
    question          TEXT         NOT NULL COMMENT '原问题',
    rewritten_queries JSON                  DEFAULT NULL COMMENT '改写后的查询，本批恒 NULL（二期）',
    candidates        JSON                  DEFAULT NULL COMMENT '[{chunkId,bm25Score,rank,kept,reason}]',
    used_chunk_ids    VARCHAR(512)          DEFAULT NULL COMMENT '实际送进生成的块 id，逗号分隔',
    answer            MEDIUMTEXT            DEFAULT NULL COMMENT '答案正文（拒答时为空）',
    citations         VARCHAR(512)          DEFAULT NULL COMMENT '引用校验后的块 id，逗号分隔',
    refused           TINYINT      NOT NULL DEFAULT 0 COMMENT '是否拒答',
    refuse_reason     VARCHAR(64)           DEFAULT NULL COMMENT 'NO_MATERIAL/ALL_INVALID_CITATION/MODEL_REFUSED/DEGRADED',
    prompt_tokens     INT          NOT NULL DEFAULT 0 COMMENT '成本核算',
    completion_tokens INT          NOT NULL DEFAULT 0,
    reasoning_tokens  INT          NOT NULL DEFAULT 0,
    elapsed_ms        INT          NOT NULL DEFAULT 0 COMMENT '端到端耗时',
    stage_ms          JSON                  DEFAULT NULL COMMENT '{"retrieve":12,"judge":830,"generate":5210,"verify":1}',
    degraded          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否走了降级链',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_kb_ask_user_time (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库问答日志';
