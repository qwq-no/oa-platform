package com.example.oa.business.support;

import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 数据范围（scope）收敛后的口径（B103）：与请假/考勤原实现一致。 */
class DataScopeServiceTest {

    private EmployeeFeignClient employeeFeignClient;
    private DepartmentFeignClient departmentFeignClient;
    private DataScopeService service;

    @BeforeEach
    void setUp() {
        employeeFeignClient = mock(EmployeeFeignClient.class);
        departmentFeignClient = mock(DepartmentFeignClient.class);
        service = new DataScopeService(employeeFeignClient, departmentFeignClient);
    }

    private EmployeeInternalDTO employee(String id, String deptId) {
        EmployeeInternalDTO dto = new EmployeeInternalDTO();
        dto.setId(id);
        dto.setDepartmentId(deptId);
        return dto;
    }

    @Test
    @DisplayName("scope=1：只有自己，且不查部门")
    void scope1_onlySelf() {
        assertThat(service.visibleEmployeeIds("E1", 1)).containsExactly("E1");
        verify(employeeFeignClient, never()).getById(any());
        verify(departmentFeignClient, never()).getSubDeptIds(any());
    }

    @Test
    @DisplayName("scope=2：本部门 + 子部门全员（含自身部门节点）")
    void scope2_deptTree() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("E1", "d10")));
        when(departmentFeignClient.getSubDeptIds("d10")).thenReturn(Result.success(List.of("d11", "d12")));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d10", "d11", "d12")))
                .thenReturn(Result.success(List.of("E1", "E2", "E3")));

        assertThat(service.visibleEmployeeIds("E1", 2)).containsExactlyInAnyOrder("E1", "E2", "E3");
    }

    @Test
    @DisplayName("scope=2：查不到员工/部门 → 退回仅自己")
    void scope2_lookupFails_fallbackSelf() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(null));
        assertThat(service.visibleEmployeeIds("E1", 2)).containsExactly("E1");

        when(employeeFeignClient.getById("E2")).thenReturn(Result.success(employee("E2", null)));
        assertThat(service.visibleEmployeeIds("E2", 2)).containsExactly("E2");

        when(employeeFeignClient.getById("E3")).thenThrow(new RuntimeException("feign down"));
        assertThat(service.visibleEmployeeIds("E3", 2)).containsExactly("E3");
    }

    @Test
    @DisplayName("scope=2：部门员工查询失败 → 空集合（与原实现一致，不放大）")
    void scope2_deptEmployeesFail_empty() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("E1", "d10")));
        when(departmentFeignClient.getSubDeptIds("d10")).thenReturn(Result.success(List.of()));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d10")))
                .thenThrow(new RuntimeException("feign down"));

        assertThat(service.visibleEmployeeIds("E1", 2)).isEmpty();
    }

    @Test
    @DisplayName("scope=3：全公司，返回 null（不加限制）")
    void scope3_allCompany() {
        assertThat(service.visibleEmployeeIds("E1", 3)).isNull();
    }

    @Test
    @DisplayName("未知 scope：保守退回仅自己")
    void unknownScope_onlySelf() {
        assertThat(service.visibleEmployeeIds("E1", 0)).containsExactly("E1");
        assertThat(service.visibleEmployeeIds("E1", 9)).containsExactly("E1");
    }

    @Test
    @DisplayName("canView 矩阵：本人永远可看；scope=1 只能自己；scope=2 看部门树；scope=3 全公司")
    void canView_matrix() {
        // scope=1
        assertThat(service.canView("E1", 1, "E1")).isTrue();
        assertThat(service.canView("E1", 1, "E2")).isFalse();

        // scope=2：E1 在 d10，部门树 d10+d11 里有 E1/E2；E3 在别组
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("E1", "d10")));
        when(departmentFeignClient.getSubDeptIds("d10")).thenReturn(Result.success(List.of("d11")));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d10", "d11")))
                .thenReturn(Result.success(List.of("E1", "E2")));
        assertThat(service.canView("E1", 2, "E1")).isTrue();
        assertThat(service.canView("E1", 2, "E2")).isTrue();
        assertThat(service.canView("E1", 2, "E3")).isFalse();

        // scope=3
        assertThat(service.canView("E1", 3, "E3")).isTrue();

        // 入参缺失一律拒绝
        assertThat(service.canView(null, 3, "E1")).isFalse();
        assertThat(service.canView("E1", 3, null)).isFalse();
    }

    @Test
    @DisplayName("B126 visibleEmployeeList：scope3 收集全部部门树的在职员工；scope1/2 与 visibleEmployeeIds 同口径")
    void visibleEmployeeList_scopes() {
        DepartmentInternalDTO root = new DepartmentInternalDTO();
        root.setId("d1");
        DepartmentInternalDTO child = new DepartmentInternalDTO();
        child.setId("d2");
        child.setChildren(List.of());
        root.setChildren(List.of(child));
        when(departmentFeignClient.listAll()).thenReturn(Result.success(List.of(root)));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d1", "d2")))
                .thenReturn(Result.success(List.of("E1", "E2", "E3")));

        assertThat(service.visibleEmployeeList("E1", 3)).containsExactly("E1", "E2", "E3");
        assertThat(service.visibleEmployeeList("E1", 1)).containsExactly("E1");

        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("E1", "d10")));
        when(departmentFeignClient.getSubDeptIds("d10")).thenReturn(Result.success(List.of("d11")));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d10", "d11")))
                .thenReturn(Result.success(List.of("E1", "E2")));
        assertThat(service.visibleEmployeeList("E1", 2)).containsExactlyInAnyOrder("E1", "E2");
    }

    @Test
    @DisplayName("B126 visibleEmployeeList：全公司部门树查询失败保守返回空")
    void visibleEmployeeList_scope3Failure_empty() {
        when(departmentFeignClient.listAll()).thenThrow(new RuntimeException("feign down"));
        assertThat(service.visibleEmployeeList("E1", 3)).isEmpty();
    }
}
