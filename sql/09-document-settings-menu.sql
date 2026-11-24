-- 文档设置（模板与印章管理）
SET NAMES utf8mb4;

INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES ('m-doc-2', NULL, '文档设置', 'menu', '/document/settings', 'document/DocumentSettings',
        'Setting', 'seal:manage', 46, 1, 1);

INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc2-r1', 'r1', 'm-doc-2'),
    ('rm-doc2-r2', 'r2', 'm-doc-2'),
    ('rm-doc2-r3', 'r3', 'm-doc-2');
