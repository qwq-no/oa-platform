package com.example.oa.business.semantic.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 人员/部门的只读目录（B59 审批链 resolver 的数据源）。
 * <p>
 * 为什么直接读库而不是全走 Feign：审批链要按"人 → 部门 → 上级部门"逐级取数，
 * 一轮解析要取十几次，走 Feign 就是十几次跨服务调用；而 system-service 与 business-service
 * 共用同一个库，语义层（{@code SemanticQueryService}）本来就是直读 {@code sys_employee}。
 * <p>
 * 只读、只查白名单列、不做任何写操作；员工状态与部门状态由调用方决定怎么用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PeopleDirectory {

    private static final String EMPLOYEE_COLUMNS =
            "id, user_id, employee_no, real_name, department_id, position, status";
    private static final String DEPARTMENT_COLUMNS = "id, parent_id, name, manager_id, status";

    private final JdbcTemplate jdbcTemplate;

    /** 员工（{@code id} 与 {@code userId} 是两个 id 空间，别混用）。 */
    public record Employee(String id, String userId, String employeeNo, String realName,
                           String departmentId, String position, Integer status) {
    }

    public record Department(String id, String parentId, String name, String managerId, Integer status) {
    }

    public Employee byId(String employeeId) {
        return first("SELECT " + EMPLOYEE_COLUMNS + " FROM sys_employee WHERE id = ?", employeeId);
    }

    public Employee byNo(String employeeNo) {
        return first("SELECT " + EMPLOYEE_COLUMNS + " FROM sys_employee WHERE employee_no = ?", employeeNo);
    }

    /** 按 {@code sys_user_role.user_id} 批量取员工（角色成员的 id 空间是 userId）。 */
    public List<Employee> byUserIds(Collection<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>(userIds);
        String sql = "SELECT " + EMPLOYEE_COLUMNS + " FROM sys_employee WHERE user_id IN ("
                + placeholders(ids.size()) + ")";
        return toEmployees(jdbcTemplate.queryForList(sql, ids.toArray()));
    }

    /** 岗位精确匹配：{@code position:<text>} 这类 resolver 用。 */
    public List<Employee> byPosition(String position) {
        if (position == null || position.isBlank()) {
            return List.of();
        }
        return toEmployees(jdbcTemplate.queryForList(
                "SELECT " + EMPLOYEE_COLUMNS + " FROM sys_employee WHERE position = ? ORDER BY employee_no",
                position.trim()));
    }

    /** 部门下的在职员工（按工号排序，结果确定）。 */
    public List<Employee> byDepartment(String departmentId) {
        if (departmentId == null || departmentId.isBlank()) {
            return List.of();
        }
        return toEmployees(jdbcTemplate.queryForList(
                "SELECT " + EMPLOYEE_COLUMNS + " FROM sys_employee WHERE department_id = ?"
                        + " AND status = 1 ORDER BY employee_no", departmentId));
    }

    /** 按部门名查（模糊、取第一个匹配）：问答里说"人事组"时用它定位部门。 */
    public Department departmentByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return firstDepartment("SELECT " + DEPARTMENT_COLUMNS + " FROM sys_department"
                + " WHERE name LIKE ? AND status = 1 ORDER BY id LIMIT 1", "%" + name.trim() + "%");
    }

    public Department department(String departmentId) {
        if (departmentId == null || departmentId.isBlank()) {
            return null;
        }
        return firstDepartment("SELECT " + DEPARTMENT_COLUMNS + " FROM sys_department WHERE id = ?",
                departmentId);
    }

    /**
     * 批量取员工姓名：{@code id → real_name}（B69 列表回填用）。
     * <p>
     * 一页只发一条 SQL：id 先去重、空白丢掉，**空集合不发查询**。
     */
    public Map<String, String> employeeNames(Collection<String> employeeIds) {
        return names("SELECT id, real_name FROM sys_employee WHERE id IN (", employeeIds,
                "id", "real_name");
    }

    /**
     * 批量按工号取姓名：{@code employee_no → real_name}（B80 档案兜底）。
     * <p>
     * {@code doc_archive.generated_by} 的口径是「员工 id 或工号或 system」，
     * 先按 id 查、查不到再按工号查，两种历史值都能显示成人名。同样去重、空集合不发查询。
     */
    public Map<String, String> employeeNamesByNo(Collection<String> employeeNos) {
        return names("SELECT employee_no, real_name FROM sys_employee WHERE employee_no IN (",
                employeeNos, "employee_no", "real_name");
    }

    /** 批量取部门名：{@code id → name}；与 {@link #employeeNames} 同口径（去重、空集合不发查询）。 */
    public Map<String, String> departmentNames(Collection<String> departmentIds) {
        return names("SELECT id, name FROM sys_department WHERE id IN (", departmentIds,
                "id", "name");
    }

    /** 在职员工人数（B72：全员公告预览要显示「将发给 N 人」）。 */
    public long countActiveEmployees() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_employee WHERE status = 1", Long.class);
        return count == null ? 0L : count;
    }

    // ------------------------------------------------------------------ 内部

    private Map<String, String> names(String sqlPrefix, Collection<String> ids,
                                      String keyColumn, String nameColumn) {
        Map<String, String> out = new LinkedHashMap<>();
        if (ids == null) {
            return out;
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String id : ids) {
            if (id != null && !id.isBlank()) {
                distinct.add(id);
            }
        }
        if (distinct.isEmpty()) {
            return out;
        }
        List<String> args = new ArrayList<>(distinct);
        String sql = sqlPrefix + placeholders(args.size()) + ")";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql, args.toArray())) {
            String id = text(row, keyColumn);
            if (id != null) {
                out.put(id, text(row, nameColumn));
            }
        }
        return out;
    }

    private Employee first(String sql, Object arg) {
        List<Employee> rows = toEmployees(jdbcTemplate.queryForList(sql, arg));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Department firstDepartment(String sql, Object arg) {
        List<Department> rows = toDepartments(jdbcTemplate.queryForList(sql, arg));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String placeholders(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('?');
        }
        return sb.toString();
    }

    private static List<Employee> toEmployees(List<Map<String, Object>> rows) {
        List<Employee> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            out.add(new Employee(text(row, "id"), text(row, "user_id"), text(row, "employee_no"),
                    text(row, "real_name"), text(row, "department_id"), text(row, "position"),
                    number(row, "status")));
        }
        return out;
    }

    private static List<Department> toDepartments(List<Map<String, Object>> rows) {
        List<Department> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            out.add(new Department(text(row, "id"), text(row, "parent_id"), text(row, "name"),
                    text(row, "manager_id"), number(row, "status")));
        }
        return out;
    }

    private static String text(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static Integer number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number n ? n.intValue() : null;
    }
}
