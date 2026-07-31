# OA 办公系统 — 开发规划 (CLAUDE.md)

> 这是面试用 OA 系统的完整规划文档。开发时将此文件作为项目的 CLAUDE.md，AI 助手可据此理解项目全貌。

---

## 1. 项目概述

**OA 办公系统** — 面试展示项目，演示 Spring Cloud 微服务 + RBAC 权限模型。

| 属性 | 值 |
|------|-----|
| 语言 | Java 17 + JavaScript (Vue 3) |
| 构建 | Maven (多模块) + Vite |
| 数据库 | MySQL 8 (oa_platform) + Redis 7 |
| 服务数 | 4 个模块 (1 common + 1 gateway + 2 services) |

---

## 2. 服务架构

```
浏览器 (Vue 3 + Element Plus)
  │  Vite proxy: /api → localhost:8080
  ▼
oa-gateway  (8080, Spring Cloud Gateway)
  │  JWT 解析 → role→permission 映射 → 转发 Header (X-User-Id, X-Employee-Id, X-User-Roles, X-User-Permissions)
  │  Nacos 服务发现 + lb:// 负载均衡
  ├── Path=/api/auth/**, /api/employees/**, /api/departments/**, /api/roles/**, /api/menus/**
  │    → oa-system-service (8081)
  └── Path=/api/attendance/**, /api/leaves/**, /api/notifications/**, /api/dashboard/**
       → oa-business-service (8082)
            │  OpenFeign → oa-system-service (查员工/部门数据)
            │  直接 JDBC → attendance_record, leave_request, notification, notification_user
            ▼
oa-common (共享 JAR)
  Result.java, JwtUtil.java, @RequirePermission, GlobalExceptionHandler
```

**跨服务数据流：**
```
oa-business-service                     oa-system-service
  DashboardServiceImpl                    EmployeeController(内部)
    employeeFeignClient.getCount()  ──→    GET /api/internal/employees/count
    departmentFeignClient.listAll() ──→    GET /api/internal/departments
  LeaveServiceImpl
    employeeFeignClient.getById(id) ──→    GET /api/internal/employees/{id}
    departmentFeignClient.getById(id)──→    GET /api/internal/departments/{id}
```

---

## 3. 统一异常处理

### 3.1 异常类体系

```
RuntimeException
├── BusinessException          ← 业务异常 (HTTP 200, code=0)
│   msg: 用户可见的错误信息
│
└── PermissionDeniedException  ← 权限异常 (HTTP 403)
    msg: "无访问权限"
```

### 3.2 各异常对应场景

| 异常 | HTTP | 响应格式 | 场景 |
|------|------|---------|------|
| `BusinessException` | 200 | `{code:0, msg:"..."}` | "用户名已存在"、"今日已签到"、"该角色有关联用户无法删除" |
| `PermissionDeniedException` | 403 | `{code:0, msg:"..."}` | @RequirePermission AOP 拦截、部门主管校验失败 |
| Spring Security 401 | 401 | `{code:0, msg:"..."}` | Token 过期/无效/缺失 (由 RestAuthenticationEntryPoint 处理) |
| `Exception` (其他) | 500 | `{code:0, msg:"服务器内部错误"}` | 未预期异常，日志记录详细 stacktrace |

### 3.3 代码 (oa-common 模块)

```java
// BusinessException.java
package com.example.oa.common.exception;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {
    private final String msg;

    public BusinessException(String msg) {
        super(msg);
        this.msg = msg;
    }
}
```

```java
// PermissionDeniedException.java
package com.example.oa.common.exception;

public class PermissionDeniedException extends RuntimeException {

    public PermissionDeniedException() {
        super("无访问权限");
    }

    public PermissionDeniedException(String msg) {
        super(msg);
    }
}
```

```java
// GlobalExceptionHandler.java
package com.example.oa.common.exception;

import com.example.oa.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusiness(BusinessException e) {
        log.warn("业务异常: {}", e.getMsg());
        return Result.error(e.getMsg());
    }

    @ExceptionHandler(PermissionDeniedException.class)
    public ResponseEntity<Result<Void>> handlePermission(PermissionDeniedException e) {
        log.warn("权限不足: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error(e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknown(Exception e) {
        log.error("系统异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("服务器内部错误"));
    }
}
```

### 3.4 使用示例

