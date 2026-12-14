-- =============================================================
-- 40-doc-menu-tree.sql（B96：文档处理 → 真正的可展开分组）
--
-- 背景：用户点侧栏「文档处理」只看到「档案台账」，上传/识别入口（文档工作台）不见了。
-- 查库得根因：
--   m-doc-1 文档处理  type=menu  path=/document/workbench  component=document/DocumentWorkbench
--   同时又挂着子菜单 m-doc-p8 档案台账
-- 前端 Layout.vue 的规则是「有子项就当分组渲染」（v-if="item.children.length > 0"），
-- 于是父级自身 component 永远不渲染 → 工作台被吞掉。这是菜单数据形态不对，不是前端 bug。
--
-- 本迁移只动菜单数据：
--   ① m-doc-1 由「带页面的 menu」改成真正的目录（type=directory、path=/document、component=NULL）；
--   ② 新增子菜单 m-doc-p9 文档工作台，承接原来被吞掉的 path/component/icon/权限，
--      所以工作台 URL 仍是 /document/workbench，前端 componentMap 早已登记（stores/user.js:32）；
--   ③ 档案台账 m-doc-p8 排到子菜单第 2 位（sort_order=2）；
--   ④ 一级菜单重排（12-14 用户定）：可展开的 directory 在前（1–8），单页能跳转的在后（91–94）；
--   ⑤ 补 sys_role_menu：**按 m-doc-1 现有绑定关系**给 m-doc-p9 补一条
--      （不写死角色，INSERT ... SELECT 现取现用）。
--
-- 为何按 m-doc-1 而不是按 m-doc-p8 取角色：
--   改造前「文档处理」这个 menu 就是工作台入口，r1–r5 五个角色都能点进去；
--   若按 m-doc-p8（档案台账：r1/r2/r4）取，r3/r5 会只剩一个 children 为空的目录项，
--   Layout.vue 会把它渲染成可点但无处可去的 el-menu-item（path=/document 无路由）——
--   等于把工作台入口从 r3/r5 手上收走。按 m-doc-1 取才能保证「能看到工作台的人不变」。
--
-- 可重放：UPDATE 按 id 幂等 + INSERT IGNORE（sys_role_menu 有 uk_role_menu 唯一键），
--         连跑两次 exit=0，菜单恒 13 行、p9 恒 1 行。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 文档处理：menu → directory（自身不再是页面） ----------
-- path 收成目录前缀，避免与子项 /document/workbench 撞车；component 必须清空，
-- 否则该行会被 buildRoutesFromMenus 当成页面（type=directory 时本就不建路由，双保险）。
UPDATE sys_menu
SET type      = 'directory',
    path      = '/document',
    component = NULL
WHERE id = 'm-doc-1';

-- ---------- ② 新增子菜单：文档工作台 ----------
INSERT IGNORE INTO sys_menu
    (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-doc-p9', 'm-doc-1', '文档工作台', 'menu', '/document/workbench',
        'document/DocumentWorkbench', 'EditPen', 'document:use', 1, 1, 1);

-- ---------- ③ 档案台账排到工作台之后 ----------
UPDATE sys_menu SET sort_order = 2 WHERE id = 'm-doc-p8';

-- ---------- ④ 一级菜单重排 ----------
-- directory 在前：通知公告 → 考勤管理 → 请假管理 → 文档处理 → 员工管理 → 部门管理 → 角色管理 → 数据看板
-- 单页在后：91–94（visible 一律不动，m-kb-1 / m-sem-1 仍是 0）
UPDATE sys_menu
SET sort_order = CASE id
    WHEN 'm5'         THEN 1
    WHEN 'm3'         THEN 2
    WHEN 'm4'         THEN 3
    WHEN 'm-doc-1'    THEN 4
    WHEN 'm1'         THEN 5
    WHEN 'm2'         THEN 6
    WHEN 'm6'         THEN 7
    WHEN 'm7'         THEN 8
    WHEN 'm-doc-2'    THEN 91
    WHEN 'm-kb-1'     THEN 92
    WHEN 'm-kb-manage' THEN 93
    WHEN 'm-sem-1'    THEN 94
END
WHERE id IN ('m5', 'm3', 'm4', 'm-doc-1', 'm1', 'm2', 'm6', 'm7',
             'm-doc-2', 'm-kb-1', 'm-kb-manage', 'm-sem-1');

-- ---------- ⑤ 授权：给已绑定「文档处理」的角色补「文档工作台」 ----------
-- id 用 rm-doc-p9-<role_id>，配合 uk_role_menu (role_id, menu_id) 保证重放不增行。
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id)
SELECT CONCAT('rm-doc-p9-', rm.role_id), rm.role_id, 'm-doc-p9'
FROM sys_role_menu rm
WHERE rm.menu_id = 'm-doc-1';

-- ---------- ⑥ 自证：文档菜单树 ----------
SELECT id, parent_id, name, type, path, component, icon, permission, sort_order, visible
FROM sys_menu
WHERE id IN ('m-doc-1', 'm-doc-p8', 'm-doc-p9', 'm-doc-2')
ORDER BY FIELD(id, 'm-doc-1', 'm-doc-p9', 'm-doc-p8', 'm-doc-2');

-- ---------- ⑦ 自证：一级菜单顺序（应 1–8 为 directory、91–94 为单页） ----------
SELECT sort_order, id, name, type, visible
FROM sys_menu
WHERE IFNULL(parent_id, '') = ''
ORDER BY sort_order, id;

-- ---------- ⑧ 自证：工作台授权矩阵（应与 m-doc-1 完全一致） ----------
SELECT m.id AS menu_id, m.name, r.code AS role_code
FROM sys_role_menu rm
         JOIN sys_menu m ON m.id = rm.menu_id
         JOIN sys_role r ON r.id = rm.role_id
WHERE m.id IN ('m-doc-1', 'm-doc-p9')
ORDER BY m.id, r.code;
