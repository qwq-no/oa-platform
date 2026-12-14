-- =============================================================
-- 38-kb-manage-menu.sql（B88：知识库管理入口）
--
-- 背景：B50 给 `/kb/ask` 补的是**前端本地菜单**（stores/user.js 的 LOCAL_MENUS），
-- 因为它只是权限位、库里没有可见页面行。本批要的是「真正的后台页面」，
-- 所以补一条 sys_menu，并把 component 指到新页 kb/KbManage（页面由 B89 提供）。
--
-- parent_id 的取法（plan 88 §四）：取现有知识库父菜单 m-kb-1 的 parent_id，
-- 不硬编。m-kb-1 是 visible=0 的隐藏父菜单（24-kb.sql 建的），它的 parent_id 现为 NULL，
-- 因此 m-kb-manage 与它同级（顶层）——这正是想要的结果：
--   AuthServiceImpl.getMenus 先按 `type != 'button' AND visible = 1` 过滤，
--   再从顶层 buildMenuTree；m-kb-1 自己 visible=0 进不了树，
--   若把 m-kb-manage 挂在它下面，子行也永远拼不进树，侧栏不会出现。
-- 这里用 INSERT ... SELECT 现取现用，m-kb-1 的层级以后变了也会跟着走。
--
-- 可重放：INSERT IGNORE（主键去重）+ 按 id 的 UPDATE（修正字段），
--         连跑两次 exit=0，sys_menu / sys_role_menu 行数不变。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 菜单行：知识库管理（parent 取 m-kb-1 的 parent_id） ----------
INSERT IGNORE INTO sys_menu
    (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
SELECT 'm-kb-manage', p.parent_id, '知识库管理', 'menu', '/kb/manage', 'kb/KbManage', 'Collection',
       'kb:manage', 56, 1, 1
FROM (SELECT (SELECT parent_id FROM sys_menu WHERE id = 'm-kb-1' LIMIT 1) AS parent_id) p;

-- 已存在时把字段拉回本批口径（防有人手改过 path/component 导致页面点不开）；
-- parent_id 不动，保持上面那条 INSERT 的取值结果。
UPDATE sys_menu
SET name       = '知识库管理',
    type       = 'menu',
    path       = '/kb/manage',
    component  = 'kb/KbManage',
    icon       = 'Collection',
    permission = 'kb:manage',
    sort_order = 56,
    status     = 1,
    visible    = 1
WHERE id = 'm-kb-manage';

-- ---------- ② 授权：仅管理员（r1），与 kb:manage 的既有口径一致 ----------
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id)
VALUES ('rm-kb-manage-r1', 'r1', 'm-kb-manage');

-- ---------- ③ 自证：菜单行 ----------
SELECT id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible
FROM sys_menu
WHERE id = 'm-kb-manage';

-- ---------- ④ 自证：授权矩阵（本批只应有 r1 一行） ----------
SELECT m.id AS menu_id, r.code AS role_code, r.name AS role_name
FROM sys_role_menu rm
         JOIN sys_menu m ON m.id = rm.menu_id
         JOIN sys_role r ON r.id = rm.role_id
WHERE m.id = 'm-kb-manage'
ORDER BY r.code;