```java
// Service 层 — 业务校验抛 BusinessException
if (existingUser != null) {
    throw new BusinessException("用户名已存在");
}
if (todayRecord != null) {
    throw new BusinessException("今日已签到");
}
if (roleUserCount > 0) {
    throw new BusinessException("该角色下有关联用户，无法删除");
}

// AOP 切面 — 权限不足抛 PermissionDeniedException
if (!permissions.contains(requiredPermission)) {
    throw new PermissionDeniedException("缺少权限: " + requiredPermission);
}

// 审批时校验主管身份
if (!currentEmployeeId.equals(department.getManagerId())) {
    throw new PermissionDeniedException("只有部门主管可以审批");
}
```

### 3.5 前后端对应

| 后端抛出 | HTTP | 前端收到 | 前端处理 |
|---------|------|---------|---------|
| `BusinessException("xxx")` | 200 | `{code:0, msg:"xxx"}` | `ElMessage.error(result.msg)` |
| `PermissionDeniedException()` | 403 | `{code:0, msg:"..."}` | 提示"无操作权限" |
| `Exception(...)` | 500 | `{code:0, msg:"服务器内部错误"}` | 提示"系统繁忙，请稍后重试" |
| Token 过期 (Spring Security) | 401 | `{code:0, msg:"..."}` | Axios 拦截器自动 refresh，失败则跳登录 |

---

## 4. 数据流关键路径

### 3.1 登录

```
前端 POST /api/auth/login {username, password}
  → Gateway (白名单, 直接放行)
  → AuthController.login()
  → AuthServiceImpl.login():
      1. UserMapper.selectOne(username)
      2. 检查 lockoutUntil (≥5次失败? 锁定5分钟)
      3. BCryptPasswordEncoder.matches(password, hash)
      4. 失败: failedLoginCount++, 满5次设lockoutUntil
      5. 成功: 查角色 → 拼 JWT（只放 Roles，不放 Permissions）:
         {
           UserId: "uuid",
           EmployeeId: "employee-uuid",    ← 查 sys_employee WHERE user_id=?
           Roles: ["admin"],
           exp: now+30min
         }
         → Gateway 解析 JWT 后用 role→permission 映射表查出权限，转发 Header 给下游
      6. RefreshTokenService.createAndSaveRefreshToken()
      7. 返回 { accessToken, user: { userCode, username, displayName, roles, permissions } }
      8. Set-Cookie: refresh_token (HttpOnly)
```

### 3.1.1 账号创建策略

**不开放公开注册。** 账号由 Admin/HR 通过 `POST /api/employees` 一站式创建（sys_user + sys_employee + sys_user_role），
员工通过线下方式获取账号密码后登录。预置种子数据中有一个 admin 账号确保初始可用。

- 员工创建 `POST /api/employees` — 一站式：建账号 + 建档案 + 赋角色
- 离职处理 → 软删除 sys_employee (status=0)，同时禁用 sys_user (is_active=0)

### 3.1.2 员工创建策略

**不开放公开注册，由 HR/Admin 后台创建。** 最小信息录入：

```
HR 填写: employeeNo(工号), realName, departmentId, roleIds, position(可选), hireDate(可选)
系统自动: username = employeeNo（工号即登录名）
          password = 默认密码（首次登录强制修改）
          userCode = 自增编号
          displayName = realName（初始同真实姓名，员工可自行修改）
```

事务写入三张表：`sys_user` + `sys_employee` + `sys_user_role`

### 3.1.3 员工字段权限分级

| 字段 | HR 可改 | 员工自助 | 说明 |
|------|---------|---------|------|
| employeeNo | ✅ | ❌ | 工号不可自助修改 |
| realName | ✅ | ❌ | 真实姓名，需HR操作 |
| gender | ✅ | ❌ | 不可自助修改 |
| departmentId | ✅ | ❌ | 部门调动需HR操作 |
| position | ✅ | ❌ | 岗位调整需HR操作 |
| displayName | ✅ | ✅ | 员工可改显示名 |
| phone | ✅ | ✅ | 员工可自助更新 |
| email | ✅ | ✅ | 员工可自助更新 |
| avatar | ✅ | ✅ | 员工可自助更新 |
| password | ❌ | ✅ | 仅本人可修改 |

> 受限字段的修改将来可通过「申请→审批」流程自助提交（Phase 4 扩展）。

### 3.1.4 根部门设计

部门采用树形结构（`sys_department.parent_id` 自引用），预置一个根部门"公司"作为所有子部门的顶层节点：

```
公司 (根部门, manager=老板/admin)
├── 技术部 (manager=技术主管)
├── 销售部 (manager=销售主管)
├── 人事部 (manager=HR 主管)
└── 财务部 (manager=财务主管)
```

