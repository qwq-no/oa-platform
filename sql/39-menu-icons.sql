-- =============================================================
-- 39-menu-icons.sql（B92：sys_menu.icon 从 Element UI 风格迁移到 Element Plus 组件名）
--
-- 背景：12-14 用户看侧边栏，大部分菜单前面是同一个方块图标。
-- 根因（两侧都有，本批只修数据侧）：
--   ① 前端 Layout.vue 的 iconMap 是「键=组件名」的简写对象，未命中回退 Menu（方块）；
--   ② sys_menu.icon 里存的是 Element UI 时代的 el-icon-bell / el-icon-clock / …，
--      以及大量 NULL，这些值永远不可能命中 iconMap → 全部回退方块。
--   → 本迁移把 icon 改成 @element-plus/icons-vue 的组件名；
--     getIcon 的兜底与乱串容错由配套前端批次 93 做。
--
-- 只改一列：icon。不动 name / path / component / permission / sort_order / visible，
-- 不动菜单树结构，不碰 sys_role_menu。
--
-- 命名依据：22 个组件名均已用 node 核对存在于 @element-plus/icons-vue（293 个导出里全中），
--           不引图标库、不用 emoji。
--
-- 为何是 39：39 是空号（40-doc-menu-tree.sql 先落地于 B96），本文件与 40 无依赖关系，
--             纯 UPDATE 只认 id，先跑后跑都不影响结果。
--
-- 可重放：全部是固定值 UPDATE，按 id 定位，连跑两次 exit=0 且值不变。
--         不写 WHERE icon IS NULL 一把刷——那样会把 m-kb-1/m-doc-1 等已正确的组件名冲掉。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- 一级菜单（directory） ----------
UPDATE sys_menu SET icon = 'User'           WHERE id = 'm1';      -- 员工管理
UPDATE sys_menu SET icon = 'OfficeBuilding' WHERE id = 'm2';      -- 部门管理
UPDATE sys_menu SET icon = 'Clock'          WHERE id = 'm3';      -- 考勤管理
UPDATE sys_menu SET icon = 'Calendar'       WHERE id = 'm4';      -- 请假管理
UPDATE sys_menu SET icon = 'Bell'           WHERE id = 'm5';      -- 通知公告
UPDATE sys_menu SET icon = 'Key'            WHERE id = 'm6';      -- 角色管理
UPDATE sys_menu SET icon = 'DataBoard'      WHERE id = 'm7';      -- 数据看板
UPDATE sys_menu SET icon = 'Search'         WHERE id = 'm-sem-1'; -- 语义查询

-- 已是组件名、保持不动（列在这里只为说明为何不出现在上面的 UPDATE 里）：
--   m-doc-1 Document、m-doc-2 Setting、m-kb-1 ChatDotRound、m-kb-manage Collection

-- ---------- 二级菜单（menu）----------
-- 员工管理
UPDATE sys_menu SET icon = 'User'           WHERE id = 'm11';  -- 员工列表
-- 部门管理
UPDATE sys_menu SET icon = 'OfficeBuilding' WHERE id = 'm21';  -- 部门管理
-- 考勤管理：五个子项五种图标，且与 m-att-mk1/mk2 已正确的 DocumentAdd/Checked 也不同
UPDATE sys_menu SET icon = 'AlarmClock'     WHERE id = 'm31';  -- 签到打卡
UPDATE sys_menu SET icon = 'Calendar'       WHERE id = 'm32';  -- 考勤记录
UPDATE sys_menu SET icon = 'Setting'        WHERE id = 'm33';  -- 考勤设置
-- 请假管理：四个子项四种图标（原来全是 NULL）
UPDATE sys_menu SET icon = 'EditPen'        WHERE id = 'm41';  -- 请假申请
UPDATE sys_menu SET icon = 'Document'       WHERE id = 'm42';  -- 我的请假
UPDATE sys_menu SET icon = 'Stamp'          WHERE id = 'm43';  -- 请假审批
UPDATE sys_menu SET icon = 'DataLine'       WHERE id = 'm44';  -- 请假情况
-- 通知公告
UPDATE sys_menu SET icon = 'Bell'           WHERE id = 'm51';  -- 通知列表
UPDATE sys_menu SET icon = 'Promotion'      WHERE id = 'm52';  -- 发布公告
UPDATE sys_menu SET icon = 'Message'        WHERE id = 'm53';  -- 发布通知
-- 角色管理
UPDATE sys_menu SET icon = 'Key'            WHERE id = 'm61';  -- 角色管理
UPDATE sys_menu SET icon = 'Menu'           WHERE id = 'm62';  -- 菜单管理
-- 数据看板
UPDATE sys_menu SET icon = 'DataBoard'      WHERE id = 'm71';  -- 数据看板

-- 二级里已是组件名、保持不动的：
--   m-att-mk1 DocumentAdd、m-att-mk2 Checked、m-doc-p8 Files、m-doc-p9 EditPen

-- ---------- 校验：本批改完后应该 0 行 ----------
-- 口径为 type IN ('menu','directory')：button 类型是权限点、前端不渲染图标，icon 允许为 NULL。
SELECT COUNT(*) AS bad_icon_rows
FROM sys_menu
WHERE type IN ('menu', 'directory')
  AND (icon IS NULL OR icon LIKE 'el-icon-%');

-- ---------- 全量回读（一级 + 二级，按父级与排序） ----------
SELECT id, IFNULL(parent_id, '(root)') AS parent_id, name, type, icon, sort_order, visible
FROM sys_menu
WHERE type IN ('menu', 'directory')
ORDER BY sort_order, id;
