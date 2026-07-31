-- ============================================
-- OA 办公系统 — 预置数据
-- 5 角色 + 菜单 + 考勤时段 + 17 部门 + 29 员工 + 汇报关系
-- 在 01-init.sql 之后执行
-- ============================================

SET NAMES utf8mb4;

USE oa_platform;

-- 清理旧数据（可重复执行）
DELETE FROM employee_report_relation;
DELETE FROM sys_user_role;
DELETE FROM sys_role_menu;
DELETE FROM sys_employee;
DELETE FROM sys_department;
DELETE FROM sys_user;
DELETE FROM attendance_time_config;
DELETE FROM sys_menu;
DELETE FROM sys_role;

-- ============================================
-- 一、预置角色
-- ============================================
INSERT INTO sys_role (id, code, name, description, scope) VALUES
('r1', 'admin',            '超级管理员', '全部权限，系统运维',          3),
('r2', 'general_manager',  '总经理',     '全部权限，公司最高决策者',    3),
('r3', 'hr',               '人事专员',   '跨部门，管员工/考勤/通知',    3),
('r4', 'manager',          '部门主管',   '管辖本部门及子部门',          2),
('r5', 'employee',         '普通员工',   '仅个人数据',                  1);

-- ============================================
-- 二、预置菜单
--    排序: 通知公告(1) → 考勤管理(2) → 请假管理(3) → 员工管理(4) → 部门管理(5) → 角色管理(6) → 数据看板(7)
-- ============================================

-- 顶层目录
INSERT INTO sys_menu (id, parent_id, name, type, path, icon, permission, sort_order) VALUES
('m5',  NULL, '通知公告',  'directory', '/notification','el-icon-bell',          NULL, 1),
('m3',  NULL, '考勤管理',  'directory', '/attendance',  'el-icon-clock',         NULL, 2),
('m4',  NULL, '请假管理',  'directory', '/leave',       'el-icon-document',      NULL, 3),
('m1',  NULL, '员工管理',  'directory', '/employee',    'el-icon-user',          NULL, 4),
('m2',  NULL, '部门管理',  'directory', '/department',  'el-icon-office',        NULL, 5),
('m6',  NULL, '角色管理',  'directory', '/system',      'el-icon-setting',       NULL, 6),
('m7',  NULL, '数据看板',  'directory', '/dashboard',   'el-icon-data-analysis', NULL, 7);

-- 二级菜单项
INSERT INTO sys_menu (id, parent_id, name, type, path, component, icon, permission, sort_order, visible) VALUES
-- 员工管理
('m11', 'm1', '员工列表', 'menu', '/employee/list',      'employee/EmployeeList',   NULL, 'employee:list',    1, 1),
-- 部门管理
('m21', 'm2', '部门管理', 'menu', '/department/tree',    'department/DepartmentTree',NULL, 'department:list',   1, 1),
-- 考勤管理
('m31', 'm3', '签到打卡', 'menu', '/attendance/checkin', 'attendance/CheckIn',      NULL, 'attendance:checkin',1, 1),
('m32', 'm3', '考勤记录', 'menu', '/attendance/records', 'attendance/AttendanceRecords',NULL,'attendance:list',  2, 1),
('m33', 'm3', '考勤设置', 'menu', '/attendance/settings','attendance/AttendanceSettings',NULL,'attendance:config',3, 1),
-- 请假管理
('m41', 'm4', '请假申请', 'menu', '/leave/apply',        'leave/LeaveApply',        NULL, 'leave:apply',       1, 1),
('m42', 'm4', '我的请假', 'menu', '/leave/my',           'leave/MyLeaves',          NULL, 'leave:list',        2, 1),
('m43', 'm4', '请假审批', 'menu', '/leave/approval',     'leave/LeaveApproval',     NULL, 'leave:approve',     3, 1),
('m44', 'm4', '请假情况', 'menu', '/leave/status',       'leave/LeaveStatus',       NULL, 'leave:status',      4, 1),
-- 通知公告
('m51', 'm5', '通知列表', 'menu', '/notification/list',          'notification/NotificationList',  NULL, 'notification:list',    1, 1),
('m52', 'm5', '发布公告', 'menu', '/notification/announcement-publish','notification/AnnouncementPublish',NULL,'notification:publish',2, 1),
('m53', 'm5', '发布通知', 'menu', '/notification/notice-publish','notification/NoticePublish',NULL,'notification:publish',3, 1),
-- 角色管理
('m61', 'm6', '角色管理', 'menu', '/system/role',        'system/RoleList',         NULL, 'role:list',         1, 1),
('m62', 'm6', '菜单管理', 'menu', '/system/menu',        'system/MenuList',         NULL, 'menu:list',         2, 0),
-- 数据看板
('m71', 'm7', '数据看板', 'menu', '/dashboard',          'dashboard/Dashboard',     NULL, 'dashboard:view',    1, 1);