- 根部门的 manager 为老板/admin，能查看全公司数据
- 部门主管只能审批本部门请假（业务层按 `department_id` 过滤）
- HR 角色天然跨部门，不受部门限制
- 小公司场景：只建根部门，所有人挂上去即可，代码无需改动

### 3.2 鉴权请求（登录后所有 API）

```
前端 Axios interceptor: Authorization: Bearer <accessToken>
  → Gateway JwtAuthGlobalFilter:
      1. 检查白名单 (/api/auth/login, /api/auth/refresh)
      2. JwtUtil.parseToken(token) → 校验签名+过期
      3. 提取 claims → 获取 Roles 列表
      4. 查 role→permission 映射表（Gateway 启动时从 DB 加载并缓存），
         将 Roles 展开为 Permissions 列表
      5. 写 Header 转发到下游:
         X-User-Id: <uuid>
         X-Employee-Id: <uuid>
         X-User-Roles: admin,hr
         X-User-Permissions: employee:list,employee:create,...
  → oa-system-service / oa-business-service:
      6. Filter 读取 Header → 存入 SecurityContext
      7. Controller 方法上的 @RequirePermission AOP:
         - 从 SecurityContext 取 permissions
         - 检查是否包含所需权限
         - 无权限 → 抛异常 → GlobalExceptionHandler → 403
```

### 3.3 签到

```
前端 POST /api/attendance/check-in
  → Gateway (鉴权, 转发 X-Employee-Id)
  → AttendanceController.checkIn()
  → AttendanceServiceImpl.checkIn():
      1. 从 Header 取 employeeId (X-Employee-Id)
      2. check_in_date = today
      3. SELECT WHERE employee_id=? AND check_in_date=? (唯一约束)
      4. 已存在 → 返回 "今日已签到"
      5. check_in_time = now();
         check_in_type = now() < 09:00 ? "normal" : "late"
      6. INSERT → 返回成功
```

### 3.4 请假审批

```
员工提交:
  POST /api/leaves { leaveType, startDate, endDate, reason }
  → LeaveController.apply():
      1. 从 Header 取 employeeId
      2. 通过 Feign 查 employee 获取 departmentId
      3. INSERT leave_request (status=pending, departmentId)

主管审批:
  GET /api/leaves/pending
  → LeaveController.pendingList():
      1. 从 Header 取 employeeId
      2. 通过 Feign 查 employee 获取 departmentId
      3. SELECT WHERE department_id=? AND status='pending'

  PUT /api/leaves/{id}/approve { approved: true/false, comment }
  → LeaveController.approve():
      1. 从 Header 取 employeeId (审批人)
      2. SELECT leave_request WHERE id=? AND status='pending'
      3. 通过 Feign 查 department.manager_id
      4. 校验 审批人 == department.manager_id
      5. UPDATE status='approved'/'rejected', approver_id, approve_time
```

### 3.5 通知公告（懒创建模式）

```
发布通知:
  POST /api/notifications { title, content, type }
  → 只 INSERT 到 notification 表
  → 不批量创建 notification_user（避免跨服务查用户列表）

用户查看通知:
  GET /api/notifications
  → SELECT * FROM notification WHERE status=1 ORDER BY publish_time DESC
  
未读数量:
  GET /api/notifications/unread-count
  → SELECT COUNT(*) FROM (
      SELECT n.id FROM notification n
      WHERE n.status=1
      AND NOT EXISTS (
        SELECT 1 FROM notification_user nu
        WHERE nu.notification_id=n.id AND nu.user_id=? AND nu.is_read=1
      )
    )

标记已读:
  PUT /api/notifications/{id}/read
  → INSERT INTO notification_user (notification_id, user_id, is_read=1)
    ON DUPLICATE KEY UPDATE is_read=1, read_at=NOW()
```

### 3.6 动态菜单

```
登录后:
  GET /api/auth/menus
  → AuthController.getMenus():
      1. 从 SecurityContext 取 userId
      2. SELECT role_id FROM sys_user_role WHERE user_id=?
      3. SELECT menu_id FROM sys_role_menu WHERE role_id IN (...)
      4. SELECT * FROM sys_menu WHERE id IN (...)
         AND type != 'button' AND visible=1 AND status=1
         ORDER BY sort_order
      5. 递归构建菜单树 (parent_id 自引用)
      6. 返回 [{id, name, path, component, icon, children:[...]}]

前端:
  Layout.vue → 从 Pinia userStore.menus 渲染 el-menu
  路由守卫 → 根据 menus 判断目标路径是否在权限内
  v-permission 指令 → 根据 userStore.permissions 控制按钮显隐
```

---

## 5. 数据库表（12 张）

### 系统服务表 (oa-system-service)

