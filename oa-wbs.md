# OA 办公系统 — WBS 工作分解结构

> 单人开发，预估 16-21 天。按 Phase 顺序执行，每个 Phase 结束时项目可演示。

---

## Phase 1: 基础设施搭建 (2-3 天)

| # | 任务 | 产出物 | 验收标准 |
|---|------|--------|---------|
| 1.1 | 创建 Maven 父项目 | `oa-platform/pom.xml` | 定义 dependencyManagement: Spring Boot 3.5, Spring Cloud Alibaba 2023.x, MyBatis-Plus 3.5.16 |
| 1.2 | 创建 oa-common 模块 | Result, JwtUtil, TokenUtil, @RequirePermission, GlobalExceptionHandler | 从 snake 迁移，mvn compile 通过 |
| 1.3 | Docker Compose 开发环境 | `docker-compose.yml` | `docker-compose up` 启动 MySQL 8, Redis 7, Nacos 2.x |
| 1.4 | 验证 Nacos | 最小 Spring Boot app | `localhost:8848/nacos` 可见注册的服务 |
| 1.5 | 建库建表 | 12 张表 SQL + 预置数据 | 执行 SQL 后在 MySQL 中确认表结构和初始数据 |

**Phase 1 里程碑：基础设施就绪，可以开始写业务代码。**

---

## Phase 2: oa-system-service 系统服务 (4-5 天)

| # | 任务 | 关键类/文件 | 验收标准 |
|---|------|-----------|---------|
| 2.1 | 脚手架搭建 | SystemServiceApplication, pom.xml, application.yml | 启动成功，Nacos 可见 |
| 2.2 | MyBatis-Plus 配置 | MybatisPlusConfig, 8 个 Entity, 8 个 Mapper | 查询 sys_user 表能返回数据 |
| 2.3 | 认证 — 登录 | AuthController.login, AuthServiceImpl.login | POST /api/auth/login 返回 accessToken + Set-Cookie |
| 2.4 | 认证 — Token 刷新 | AuthController.refresh | Cookie 中的旧 token → 新 token (轮转) |
| 2.5 | 认证 — 登出 | AuthController.logout | 清除 Cookie + DB revoked |
| 2.6 | JWT 增强 | AuthServiceImpl.login | JWT 含 EmployeeId, Roles, Permissions |
| 2.7 | 动态菜单接口 | AuthController.getMenus | 按角色返回菜单树，只有 visible=1 且 type≠button |
| 2.8 | Spring Security | SecurityConfig, JwtAuthFilter | 白名单通过，其他路径需 token |
| 2.9 | 员工 CRUD（HR 一站式创建） | EmployeeController, EmployeeService, EmployeeMapper | HR 最小信息录入(工号即用户名、默认密码)、分页列表(联表部门名称)、Admin编辑(可改受限字段)、离职处理(软删除+禁用账号) |
| 2.10 | 部门 CRUD | DepartmentController, DepartmentService | 全量树查询、新增、编辑、软删除 |
| 2.11 | 角色管理 | RoleController, RoleService | 角色 CRUD + 分配菜单(传 menuIds) + 分配用户(传 userIds) |
| 2.12 | 菜单管理 | MenuController, MenuService | 菜单 CRUD + 树形展示 |
| 2.13 | @RequirePermission AOP | PermissionAspect | 无权限时返回 403 |
| 2.14 | 内部 Feign 端点 | InternalController | `/api/internal/employees/**` 供 business-service 调用 |
| 2.15 | 个人中心（员工自助修改） | ProfileController | 查看个人信息、修改可自助字段(displayName/phone/email/avatar)、修改密码；受限字段(realName/employeeNo/gender)不可自助改 |

**Phase 2 里程碑：system-service 全部 API 可通过 Postman 测试。**

---

## Phase 3: oa-gateway 网关 (1 天)

| # | 任务 | 关键类/文件 | 验收标准 |
|---|------|-----------|---------|
| 3.1 | 脚手架 | GatewayApplication, pom.xml, application.yml | 启动成功，Nacos 可见 |
| 3.2 | 路由配置 | application.yml | Path 前缀正确路由到对应 service |
| 3.3 | JWT GlobalFilter | JwtAuthGlobalFilter | 解析 JWT → role→permission 映射 → 写 Header |
| 3.4 | 白名单 | AuthWhiteList | /api/auth/login, /api/auth/refresh 跳过鉴权 |
| 3.5 | CORS 配置 | CorsConfig | 前端跨域请求正常 |
| 3.6 | 端到端测试 | — | 通过 gateway 的 8080 端口访问 system-service 全部 API |

**Phase 3 里程碑：前端可以通过 `localhost:8080/api/...` 访问所有后端服务。**

---

## Phase 4: oa-business-service 业务服务 (3-4 天)

