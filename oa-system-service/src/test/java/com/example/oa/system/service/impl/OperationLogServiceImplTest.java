package com.example.oa.system.service.impl;

import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.OaOperationLogMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.entity.OaOperationLog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)          // JUnit5 + Mockito 集成
class OperationLogServiceImplTest {

    @Mock OaOperationLogMapper operationLogMapper;   // mock 三个依赖
    @Mock UserMapper userMapper;
    @Mock EmployeeMapper employeeMapper;

    @InjectMocks OperationLogServiceImpl service;     // 把 mock 注入被测类

    @Test
    void record_shouldCallInsert_whenCalled() {
        // 被测类传入一个 userId？—— 注意：record() 依赖 OperationLogContext.currentUserId()
        // 它从请求上下文取。这一步会取到 null → 可能跳过 insert。先跑它看会不会失败。
        service.record("employee", "delete", "删除员工", true);

        // 验证 insert 被调用了（这正是 void 方法的"断言"）
        verify(operationLogMapper).insert(any(OaOperationLog.class));
    }

    @Test
    void record_haveLog() {
        // ① 创建捕获器，指定要捕获的类型
        ArgumentCaptor<OaOperationLog> captor = ArgumentCaptor.forClass(OaOperationLog.class);

        // ② 调被测方法
        service.record("employee", "delete", "删除员工", true);

        // ③ 用 verify + captor.capture() 触发捕获，然后拿值
        verify(operationLogMapper).insert(captor.capture());
        OaOperationLog logged = captor.getValue();      // ← 拿到 insert 传进去的那个对象

        // ④ 检查对象字段
        assertEquals("employee", logged.getModule());
        assertEquals("delete", logged.getAction());
        assertEquals("删除员工", logged.getDetail());
        System.out.println("captured module = " + captor.getValue().getModule());
    }
}