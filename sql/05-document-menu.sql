-- =============================================================
-- 文档模块：菜单与权限（M2 前端入口）
-- 挂在一级菜单下，管理员与总经理可见
-- =============================================================

SET NAMES utf8mb4;

INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-doc-1', NULL, '文档处理', 'menu', '/document/workbench', 'document/DocumentWorkbench',
        'Document', 'document:use', 45, 1, 1);

INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id)
VALUES ('rm-doc-admin', 'r1', 'm-doc-1'),
       ('rm-doc-gm', 'r2', 'm-doc-1');
