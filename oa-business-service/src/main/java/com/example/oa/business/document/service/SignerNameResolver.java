package com.example.oa.business.document.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 签名证书里的人名（B37 从 {@code DocumentSealController} 抽出来）。
 * <p>
 * 先按 employeeId 查内部接口，查不到再退回 userId。证书里的 CN 是对外可见的，
 * 写 u1 这种账号没有意义；但系统服务不可用时也不能因此签不了名，所以只降级、不抛错。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SignerNameResolver {

    private final EmployeeFeignClient employeeFeignClient;

    public String resolve() {
        String employeeId = UserContext.getEmployeeId();
        if (employeeId != null && !employeeId.isBlank()) {
            try {
                Result<EmployeeInternalDTO> resp = employeeFeignClient.getById(employeeId);
                if (resp != null && resp.getData() != null
                        && resp.getData().getRealName() != null
                        && !resp.getData().getRealName().isBlank()) {
                    return resp.getData().getRealName();
                }
            } catch (Exception e) {
                log.warn("查员工姓名失败，签名者退回 userId: {}", e.getMessage());
            }
        }
        return UserContext.getUserId();
    }
}
