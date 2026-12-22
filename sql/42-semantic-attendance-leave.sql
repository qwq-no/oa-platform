-- =============================================================
-- 42-semantic-attendance-leave.sql（B124：考勤 / 请假语义只读视图）
--
-- 只新增三张只读视图，不改 base 表、不写业务数据；CREATE OR REPLACE VIEW 可重放。
-- 视图统一带员工姓名、工号、当前部门与中文标签；数据范围仍由 business 按登录态
-- 另加 employee_id in (...)，/semantic/query 权限不改。
-- =============================================================

SET NAMES utf8mb4;

CREATE OR REPLACE VIEW v_semantic_attendance_record AS
SELECT ar.id AS id,
       ar.employee_id AS employee_id,
       e.employee_no AS employee_no,
       e.real_name AS real_name,
       e.department_id AS department_id,
       d.name AS dept_name,
       ar.check_in_date AS check_in_date,
       ar.check_in_time AS check_in_time,
       tc.label AS time_label,
       ar.check_in_type AS check_in_type,
       CASE ar.check_in_type
           WHEN 'normal' THEN '正常打卡'
           WHEN 'makeup' THEN '补卡'
           WHEN 'late' THEN '迟到'
           ELSE ar.check_in_type
       END AS check_in_type_label
FROM attendance_record ar
JOIN sys_employee e ON e.id = ar.employee_id
LEFT JOIN sys_department d ON d.id = e.department_id
LEFT JOIN attendance_time_config tc ON tc.id = ar.time_config_id;

CREATE OR REPLACE VIEW v_semantic_leave_request AS
SELECT lr.id AS id,
       lr.employee_id AS employee_id,
       e.employee_no AS employee_no,
       e.real_name AS real_name,
       e.department_id AS department_id,
       d.name AS dept_name,
       lr.leave_type AS leave_type,
       CASE lr.leave_type
           WHEN 'annual' THEN '年假'
           WHEN 'sick' THEN '病假'
           WHEN 'personal' THEN '事假'
           WHEN 'marriage' THEN '婚假'
           ELSE lr.leave_type
       END AS leave_type_label,
       lr.start_date AS start_date,
       lr.end_date AS end_date,
       lr.duration_days AS duration_days,
       lr.status AS status,
       CASE lr.status
           WHEN 'pending' THEN '审批中'
           WHEN 'approved' THEN '已通过'
           WHEN 'rejected' THEN '已驳回'
           WHEN 'cancelled' THEN '已撤回'
           WHEN 'closed' THEN '已关闭'
           ELSE lr.status
       END AS status_label,
       lr.reason AS reason,
       lr.created_at AS created_at
FROM leave_request lr
JOIN sys_employee e ON e.id = lr.employee_id
LEFT JOIN sys_department d ON d.id = e.department_id;

CREATE OR REPLACE VIEW v_semantic_leave_balance AS
SELECT b.id AS id,
       b.employee_id AS employee_id,
       e.employee_no AS employee_no,
       e.real_name AS real_name,
       e.department_id AS department_id,
       d.name AS dept_name,
       b.leave_type AS leave_type,
       CASE b.leave_type
           WHEN 'annual' THEN '年假'
           WHEN 'sick' THEN '病假'
           WHEN 'personal' THEN '事假'
           WHEN 'marriage' THEN '婚假'
           ELSE b.leave_type
       END AS leave_type_label,
       b.year AS year,
       b.total_days AS total_days,
       b.used_days AS used_days,
       b.total_days - b.used_days AS remaining_days
FROM leave_balance b
JOIN sys_employee e ON e.id = b.employee_id
LEFT JOIN sys_department d ON d.id = e.department_id;
