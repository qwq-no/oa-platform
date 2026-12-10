package com.example.oa.business.task;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** B65：定时任务的发布人解析必须容错，不能因为查账号失败把任务带崩。 */
class AdminPublisherTest {

    @Test
    void 取admin角色第一个成员() {
        EmployeeFeignClient feign = mock(EmployeeFeignClient.class);
        when(feign.getRoleUserIds("admin")).thenReturn(Result.success(List.of("u7", "u1")));

        assertEquals("u7", new AdminPublisher(feign).resolve());
    }

    @Test
    void 角色下没有成员返回null() {
        EmployeeFeignClient feign = mock(EmployeeFeignClient.class);
        when(feign.getRoleUserIds("admin")).thenReturn(Result.success(List.of()));

        assertNull(new AdminPublisher(feign).resolve());
    }

    @Test
    void 查询抛异常返回null() {
        EmployeeFeignClient feign = mock(EmployeeFeignClient.class);
        when(feign.getRoleUserIds("admin")).thenThrow(new RuntimeException("feign 超时"));

        assertNull(new AdminPublisher(feign).resolve());
    }
}
