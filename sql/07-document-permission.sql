-- =============================================================
-- 文档模块权限：菜单按钮项 + 角色授权
-- 权限码：document:extract / seal:apply / seal:manage / seal:use / sign:use
-- =============================================================

SET NAMES utf8mb4;

INSERT IGNORE INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, status, visible)
VALUES
    ('m-doc-p1', 'm-doc-1', '文档识别', 'button', NULL, NULL, NULL, 'document:extract', 1, 1, 1),
    ('m-doc-p2', 'm-doc-1', '发起用印', 'button', NULL, NULL, NULL, 'seal:apply',       2, 1, 1),
    ('m-doc-p3', 'm-doc-1', '印章管理', 'button', NULL, NULL, NULL, 'seal:manage',      3, 1, 1),
    ('m-doc-p4', 'm-doc-1', '直接盖章', 'button', NULL, NULL, NULL, 'seal:use',         4, 1, 1),
    ('m-doc-p5', 'm-doc-1', '数字签名', 'button', NULL, NULL, NULL, 'sign:use',         5, 1, 1);

-- 识别：所有角色
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p1-r1', 'r1', 'm-doc-p1'),
    ('rm-doc-p1-r2', 'r2', 'm-doc-p1'),
    ('rm-doc-p1-r3', 'r3', 'm-doc-p1'),
    ('rm-doc-p1-r4', 'r4', 'm-doc-p1'),
    ('rm-doc-p1-r5', 'r5', 'm-doc-p1');

-- 发起用印：所有角色（销售、业务等高频用章的岗位走申请）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p2-r1', 'r1', 'm-doc-p2'),
    ('rm-doc-p2-r2', 'r2', 'm-doc-p2'),
    ('rm-doc-p2-r3', 'r3', 'm-doc-p2'),
    ('rm-doc-p2-r4', 'r4', 'm-doc-p2'),
    ('rm-doc-p2-r5', 'r5', 'm-doc-p2');

-- 印章管理：管理员、总经理、行政(hr)
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p3-r1', 'r1', 'm-doc-p3'),
    ('rm-doc-p3-r2', 'r2', 'm-doc-p3'),
    ('rm-doc-p3-r3', 'r3', 'm-doc-p3');

-- 直接盖章：管理员、总经理、行政(hr 即印章保管人)
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p4-r1', 'r1', 'm-doc-p4'),
    ('rm-doc-p4-r2', 'r2', 'm-doc-p4'),
    ('rm-doc-p4-r3', 'r3', 'm-doc-p4');

-- 数字签名：仅管理员与总经理（证书代表单位）
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-p5-r1', 'r1', 'm-doc-p5'),
    ('rm-doc-p5-r2', 'r2', 'm-doc-p5');

-- 进入文档处理页：其余角色也需要
INSERT IGNORE INTO sys_role_menu (id, role_id, menu_id) VALUES
    ('rm-doc-r3', 'r3', 'm-doc-1'),
    ('rm-doc-r4', 'r4', 'm-doc-1'),
    ('rm-doc-r5', 'r5', 'm-doc-1');