-- ============================================
-- 三、考勤时间段预置
-- ============================================
INSERT INTO attendance_time_config (id, label, type, start_time, end_time, sort_order) VALUES
('tc1', '上午签到', 'check_in',  '07:00', '09:30', 1),
('tc2', '下午签退', 'check_out', '17:00', '20:00', 2);

-- ============================================
-- 四、角色-菜单关联
-- ============================================

-- admin (r1): 全部菜单
INSERT INTO sys_role_menu (id, role_id, menu_id) VALUES
(UUID(), 'r1', 'm1'),  (UUID(), 'r1', 'm11'),
(UUID(), 'r1', 'm2'),  (UUID(), 'r1', 'm21'),
(UUID(), 'r1', 'm3'),  (UUID(), 'r1', 'm31'), (UUID(), 'r1', 'm32'), (UUID(), 'r1', 'm33'),
(UUID(), 'r1', 'm4'),  (UUID(), 'r1', 'm41'), (UUID(), 'r1', 'm42'), (UUID(), 'r1', 'm43'), (UUID(), 'r1', 'm44'),
(UUID(), 'r1', 'm5'),  (UUID(), 'r1', 'm51'), (UUID(), 'r1', 'm52'), (UUID(), 'r1', 'm53'),
(UUID(), 'r1', 'm6'),  (UUID(), 'r1', 'm61'), (UUID(), 'r1', 'm62'),
(UUID(), 'r1', 'm7'),  (UUID(), 'r1', 'm71');

-- general_manager (r2): 全部菜单，同 admin
INSERT INTO sys_role_menu (id, role_id, menu_id) VALUES
(UUID(), 'r2', 'm1'),  (UUID(), 'r2', 'm11'),
(UUID(), 'r2', 'm2'),  (UUID(), 'r2', 'm21'),
(UUID(), 'r2', 'm3'),  (UUID(), 'r2', 'm31'), (UUID(), 'r2', 'm32'), (UUID(), 'r2', 'm33'),
(UUID(), 'r2', 'm4'),  (UUID(), 'r2', 'm41'), (UUID(), 'r2', 'm42'), (UUID(), 'r2', 'm43'), (UUID(), 'r2', 'm44'),
(UUID(), 'r2', 'm5'),  (UUID(), 'r2', 'm51'), (UUID(), 'r2', 'm52'), (UUID(), 'r2', 'm53'),
(UUID(), 'r2', 'm6'),  (UUID(), 'r2', 'm61'), (UUID(), 'r2', 'm62'),
(UUID(), 'r2', 'm7'),  (UUID(), 'r2', 'm71');

-- hr (r3): 员工+部门+考勤全量+请假(申请+我的+情况)+通知全量+看板（无角色管理）
INSERT INTO sys_role_menu (id, role_id, menu_id) VALUES
(UUID(), 'r3', 'm1'),  (UUID(), 'r3', 'm11'),
(UUID(), 'r3', 'm2'),  (UUID(), 'r3', 'm21'),
(UUID(), 'r3', 'm3'),  (UUID(), 'r3', 'm31'), (UUID(), 'r3', 'm32'), (UUID(), 'r3', 'm33'),
(UUID(), 'r3', 'm4'),  (UUID(), 'r3', 'm41'), (UUID(), 'r3', 'm42'), (UUID(), 'r3', 'm44'),
(UUID(), 'r3', 'm5'),  (UUID(), 'r3', 'm51'), (UUID(), 'r3', 'm52'), (UUID(), 'r3', 'm53'),
(UUID(), 'r3', 'm7'),  (UUID(), 'r3', 'm71');

-- manager (r4): 考勤(签到+记录)+请假全量+通知全量+看板（无员工管理/部门管理/角色管理）
INSERT INTO sys_role_menu (id, role_id, menu_id) VALUES
(UUID(), 'r4', 'm3'),  (UUID(), 'r4', 'm31'), (UUID(), 'r4', 'm32'),
(UUID(), 'r4', 'm4'),  (UUID(), 'r4', 'm41'), (UUID(), 'r4', 'm42'), (UUID(), 'r4', 'm43'), (UUID(), 'r4', 'm44'),
(UUID(), 'r4', 'm5'),  (UUID(), 'r4', 'm51'), (UUID(), 'r4', 'm52'), (UUID(), 'r4', 'm53'),
(UUID(), 'r4', 'm7'),  (UUID(), 'r4', 'm71');

