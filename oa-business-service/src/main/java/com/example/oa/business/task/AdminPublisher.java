package com.example.oa.business.task;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 定时任务的「发布人」解析（B65）：取 {@code admin} 角色的第一个成员 userId。
 * <p>
 * 定时线程里没有登录态，若照旧把 {@code publisher_id} 写成 {@code system}，
 * 前端按 {@code publisher_id} 查不到姓名会显示空白，所以统一走这里。
 * 查不到账号（无 admin / Feign 失败）返回 {@code null}，由调用方决定跳过。
 */
@Slf4j
@Component
public class AdminPublisher {

    public static final String ADMIN_ROLE = "admin";

    private final EmployeeFeignClient employeeFeignClient;

    public AdminPublisher(EmployeeFeignClient employeeFeignClient) {
        this.employeeFeignClient = employeeFeignClient;
    }

    /** @return admin 角色第一个成员 userId；没有则 {@code null}（已记 warn）。 */
    public String resolve() {
        try {
            Result<List<String>> r = employeeFeignClient.getRoleUserIds(ADMIN_ROLE);
            List<String> ids = r == null ? null : r.getData();
            if (ids == null || ids.isEmpty()) {
                log.warn("定时任务无发布人：角色 {} 下没有成员账号", ADMIN_ROLE);
                return null;
            }
            return ids.get(0);
        } catch (Exception e) {
            log.warn("定时任务无发布人：查角色 {} 成员失败: {}", ADMIN_ROLE, e.getMessage());
            return null;
        }
    }
}
