package com.example.oa.business.feign;

import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 调用 oa-system-service 的员工内部接口。
 */
@FeignClient(name = "oa-system-service", contextId = "employeeFeignClient", path = "/internal")
public interface EmployeeFeignClient {

    @GetMapping("/employees/{id}")
    Result<EmployeeInternalDTO> getById(@PathVariable String id);

    @GetMapping("/employees/count")
    Result<Long> getCount();

    @GetMapping("/employees/{id}/subordinates")
    Result<List<String>> getSubordinateIds(@PathVariable String id);

    @GetMapping("/employees/direct-subordinates/{id}")
    Result<List<String>> getDirectSubordinateIds(@PathVariable String id);

    @GetMapping("/employees/by-departments")
    Result<List<String>> getEmployeeIdsByDepts(@RequestParam List<String> deptIds);

    /** 按角色 code 查成员 userId（B64 档案到期提醒的兜底收件人）。 */
    @GetMapping("/roles/{code}/user-ids")
    Result<List<String>> getRoleUserIds(@PathVariable String code);
}