-- employee (r5): 考勤(签到+记录)+请假(申请+我的)+通知列表（无看板）
INSERT INTO sys_role_menu (id, role_id, menu_id) VALUES
(UUID(), 'r5', 'm3'),  (UUID(), 'r5', 'm31'), (UUID(), 'r5', 'm32'),
(UUID(), 'r5', 'm4'),  (UUID(), 'r5', 'm41'), (UUID(), 'r5', 'm42'),
(UUID(), 'r5', 'm5'),  (UUID(), 'r5', 'm51');

-- ============================================
-- 五、登录账号（29 人，密码 123456）
-- ============================================
INSERT INTO sys_user (id, username, password_hash, user_code, is_active) VALUES
('u1',  'EMP0001', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100001, 1),
('u2',  'EMP0002', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100002, 1),
('u3',  'EMP0003', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100003, 1),
('u4',  'EMP0004', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100004, 1),
('u5',  'EMP0005', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100005, 1),
('u6',  'EMP0006', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100006, 1),
('u7',  'EMP0007', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100007, 1),
('u8',  'EMP0008', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100008, 1),
('u9',  'EMP0009', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100009, 1),
('u10', 'EMP0010', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100010, 1),
('u11', 'EMP0011', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100011, 1),
('u12', 'EMP0012', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100012, 1),
('u13', 'EMP0013', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100013, 1),
('u14', 'EMP0014', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100014, 1),
('u15', 'EMP0015', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100015, 1),
('u16', 'EMP0016', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100016, 1),
('u17', 'EMP0017', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100017, 1),
('u18', 'EMP0018', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100018, 1),
('u19', 'EMP0019', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100019, 1),
('u20', 'EMP0020', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100020, 1),
('u21', 'EMP0021', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100021, 1),
('u22', 'EMP0022', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100022, 1),
('u23', 'EMP0023', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100023, 1),
('u24', 'EMP0024', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100024, 1),
('u25', 'EMP0025', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100025, 1),
('u26', 'EMP0026', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100026, 1),
('u27', 'EMP0027', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100027, 1),
('u28', 'EMP0028', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100028, 1),
('u29', 'EMP0029', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 100029, 1);

