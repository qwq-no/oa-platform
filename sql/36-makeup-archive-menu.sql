-- =============================================================
-- 36-makeup-archive-menu.sql（B80：补卡 / 归档的界面入口）
--
-- 背景：32（补卡）与 33（归档）当初都是「不动前端」的后端批次，四个权限行按 button 建、
-- path/component 为空，所以侧栏点不出来——员工无法提交补卡、管理岗看不到归档台账。
--
-- 本迁移只做「让前端能接」的数据补齐：
--   ① 三条改成真正的页面菜单（type='menu' + path/component/icon/排序/可见）；
--   ② m-doc-p7（档案管理）保持「仅权限位」：不建页面，visible=0，
--      否则侧栏会出现一个点不开的空目录项；
--   ③ 不改任何 sys_role_menu 授权（现有矩阵已够），末尾 SELECT 打出来自证。
--
-- 注意：AuthServiceImpl.getMenus 与 Layout.vue 都会过滤 type='button'，
-- 只补 path/component 而不改 type，菜单依旧不会出现在侧栏。
--
-- 可重放：纯 UPDATE（按 id 定位），连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 补卡：员工申请 / 管理岗审批 ----------
UPDATE sys_menu
SET name       = '补卡申请',
    type       = 'menu',
    path       = '/attendance/makeup/apply',
    component  = 'attendance/MakeupApply',
    icon       = 'DocumentAdd',
    sort_order = 6,
    visible    = 1
WHERE id = 'm-att-mk1';

UPDATE sys_menu
SET name       = '补卡审批',
    type       = 'menu',
    path       = '/attendance/makeup/approval',
    component  = 'attendance/MakeupApproval',
    icon       = 'Checked',
    sort_order = 7,
    visible    = 1
WHERE id = 'm-att-mk2';

-- ---------- ② 归档：档案台账（有页面） ----------
UPDATE sys_menu
SET name       = '档案台账',
    type       = 'menu',
    path       = '/document/archive',
    component  = 'document/ArchiveLedger',
    icon       = 'Files',
    sort_order = 9,
    visible    = 1
WHERE id = 'm-doc-p8';

-- ---------- ③ 归档：档案管理（仅权限位，不建页面） ----------
-- 只收可见性；path/component/type 一律不动，避免出现点不开的菜单项。
UPDATE sys_menu
SET visible    = 0,
    sort_order = 7
WHERE id = 'm-doc-p7';

-- ---------- ④ 自证：四个菜单行 ----------
SELECT id, name, type, path, component, icon, sort_order, visible, permission
FROM sys_menu
WHERE id IN ('m-att-mk1', 'm-att-mk2', 'm-doc-p7', 'm-doc-p8')
ORDER BY FIELD(id, 'm-att-mk1', 'm-att-mk2', 'm-doc-p7', 'm-doc-p8');

-- ---------- ⑤ 自证：授权矩阵（本批未改动，只打出来核对） ----------
SELECT m.id AS menu_id, m.name, m.permission, r.code AS role_code
FROM sys_role_menu rm
         JOIN sys_menu m ON m.id = rm.menu_id
         JOIN sys_role r ON r.id = rm.role_id
WHERE m.id IN ('m-att-mk1', 'm-att-mk2', 'm-doc-p7', 'm-doc-p8')
ORDER BY m.id, r.code;