| # | 任务 | 关键类/文件 | 验收标准 |
|---|------|-----------|---------|
| 4.1 | 脚手架 + Feign | BusinessServiceApplication (@EnableFeignClients) | 启动成功，Nacos 可见 |
| 4.2 | Header 过滤器 | UserContextFilter | 从 Header 读取 X-User-Id, X-Employee-Id 存入 ThreadLocal |
| 4.3 | 签到接口 | AttendanceController.checkIn | 09:00 前 normal，之后 late，重复签到提示"已签到" |
| 4.4 | 今日签到状态 | AttendanceController.today | 返回已签到/未签到 |
| 4.5 | 考勤记录查询 | AttendanceController.records | 按月 + 分页查询 |
| 4.6 | 请假申请 | LeaveController.apply | 提交请假，自动设 departmentId (通过 Feign 查) |
| 4.7 | 我的请假 | LeaveController.myList | 分页 + 按状态筛选 |
| 4.8 | 待审批列表 | LeaveController.pendingList | 查同部门 + pending 状态的请假 |
| 4.9 | 审批操作 | LeaveController.approve | 校验当前用户 == department.manager_id → 通过/拒绝 |
| 4.10 | EmployeeFeignClient | Feign 接口 | 验证能调到 system-service |
| 4.11 | DepartmentFeignClient | Feign 接口 | 验证能调到 system-service |
| 4.12 | 发布通知 | NotificationController.publish | INSERT notification |
| 4.13 | 通知列表 | NotificationController.list | 分页查询 |
| 4.14 | 未读数量 | NotificationController.unreadCount | NOT EXISTS 统计 |
| 4.15 | 标记已读 | NotificationController.markRead | INSERT ON DUPLICATE KEY UPDATE |
| 4.16 | 数据看板 | DashboardController.summary | 员工数(Feign)、部门数(Feign)、今日考勤(本地)、待审批数(本地) |

**Phase 4 里程碑：全部业务 API 可通过 gateway 访问，Feign 跨服务调用正常工作。**

---

## Phase 5: oa-frontend 前端 (5-6 天)

| # | 任务 | 关键文件 | 验收标准 |
|---|------|---------|---------|
| 5.1 | 项目脚手架 | Vite + Element Plus + ECharts + Pinia + Axios + Vue Router | `npm run dev` 成功 |
| 5.2 | Axios 封装 | utils/request.js | 请求拦截(加 token) + 响应拦截(401 自动 refresh) |
| 5.3 | Pinia userStore | stores/user.js | token, userInfo, roles, permissions, menus 全局状态 |
| 5.4 | v-permission 指令 | directives/permission.js | 无权限时移除 DOM |
| 5.5 | 路由守卫 | router/index.js | 三层检查: public→token有效→refresh |
| 5.6 | 登录页 | views/Login.vue | Element Plus 表单 + 错误提示 + 登录后跳转 |
| 5.7 | 个人中心 | views/profile/Profile.vue | 查看/编辑个人信息、修改密码 |
| 5.8 | 布局框架 | views/Layout.vue | el-container: 动态侧边栏(从 menus 渲染) + 顶栏 + 内容区 |
| 5.9 | 员工管理 | views/employee/*.vue | el-table 分页+搜索 + el-dialog 新增/编辑 + v-permission 按钮 |
| 5.10 | 部门管理 | views/department/DepartmentTree.vue | el-tree CRUD |
| 5.11 | 角色管理 | views/system/RoleList.vue | 角色表格 + 分配菜单(el-tree 勾选) + 分配用户 |
| 5.12 | 菜单管理 | views/system/MenuList.vue | 树形表格 + CRUD |
| 5.13 | 签到页 | views/attendance/CheckIn.vue + Records.vue | 签到按钮 + 今日状态 + 历史记录 |
| 5.14 | 请假页 | views/leave/*.vue | 申请表单 + 我的请假 + 审批操作 |
| 5.15 | 通知页 | views/notification/*.vue | 列表(未读高亮) + 发布表单 |
| 5.16 | 看板页 | views/dashboard/Dashboard.vue | ECharts: 统计卡片 + 考勤率饼图 + 月度趋势折线图 |
| 5.17 | 个人中心 | views/profile/UserProfile.vue | 改密码 |

**Phase 5 里程碑：前端全部页面可交互，不同角色登录后侧边栏和按钮显隐正确。**

---

## Phase 6: 集成测试与收尾 (1-2 天)

| # | 任务 | 验收标准 |
|---|------|---------|
| 6.1 | RBAC 全流程 | 创建角色→分配菜单→分配用户→用户登录→菜单正确→按钮按权限显隐 |
| 6.2 | 业务全流程 | 登录→建部门→加员工(分配角色)→签到→请假→主管审批→发布通知→看看板 |
| 6.3 | 鉴权验证 | 未登录访问 → 跳转登录；token过期 → 自动refresh → 继续请求 |
| 6.4 | 无权限验证 | 普通员工访问 /api/roles → 403；删除按钮不显示 |
| 6.5 | Feign 验证 | 看板返回正确的员工数（来自 system-service） |
| 6.6 | UI 打磨 | loading 状态、空数据提示、错误提示、表单校验 |

---

## 总时间线

```
Phase 1  ████░░░░░░░░░░░░░░░░  2-3天  基础设施
Phase 2  ░░░░████████░░░░░░░░  4-5天  系统服务 (最关键)
Phase 3  ░░░░░░░░░░░░██░░░░░░  1天    网关
Phase 4  ░░░░░░░░░░░░░░████░░  3-4天  业务服务
Phase 5  ░░░░░░░░░░░░░░░░░░██  5-6天  前端
Phase 6  ░░░░░░░░░░░░░░░░░░░░  1-2天  测试
         ─────────────────────  ─────
         合计                  16-21天
```
