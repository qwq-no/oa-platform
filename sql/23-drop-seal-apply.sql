-- =============================================================
-- 删除用印申请/审批模块（批次 B33）
--
-- 背景：12-07 定案不做印章方案审批；用印申请（doc_seal_apply + 「发起用印」菜单）
--       无法复用到其它文档流程，整块删除，开发重心转 AI 问答。
-- 范围：只删「申请/审批」自己的表与菜单行。
--       doc_seal / doc_seal_scheme / 盖章与签名链路一律不动。
-- 注意：sql/07、sql/08 是历史迁移，不改原文；本文件是它们的反向迁移。
--
-- 可重放：DROP TABLE IF EXISTS + DELETE 按主键定位，连跑两次均 exit=0、第二次影响 0 行。
-- 顺序：先删 sys_role_menu 再删 sys_menu（外键式引用，反过来会留下孤儿关联）。
-- =============================================================

USE oa_platform;

-- 1) 申请单表（含审批状态、biz_no、申请人、审批人）
DROP TABLE IF EXISTS doc_seal_apply;

-- 2) 「发起用印」按钮权限行（sql/07-document-permission.sql:11 建的 m-doc-p2 / seal:apply）
DELETE FROM sys_role_menu WHERE menu_id = 'm-doc-p2';
DELETE FROM sys_menu WHERE id = 'm-doc-p2';