| 表 | 用途 | 来源 |
|----|------|------|
| sys_user | 登录账号 | 从 snake users 迁移 |
| sys_refresh_token | Refresh Token 轮转 | 从 snake 迁移 |
| sys_department | 部门（树形） | 新增 |
| sys_employee | 员工档案 | 新增 |
| sys_role | 角色 | 新增 (RBAC) |
| sys_user_role | 用户-角色关联 | 新增 |
| sys_menu | 菜单/权限（树形） | 新增 (type: directory/menu/button) |
| sys_role_menu | 角色-菜单关联 | 新增 |

### 业务服务表 (oa-business-service)

| 表 | 用途 |
|----|------|
| attendance_record | 考勤签到 (employee_id, check_in_date UNIQUE) |
| leave_request | 请假申请 (status: pending/approved/rejected) |
| notification | 通知公告 |
| notification_user | 已读追踪 (懒创建) |

---

## 6. JWT Claims 结构

```json
{
  "UserId": "user-uuid",
  "EmployeeId": "employee-uuid",
  "Roles": ["admin"],
  "iat": 1234567890,
  "exp": 1234571490
}
```

> **设计决策：JWT 不放 Permissions。** Permissions 列表可能很长（admin 有 24 个权限标识），
> 会让 JWT 体积膨胀。改为 Gateway 维护 role→permission 映射表（应用启动时从 DB 加载到
> ConcurrentHashMap，角色/权限变更时刷新），解析 JWT 后根据 Roles 查出 Permissions 再转发
> Header 给下游。这样 JWT 更短，且权限逻辑集中在 Gateway 一处。
>
> EmployeeId 可能为 null（超级管理员可能没有员工档案）。业务服务需处理此情况。

---

## 7. 预置角色与权限

| 角色 | code | 权限范围 |
|------|------|---------|
| 超级管理员 | admin | 全部权限 |
| 人事专员 | hr | employee:* + department:list + attendance:list + notification:publish |
| 部门主管 | manager | department:list + attendance:list + leave:approve + notification:list |
| 普通员工 | employee | attendance:checkin + leave:apply + leave:list + notification:list + dashboard:view |

---

## 8. 项目目录结构

```
oa-platform/
├── pom.xml                     # Parent POM
├── oa-common/                  # 共享库
├── oa-gateway/                 # Gateway (8080)
├── oa-system-service/          # 系统服务 (8081)
├── oa-business-service/        # 业务服务 (8082)
├── oa-frontend/                # Vue 3 前端
└── docker-compose.yml
```

---

## 9. 关键技术决策

1. **为什么 2 个业务服务？** 1 个无法演示 OpenFeign，3+ 个过于碎片化。2 个刚好展示跨服务调用。

2. **为什么共享数据库？** 面试项目，单 MySQL 避免分布式事务。表前缀（sys_ vs 无）保持逻辑隔离。面试时可以说"生产环境各服务独立数据库"。

3. **为什么 Gateway 统一鉴权？** 避免每个服务重复 JWT 解析。Gateway 解析一次 → Header 转发 → 下游服务只需读 Header。

4. **为什么通知用懒创建？** 发布通知时不批量创建 notification_user（需要跨服务查全部用户）。用户查看时懒创建记录，更简洁。

5. **EmployeeId 在 JWT 中？** business-service 需要知道当前用户的 employee_id（用于签到、请假）。放在 JWT 中避免每次请求额外 Feign 调用。

---

## 10. 从 snake 项目迁移清单

| snake 源 | OA 目标 | 关键改动 |
|----------|---------|---------|
| Result.java | oa-common | 改 package |
| JwtUtil.java | oa-common | -Permissions claims，Gateway 负责 role→permission 映射 |
| TokenUtil.java | oa-common | 改 package |
| JwtAuthFilter.java | oa-gateway JwtAuthGlobalFilter | OncePerRequestFilter→GlobalFilter |
| SecurityConfig.java | oa-system-service | 改白名单 |
| CorsConfig.java | oa-gateway | 改 package |
| UserServiceImpl.java | oa-system-service AuthServiceImpl | +查角色权限 |
| RefreshTokenServiceImpl.java | oa-system-service | 改 package |
| User.java | oa-system-service SysUser | 表名 users→sys_user |
| RefreshToken.java | oa-system-service SysRefreshToken | 表名 refresh_tokens→sys_refresh_token |
| 前端 router/index.js | oa-frontend | +动态路由 |
| 前端 http.js | oa-frontend request.js | fetch→axios |
| 前端 Login.vue | oa-frontend | 换 Element Plus |