-- ============================================
-- 六、员工档案（29 人）
--     gender: 1=男, 0=女
-- ============================================
INSERT INTO sys_employee (id, user_id, department_id, employee_no, real_name, gender, position, hire_date, status) VALUES
-- 某某某有限公司
('e1',  'u1',  'd1',  'EMP0001', '赵乾程', 1, '系统管理员',     '2026-07-01', 1),
-- 总经理办公室
('e2',  'u2',  'd2',  'EMP0002', '周建国', 1, '总经理',         '2026-07-01', 1),
('e3',  'u3',  'd2',  'EMP0003', '林晓薇', 0, '董事长助理',     '2026-07-01', 1),
-- 行政人事部
('e4',  'u4',  'd3',  'EMP0004', '陈雅琴', 0, '人事行政总监',   '2026-07-01', 1),
('e5',  'u5',  'd4',  'EMP0005', '孙丽华', 0, '人事组长',       '2026-07-01', 1),
('e6',  'u6',  'd4',  'EMP0006', '吴佳慧', 0, '招聘专员',       '2026-07-01', 1),
('e7',  'u7',  'd5',  'EMP0007', '郑文博', 1, '行政后勤组长',   '2026-07-01', 1),
('e8',  'u8',  'd5',  'EMP0008', '黄美玲', 0, '后勤专员',       '2026-07-01', 1),
-- 技术研发部
('e9',  'u9',  'd6',  'EMP0009', '张伟民', 1, '技术总监',       '2026-07-01', 1),
('e10', 'u10', 'd7',  'EMP0010', '李子轩', 1, '后端组长',       '2026-07-01', 1),
('e11', 'u11', 'd7',  'EMP0011', '王子豪', 1, '后端工程师',     '2026-07-01', 1),
('e12', 'u12', 'd8',  'EMP0012', '杨雨桐', 0, '前端组长',       '2026-07-01', 1),
('e13', 'u13', 'd8',  'EMP0013', '刘思远', 1, '前端工程师',     '2026-07-01', 1),
('e14', 'u14', 'd9',  'EMP0014', '马晓军', 1, '测试运维组长',   '2026-07-01', 1),
('e15', 'u15', 'd9',  'EMP0015', '何雪莹', 0, '运维工程师',     '2026-07-01', 1),
-- 市场运营部
('e16', 'u16', 'd10', 'EMP0016', '谢志强', 1, '市场运营总监',   '2026-07-01', 1),
('e17', 'u17', 'd11', 'EMP0017', '邓家豪', 1, '销售一组组长',   '2026-07-01', 1),
('e18', 'u18', 'd11', 'EMP0018', '许慧琳', 0, '销售代表',       '2026-07-01', 1),
('e19', 'u19', 'd12', 'EMP0019', '彭嘉伟', 1, '销售二组组长',   '2026-07-01', 1),
('e20', 'u20', 'd12', 'EMP0020', '冯小燕', 0, '销售代表',       '2026-07-01', 1),
('e21', 'u21', 'd13', 'EMP0021', '蔡雨晴', 0, '新媒体组长',     '2026-07-01', 1),
-- 财务部
('e22', 'u22', 'd14', 'EMP0022', '沈月华', 0, '财务总监',       '2026-07-01', 1),
('e23', 'u23', 'd15', 'EMP0023', '蒋志明', 1, '会计核算组长',   '2026-07-01', 1),
('e24', 'u24', 'd15', 'EMP0024', '丁晓芳', 0, '核算员',         '2026-07-01', 1),
('e25', 'u25', 'd16', 'EMP0025', '方倩文', 0, '出纳薪资组长',   '2026-07-01', 1),
('e26', 'u26', 'd16', 'EMP0026', '宋国强', 1, '薪资专员',       '2026-07-01', 1),
-- 综合保障部
('e27', 'u27', 'd17', 'EMP0027', '高建军', 1, '综合保障主管',   '2026-07-01', 1),
('e28', 'u28', 'd17', 'EMP0028', '唐雅芬', 0, '后勤保障专员',   '2026-07-01', 1),
('e29', 'u29', 'd17', 'EMP0029', '罗志勇', 1, '安全管理员',     '2026-07-01', 1);

-- ============================================
-- 七、部门（17 个，树形结构）
-- ============================================
INSERT INTO sys_department (id, parent_id, name, sort_order, manager_id, status) VALUES
('d1',  NULL, '某某某有限公司', 1,  'e2',  1),
('d2',  'd1', '总经理办公室',   2,  'e2',  1),
('d3',  'd1', '行政人事部',     3,  'e4',  1),
('d4',  'd3', '人事组',         4,  'e5',  1),
('d5',  'd3', '行政后勤组',     5,  'e7',  1),
('d6',  'd1', '技术研发部',     6,  'e9',  1),
('d7',  'd6', '后端开发组',     7,  'e10', 1),
('d8',  'd6', '前端开发组',     8,  'e12', 1),
('d9',  'd6', '测试运维组',     9,  'e14', 1),
('d10', 'd1', '市场运营部',     10, 'e16', 1),
('d11', 'd10','销售业务一组',   11, 'e17', 1),
('d12', 'd10','销售业务二组',   12, 'e19', 1),
('d13', 'd10','新媒体运营组',   13, 'e21', 1),
('d14', 'd1', '财务部',         14, 'e22', 1),
('d15', 'd14','会计核算组',     15, 'e23', 1),
('d16', 'd14','出纳薪资组',     16, 'e25', 1),
('d17', 'd1', '综合保障部',     17, 'e27', 1);

