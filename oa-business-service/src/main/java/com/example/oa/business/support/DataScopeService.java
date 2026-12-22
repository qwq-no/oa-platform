package com.example.oa.business.support;

import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 数据范围（scope）→ 可见员工集合（B103）。
 * <p>
 * 口径与原先 {@code LeaveServiceImpl} / {@code AttendanceServiceImpl} 里的两份实现逐条一致，
 * 只是收敛到一处：
 * <ul>
 *   <li>{@code scope=1} → 仅自己；</li>
 *   <li>{@code scope=2} → 当前员工所在部门及子部门的在职/在册员工（部门树，含自身）；</li>
 *   <li>{@code scope=3} → 全公司（返回 {@code null} 表示不加限制）。</li>
 * </ul>
 * 任何查不到/异常都保守退回「仅自己」，不放大可见范围。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataScopeService {

    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;

    /**
     * 根据 scope 确定可见的员工 ID 集合。
     *
     * @return {@code null} 表示全公司（scope=3）；否则是可见员工 ID 集合（可能为空）
     */
    public Set<String> visibleEmployeeIds(String employeeId, int scope) {
        try {
            if (scope == 1) {
                return Set.of(employeeId);
            }

            if (scope == 2) {
                Result<EmployeeInternalDTO> empR = employeeFeignClient.getById(employeeId);
                if (empR == null || empR.getData() == null || empR.getData().getDepartmentId() == null) {
                    log.warn("查员工部门失败或无部门: employeeId={}", employeeId);
                    return Set.of(employeeId);
                }
                return deptEmployeeIds(empR.getData().getDepartmentId());
            }

            if (scope == 3) {
                return null; // 全公司，不加限制
            }

            return Set.of(employeeId);
        } catch (Exception e) {
            log.warn("解析员工范围失败, fallback 到仅个人: {}", e.getMessage());
            return Set.of(employeeId);
        }
    }

    /**
     * B126：出勤率统计需要显式员工名单（scope=3 不能在分母里用 null 表示“全公司”）。
     * <p>
     * scope=1/2 与 {@link #visibleEmployeeIds} 同口径；scope=3 取所有部门树下的在职员工，
     * 与看板 {@code getAllActiveEmployeeIds} 口径一致。查询失败保守返回空名单。
     */
    public List<String> visibleEmployeeList(String employeeId, int scope) {
        if (scope == 3) {
            return allActiveEmployeeIds();
        }
        Set<String> ids = visibleEmployeeIds(employeeId, scope);
        return ids == null ? List.of() : new ArrayList<>(ids);
    }

    private List<String> allActiveEmployeeIds() {
        try {
            Result<List<DepartmentInternalDTO>> r = departmentFeignClient.listAll();
            if (r != null && r.getData() != null) {
                List<String> allDeptIds = new ArrayList<>();
                collectDeptIds(r.getData(), allDeptIds);
                if (!allDeptIds.isEmpty()) {
                    Result<List<String>> empR = employeeFeignClient.getEmployeeIdsByDepts(allDeptIds);
                    if (empR != null && empR.getData() != null) {
                        return empR.getData();
                    }
                }
            }
        } catch (Exception e) {
            log.warn("查全公司员工失败，统计范围按空处理: {}", e.getMessage());
        }
        return List.of();
    }

    private void collectDeptIds(List<DepartmentInternalDTO> tree, List<String> result) {
        if (tree == null) {
            return;
        }
        for (DepartmentInternalDTO d : tree) {
            if (d == null) {
                continue;
            }
            result.add(d.getId());
            if (d.getChildren() != null) {
                collectDeptIds(d.getChildren(), result);
            }
        }
    }

    /**
     * 指定部门及所有子部门的员工 ID 集合。
     * <p>
     * 查部门/查员工失败时返回空集合（与原实现一致，不放大范围）。
     */
    public Set<String> deptEmployeeIds(String deptId) {
        try {
            Result<List<String>> subDeptR = departmentFeignClient.getSubDeptIds(deptId);
            List<String> deptIds = new ArrayList<>();
            deptIds.add(deptId); // 含自身
            if (subDeptR != null && subDeptR.getData() != null) {
                deptIds.addAll(subDeptR.getData());
            }

            Result<List<String>> empR = employeeFeignClient.getEmployeeIdsByDepts(deptIds);
            if (empR != null && empR.getData() != null) {
                return new LinkedHashSet<>(empR.getData());
            }
        } catch (Exception e) {
            log.warn("查部门员工失败: deptId={}, msg={}", deptId, e.getMessage());
        }
        return Collections.emptySet();
    }

    /**
     * 当前用户能不能查看目标员工的数据。
     * <p>
     * 本人永远可看（scope≥1 保证）；scope=3 全公司可看；scope=2 看部门树；
     * 其余一律按「仅自己」保守处理。
     */
    public boolean canView(String viewerEmployeeId, int scope, String targetEmployeeId) {
        if (viewerEmployeeId == null || targetEmployeeId == null) {
            return false;
        }
        if (viewerEmployeeId.equals(targetEmployeeId)) {
            return true;
        }
        Set<String> visible = visibleEmployeeIds(viewerEmployeeId, scope);
        return visible == null || visible.contains(targetEmployeeId);
    }
}
