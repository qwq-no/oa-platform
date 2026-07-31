package com.example.oa.business.feign;

import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

/**
 * 调用 oa-system-service 的部门内部接口。
 */
@FeignClient(name = "oa-system-service", contextId = "departmentFeignClient", path = "/internal")
public interface DepartmentFeignClient {

    @GetMapping("/departments")
    Result<List<DepartmentInternalDTO>> listAll();

    @GetMapping("/departments/{id}")
    Result<DepartmentInternalDTO> getById(@PathVariable String id);

    @GetMapping("/departments/{id}/employee-ids")
    Result<List<String>> getEmployeeIdsByDept(@PathVariable String id);

    @GetMapping("/departments/{id}/sub-ids")
    Result<List<String>> getSubDeptIds(@PathVariable String id);
}