-- ============================================
-- 八、用户-角色关联
-- ============================================
INSERT INTO sys_user_role (id, user_id, role_id) VALUES
(UUID(), 'u1',  'r1'),  -- 赵乾程 → 超级管理员
(UUID(), 'u2',  'r2'),  -- 周建国 → 总经理
(UUID(), 'u3',  'r5'),  -- 林晓薇 → 普通员工
(UUID(), 'u4',  'r4'),  -- 陈雅琴 → 部门主管
(UUID(), 'u5',  'r3'),  -- 孙丽华 → 人事专员
(UUID(), 'u6',  'r3'),  -- 吴佳慧 → 人事专员
(UUID(), 'u7',  'r4'),  -- 郑文博 → 部门主管
(UUID(), 'u8',  'r5'),  -- 黄美玲 → 普通员工
(UUID(), 'u9',  'r4'),  -- 张伟民 → 部门主管
(UUID(), 'u10', 'r4'),  -- 李子轩 → 部门主管
(UUID(), 'u11', 'r5'),  -- 王子豪 → 普通员工
(UUID(), 'u12', 'r4'),  -- 杨雨桐 → 部门主管
(UUID(), 'u13', 'r5'),  -- 刘思远 → 普通员工
(UUID(), 'u14', 'r4'),  -- 马晓军 → 部门主管
(UUID(), 'u15', 'r5'),  -- 何雪莹 → 普通员工
(UUID(), 'u16', 'r4'),  -- 谢志强 → 部门主管
(UUID(), 'u17', 'r4'),  -- 邓家豪 → 部门主管
(UUID(), 'u18', 'r5'),  -- 许慧琳 → 普通员工
(UUID(), 'u19', 'r4'),  -- 彭嘉伟 → 部门主管
(UUID(), 'u20', 'r5'),  -- 冯小燕 → 普通员工
(UUID(), 'u21', 'r4'),  -- 蔡雨晴 → 部门主管
(UUID(), 'u22', 'r4'),  -- 沈月华 → 部门主管
(UUID(), 'u23', 'r4'),  -- 蒋志明 → 部门主管
(UUID(), 'u24', 'r5'),  -- 丁晓芳 → 普通员工
(UUID(), 'u25', 'r4'),  -- 方倩文 → 部门主管
(UUID(), 'u26', 'r5'),  -- 宋国强 → 普通员工
(UUID(), 'u27', 'r4'),  -- 高建军 → 部门主管
(UUID(), 'u28', 'r5'),  -- 唐雅芬 → 普通员工
(UUID(), 'u29', 'r5');  -- 罗志勇 → 普通员工

-- ============================================
-- 九、员工汇报关系（上下级）
-- ============================================
INSERT INTO employee_report_relation (id, superior_id, subordinate_id) VALUES
-- 总经理直管
(UUID(), 'e2',  'e3'),   -- 周建国 → 林晓薇
(UUID(), 'e2',  'e4'),   -- 周建国 → 陈雅琴
(UUID(), 'e2',  'e9'),   -- 周建国 → 张伟民
(UUID(), 'e2',  'e16'),  -- 周建国 → 谢志强
(UUID(), 'e2',  'e22'),  -- 周建国 → 沈月华
(UUID(), 'e2',  'e27'),  -- 周建国 → 高建军
-- 行政人事部
(UUID(), 'e4',  'e5'),   -- 陈雅琴 → 孙丽华
(UUID(), 'e4',  'e7'),   -- 陈雅琴 → 郑文博
(UUID(), 'e5',  'e6'),   -- 孙丽华 → 吴佳慧
(UUID(), 'e7',  'e8'),   -- 郑文博 → 黄美玲
-- 技术研发部
(UUID(), 'e9',  'e10'),  -- 张伟民 → 李子轩
(UUID(), 'e9',  'e12'),  -- 张伟民 → 杨雨桐
(UUID(), 'e9',  'e14'),  -- 张伟民 → 马晓军
(UUID(), 'e10', 'e11'),  -- 李子轩 → 王子豪
(UUID(), 'e12', 'e13'),  -- 杨雨桐 → 刘思远
(UUID(), 'e14', 'e15'),  -- 马晓军 → 何雪莹
-- 市场运营部
(UUID(), 'e16', 'e17'),  -- 谢志强 → 邓家豪
(UUID(), 'e16', 'e19'),  -- 谢志强 → 彭嘉伟
(UUID(), 'e16', 'e21'),  -- 谢志强 → 蔡雨晴
(UUID(), 'e17', 'e18'),  -- 邓家豪 → 许慧琳
(UUID(), 'e19', 'e20'),  -- 彭嘉伟 → 冯小燕
-- 财务部
(UUID(), 'e22', 'e23'),  -- 沈月华 → 蒋志明
(UUID(), 'e22', 'e25'),  -- 沈月华 → 方倩文
(UUID(), 'e23', 'e24'),  -- 蒋志明 → 丁晓芳
(UUID(), 'e25', 'e26'),  -- 方倩文 → 宋国强
-- 综合保障部
(UUID(), 'e27', 'e28'),  -- 高建军 → 唐雅芬
(UUID(), 'e27', 'e29');  -- 高建军 → 罗志勇
