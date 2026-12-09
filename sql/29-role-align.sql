-- =============================================================
-- 角色与部门层级对齐（B57）—— 只改数据，不改表结构
--
-- 口径（plans/57 + D-23 + D-24）：
--   ① sys_role 只表示「权限集合 + 数据范围」，不表示审批级别；
--      角色 code 用职务名（hr_director），不用 level2_approver 这类审批序号。
--   ② 审批层级由 semantic_rule 决定，审批人由 resolver 解析（结构 → 角色 → 岗位）。
--   ③ 角色持有集合必须与部门负责人结构一致：
--      任何启用部门的 manager_id 都持有 manager；公司节点负责人额外持 general_manager（且仅一人）。
--
-- 本批做四件事：
--   ① 新增 hr_director / finance_director 两个角色（规则与下一批报销规则要用）；
--   ② 解绑三个测试账号（EMP0032/EMP0033/EMP0034，姓名"1"/"1"/"2"）的 general_manager，
--      账号本身不删；
--   ③ 按 sys_department.manager_id 补齐 manager 角色（当前 14/16，缺周建国、孙丽华）；
--   ④ hr_director → EMP0004（陈雅琴）、finance_director → EMP0022（沈月华），
--      一律按 employee_no 定位，不按姓名（重名会绑错）。
--
-- 可重放：INSERT ... ON DUPLICATE KEY UPDATE / INSERT IGNORE + NOT EXISTS /
--         DELETE 用「只删测试账号的 GM 绑定」这一定向条件，连跑两次 exit=0，绑定数不变。
--         说明：sys_user_role 已有 uk_user_role(user_id, role_id)，INSERT IGNORE 本身幂等；
--         仍加 NOT EXISTS 是为了让"插几条"在两次执行里都可读（0 行）。
--
-- 与任务书的两处事实差异（详见报告）：
--   1) 任务书写"manager_id 已覆盖全部 16 个部门"，实际是 17 个启用部门、16 个不同负责人
--      （周建国同时是 d1 公司与"总经理办公室"的负责人）；
--   2) 任务书写"3 名员工 position 为空"，实际 6 行（其中 3 行 status=0：EMP0033/34/35）。
--      本批按约定不修岗位，只在报告里列出。
-- =============================================================

SET NAMES utf8mb4;

-- ---------- ① 新增两个职务角色 ----------
INSERT INTO sys_role (id, code, name, description, scope, status)
VALUES ('r6', 'hr_director', '人事总监',
        '规则 leave_over_7_days_needs_hr_director 的 hr_director 审批角色', 3, 1)
ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description),
                        scope = VALUES(scope), status = VALUES(status), deleted_at = NULL;

INSERT INTO sys_role (id, code, name, description, scope, status)
VALUES ('r7', 'finance_director', '财务负责人',
        '报销/差旅类规则的 finance_director 审批角色（《费用报销管理办法》§4）', 3, 1)
ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description),
                        scope = VALUES(scope), status = VALUES(status), deleted_at = NULL;

-- ---------- ② 解绑测试账号的总经理角色（先打印，再解绑） ----------
SELECT '解绑前：general_manager 持有人' AS step;
SELECT u.id AS user_id, u.username, e.employee_no, e.real_name, u.is_active
FROM sys_user u
JOIN sys_employee e ON e.user_id = u.id
JOIN sys_user_role ur ON ur.user_id = u.id
JOIN sys_role r ON r.id = ur.role_id
WHERE r.code = 'general_manager'
ORDER BY e.employee_no;

SELECT '本次将解绑的测试账号' AS step;
SELECT u.id AS user_id, u.username, e.employee_no, e.real_name, u.is_active
FROM sys_user u
JOIN sys_employee e ON e.user_id = u.id
WHERE e.employee_no IN ('EMP0032', 'EMP0033', 'EMP0034')
ORDER BY e.employee_no;

DELETE ur
FROM sys_user_role ur
JOIN sys_role r ON r.id = ur.role_id AND r.code = 'general_manager'
JOIN sys_employee e ON e.user_id = ur.user_id
WHERE e.employee_no IN ('EMP0032', 'EMP0033', 'EMP0034');

-- ---------- ③ 部门负责人补齐 manager 角色 ----------
-- 覆盖 d1 公司节点（周建国）与各层部门/组；只补缺失绑定。
INSERT IGNORE INTO sys_user_role (id, user_id, role_id)
SELECT UUID(), e.user_id, r.id
FROM sys_department d
JOIN sys_employee e ON e.id = d.manager_id
JOIN sys_role r ON r.code = 'manager'
WHERE d.status = 1
  AND d.deleted_at IS NULL
  AND d.manager_id IS NOT NULL
  AND e.status = 1
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur
                  WHERE ur.user_id = e.user_id AND ur.role_id = r.id);

-- ---------- ④ 职务角色绑定（按 employee_no，不按姓名） ----------
INSERT IGNORE INTO sys_user_role (id, user_id, role_id)
SELECT UUID(), e.user_id, r.id
FROM sys_employee e
JOIN sys_role r ON r.code = 'hr_director'
WHERE e.employee_no = 'EMP0004'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur
                  WHERE ur.user_id = e.user_id AND ur.role_id = r.id);

INSERT IGNORE INTO sys_user_role (id, user_id, role_id)
SELECT UUID(), e.user_id, r.id
FROM sys_employee e
JOIN sys_role r ON r.code = 'finance_director'
WHERE e.employee_no = 'EMP0022'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur
                  WHERE ur.user_id = e.user_id AND ur.role_id = r.id);

-- ---------- ⑤ 执行后自检（只读，供报告粘贴） ----------
SELECT '执行后：各角色持有人数' AS step;
SELECT r.code, r.name, r.scope, COUNT(ur.user_id) AS holders
FROM sys_role r
LEFT JOIN sys_user_role ur ON ur.role_id = r.id
WHERE r.deleted_at IS NULL
GROUP BY r.id, r.code, r.name, r.scope
ORDER BY r.code;

SELECT '执行后：仍未持有 manager 的部门负责人（应为 0 行）' AS step;
SELECT d.name AS dept, e.employee_no, e.real_name
FROM sys_department d
JOIN sys_employee e ON e.id = d.manager_id
WHERE d.status = 1 AND d.deleted_at IS NULL AND e.status = 1
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur
                  JOIN sys_role r ON r.id = ur.role_id AND r.code = 'manager'
                  WHERE ur.user_id = e.user_id);
