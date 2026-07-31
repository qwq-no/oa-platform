# OA 办公系统 — API 接口文档

> Base URL: `http://localhost:8080` (通过 Gateway)
> 统一响应格式: `{ "code": 1, "msg": "success", "data": {...} }`
> - code=1: 成功
> - code=0: 业务错误（如"用户名已存在"）
> - HTTP 401: 未认证（token 过期或无效）
> - HTTP 403: 无权限

---

## 1. 认证模块 `* /api/auth/*`

### POST /api/auth/login — 登录

```
Auth: 无 (白名单)
Body: { "username": "admin", "password": "123456" }

Response 200:
{
  "code": 1,
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "user": {
      "userCode": 100001,
      "username": "admin",
      "displayName": "系统管理员",
      "roles": ["admin"],
      "permissions": ["employee:list", "employee:create", ...]
    }
  }
}
Set-Cookie: refresh_token=<plain>; HttpOnly; SameSite=Lax; Max-Age=2592000

Response 失败:
{ "code": 0, "msg": "用户名或密码错误" }
{ "code": 0, "msg": "输入次数太多，请稍后再输入" }   ← 锁定中
```

### POST /api/auth/refresh — 刷新 Token

```
Auth: 无 (通过 Cookie 中的 refresh_token 认证)
Body: 无 (Cookie 自动携带)

Response 200:
{
  "code": 1,
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "user": { "userCode": 100001, "username": "admin", ... }
  }
}
Set-Cookie: refresh_token=<new_plain>; ...   ← 旧 token 已撤销

Response 401: (refresh token 过期或被撤销)
{ "code": 0, "msg": "请重新登录" }
```

### POST /api/auth/logout — 登出

```
Auth: 是
Body: 无

Response 200:
{ "code": 1, "data": null }
Set-Cookie: refresh_token=; Max-Age=0   ← 清除 Cookie
```

### GET /api/auth/menus — 当前用户菜单树

```
Auth: 是

Response 200:
{
  "code": 1,
  "data": [
    {
      "id": "m1",
      "name": "员工管理",
      "type": "directory",
      "path": "/employee",
      "icon": "el-icon-user",
      "children": [
        {
          "id": "m11",
          "name": "员工列表",
          "type": "menu",
          "path": "/employee/list",
          "component": "employee/EmployeeList",
          "icon": null,
          "children": []
        }
      ]
    },
    { "id": "m7", "name": "数据看板", "type": "directory", ... }
  ]
}
```

---

## 2. 员工管理 `* /api/employees/*`

### GET /api/employees — 分页列表

```
Auth: 是
Permission: employee:list
Query: ?page=1&size=10&keyword=张三&departmentId=xxx

Response 200:
{
  "code": 1,
  "data": {
    "records": [
      {
        "id": "emp-uuid",
        "userId": "user-uuid",
        "userCode": 100001,
        "username": "zhangsan",
        "displayName": "张三",
        "realName": "张三",
        "employeeNo": "EMP001",
        "departmentId": "dept-uuid",
        "departmentName": "技术部",
        "gender": 1,
        "phone": "13800138000",
        "email": "z@example.com",
        "hireDate": "2024-01-15",
        "position": "Java 开发工程师",
        "status": 1,
        "roles": ["employee"],
        "createdAt": "2024-01-15 09:00:00"
      }
    ],
    "total": 100,
    "page": 1,
    "size": 10
  }
}
```

### GET /api/employees/{id} — 详情

```
Auth: 是
Permission: employee:list

Response 200:
{ "code": 1, "data": { <同上单条> } }
```

### POST /api/employees — 新增员工（HR 一站式创建）

```
Auth: 是
Permission: employee:create
说明: HR/Admin 创建员工，最小信息录入。
      登录用户名自动取 employeeNo（工号即登录名）。
      密码自动设为默认值（首次登录强制修改）。
      同时创建 sys_user + sys_employee + sys_user_role，三表事务写入。

Body: {
  "employeeNo": "EMP010",           // 必填，同时作为登录用户名
  "realName": "李四",                // 必填
  "departmentId": "dept-uuid",      // 必填
  "roleIds": ["role-employee-uuid"], // 必填
  "gender": 1,                      // 可选
  "phone": "13900139000",           // 可选
  "email": "lisi@example.com",      // 可选
  "hireDate": "2024-06-01",         // 可选
  "position": "前端工程师"            // 可选
}

Response 200:
{ "code": 1, "data": { "userId": "user-uuid", "employeeId": "emp-uuid" } }

Response 失败:
{ "code": 0, "msg": "工号已存在" }
```

### PUT /api/employees/{id} — 更新（Admin/HR 编辑）

```
Auth: 是
Permission: employee:update
说明: 可修改员工档案中的受限字段（realName, employeeNo, departmentId, position 等）。
      员工自助修改个人信息请使用 PUT /api/profile。

Body: {
  "realName": "李四",
  "departmentId": "dept-uuid",
  "position": "高级前端工程师",
  "status": 1
}

Response 200:
{ "code": 1, "data": null }
```

### DELETE /api/employees/{id} — 离职处理

```
Auth: 是
Permission: employee:delete
说明: 软删除员工档案(sys_employee.status=0)，同时禁用登录账号(sys_user.is_active=0)。

Response 200:
{ "code": 1, "data": null }
```

---

## 3. 个人中心 `* /api/profile/*`

> 员工自助修改个人信息。受限字段（realName, employeeNo, gender 等）不可自助修改，需联系 HR。

### GET /api/profile — 查看个人信息

```
Auth: 是

Response 200:
{
  "code": 1,
  "data": {
    "username": "EMP010",
    "displayName": "李四",
    "realName": "李四",
    "employeeNo": "EMP010",
    "departmentName": "技术部",
    "position": "前端工程师",
    "phone": "13900139000",
    "email": "lisi@example.com",
    "gender": 1,
    "hireDate": "2024-06-01",
    "roles": ["employee"]
  }
}
```

### PUT /api/profile — 修改个人信息

```
Auth: 是
说明: 员工自助修改，仅限以下字段。受限字段(realName, employeeNo, department 等)不可通过此接口修改。

Body: {
  "displayName": "李四",
  "phone": "13900139000",
  "email": "lisi@example.com",
  "avatar": "https://..."
}

Response 200:
{ "code": 1, "data": null }
```

### PUT /api/profile/password — 修改密码

```
Auth: 是
Body: { "oldPassword": "123456", "newPassword": "newpass" }

Response 200:
{ "code": 1, "data": null }

Response 失败:
{ "code": 0, "msg": "原密码错误" }
```

---

## 4. 部门管理 `* /api/departments/*`

### GET /api/departments — 部门树

```
Auth: 是
Permission: department:list

Response 200:
{
  "code": 1,
  "data": [
    {
      "id": "dept-1",
      "name": "总公司",
      "parentId": null,
      "sortOrder": 1,
      "managerId": "emp-uuid",
      "managerName": "张三",
      "status": 1,
      "children": [
        {
          "id": "dept-2",
          "name": "技术部",
          "parentId": "dept-1",
          "managerId": "emp-uuid-2",
          "managerName": "李四",
          "children": []
        }
      ]
    }
  ]
}
```

### GET /api/departments/{id} — 详情

```
Auth: 是
Permission: department:list
Response: { "code": 1, "data": { <单条部门> } }
```

### POST /api/departments — 新增

```
Auth: 是
Permission: department:create
Body: { "name": "测试部", "parentId": "dept-1", "sortOrder": 3, "managerId": "emp-uuid" }

Response 200:
{ "code": 1, "data": { "id": "new-uuid" } }
```

### PUT /api/departments/{id} — 更新

```
Auth: 是
Permission: department:update
```

### DELETE /api/departments/{id} — 软删除

```
Auth: 是
Permission: department:delete
```

---

## 5. 角色管理 `* /api/roles/*`

### GET /api/roles — 角色列表

```
Auth: 是
Permission: role:list

Response 200:
{
  "code": 1,
  "data": [
    {
      "id": "r1",
      "code": "admin",
      "name": "超级管理员",
      "description": "全部权限",
      "status": 1,
      "userCount": 3,
      "createdAt": "2024-01-01 00:00:00"
    }
  ]
}
```

### GET /api/roles/{id} — 角色详情（含关联菜单ID列表）

```
Auth: 是
Permission: role:list

Response 200:
{
  "code": 1,
  "data": {
    "id": "r1",
    "code": "admin",
    "name": "超级管理员",
    "description": "全部权限",
    "menuIds": ["m1","m11","m2","m21","b1","b2","b3",...]
  }
}
```

### POST /api/roles — 新增角色

```
Auth: 是
Permission: role:create
Body: { "code": "viewer", "name": "访客", "description": "只读", "menuIds": ["m1","m11","m7","m71"] }

Response 200:
{ "code": 1, "data": { "id": "new-uuid" } }
```

### PUT /api/roles/{id} — 更新角色

```
Auth: 是
Permission: role:update
Body: { "name": "访客(已改名)", "menuIds": ["m1","m11"] }
```

### DELETE /api/roles/{id} — 删除角色

```
Auth: 是
Permission: role:delete

Response 失败:
{ "code": 0, "msg": "该角色下有关联用户，无法删除" }
```

### PUT /api/roles/{id}/users — 分配用户

```
Auth: 是
Permission: role:assign
Body: { "userIds": ["u1", "u2", "u3"] }

Response 200:
{ "code": 1, "data": null }
```

---

## 6. 菜单管理 `* /api/menus/*`

### GET /api/menus — 全部菜单树（管理员用）

```
Auth: 是
Permission: menu:list

Response 200:
{
  "code": 1,
  "data": [
    {
      "id": "m1",
      "name": "员工管理",
      "type": "directory",
      "parentId": null,
      "path": "/employee",
      "component": null,
      "icon": "el-icon-user",
      "permission": null,
      "sortOrder": 1,
      "visible": 1,
      "children": [
        {
          "id": "m11",
          "name": "员工列表",
          "type": "menu",
          "path": "/employee/list",
          "component": "employee/EmployeeList",
          "permission": "employee:list",
          "children": []
        },
        {
          "id": "b1",
          "name": "新增员工",
          "type": "button",
          "permission": "employee:create",
          "visible": 0,
          "children": []
        }
      ]
    }
  ]
}
```

### POST /api/menus — 新增菜单

```
Auth: 是
Permission: menu:create
Body: {
  "parentId": "m1",
  "name": "导出员工",
  "type": "button",
  "permission": "employee:export",
  "sortOrder": 4
}

Response 200:
{ "code": 1, "data": { "id": "new-uuid" } }
```

### PUT /api/menus/{id} — 更新菜单

```
Auth: 是
Permission: menu:update
```

### DELETE /api/menus/{id} — 删除菜单

```
Auth: 是
Permission: menu:delete

Response 失败:
{ "code": 0, "msg": "存在子菜单，无法删除" }
```

---

## 7. 考勤签到 `* /api/attendance/*`

### POST /api/attendance/check-in — 签到

```
Auth: 是
Permission: attendance:checkin
Body (可选): { "ip": "192.168.1.1", "location": "公司一楼", "remark": "上午" }

Response 200:
{
  "code": 1,
  "data": {
    "id": "uuid",
    "checkInDate": "2024-06-15",
    "checkInTime": "2024-06-15 08:55:00",
    "checkInType": "normal"
  }
}

Response 失败:
{ "code": 0, "msg": "今日已签到" }
```

### GET /api/attendance/today — 今日签到状态

```
Auth: 是
Permission: attendance:checkin

Response 200:
{ "code": 1, "data": { "checkedIn": true, "record": { ... } } }
或
{ "code": 1, "data": { "checkedIn": false, "record": null } }
```

### GET /api/attendance/records — 我的考勤记录

```
Auth: 是
Permission: attendance:list
Query: ?page=1&size=20&month=2024-06

Response 200:
{
  "code": 1,
  "data": {
    "records": [
      {
        "id": "uuid",
        "checkInDate": "2024-06-15",
        "checkInTime": "2024-06-15 08:55:00",
        "checkInType": "normal"
      },
      {
        "id": "uuid",
        "checkInDate": "2024-06-16",
        "checkInTime": "2024-06-16 09:15:00",
        "checkInType": "late"
      }
    ],
    "total": 22,
    "page": 1,
    "size": 20
  }
}
```

---

## 8. 请假管理 `* /api/leaves/*`

### POST /api/leaves — 申请请假

```
Auth: 是
Permission: leave:apply
Body: {
  "leaveType": "annual",
  "startDate": "2024-06-20",
  "endDate": "2024-06-22",
  "reason": "年假休息"
}

Response 200:
{
  "code": 1,
  "data": {
    "id": "uuid",
    "status": "pending",
    "durationDays": 3.0
  }
}

Response 失败:
{ "code": 0, "msg": "结束日期不能早于开始日期" }
```

### GET /api/leaves/my — 我的请假列表

```
Auth: 是
Permission: leave:list
Query: ?page=1&size=10&status=pending

Response 200:
{
  "code": 1,
  "data": {
    "records": [
      {
        "id": "uuid",
        "leaveType": "annual",
        "startDate": "2024-06-20",
        "endDate": "2024-06-22",
        "durationDays": 3.0,
        "reason": "年假休息",
        "status": "pending",
        "approverName": null,
        "approveTime": null,
        "approveComment": null,
        "createdAt": "2024-06-18 10:00:00"
      }
    ],
    "total": 1,
    "page": 1,
    "size": 10
  }
}
```

### GET /api/leaves/pending — 待审批列表（部门主管）

```
Auth: 是
Permission: leave:approve
Query: ?page=1&size=10

Response 200:
{
  "code": 1,
  "data": {
    "records": [
      {
        "id": "uuid",
        "employeeId": "emp-uuid",
        "employeeName": "王五",
        "departmentName": "技术部",
        "leaveType": "annual",
        "startDate": "2024-06-20",
        "endDate": "2024-06-22",
        "durationDays": 3.0,
        "reason": "年假休息",
        "status": "pending",
        "createdAt": "2024-06-18 10:00:00"
      }
    ],
    "total": 5,
    "page": 1,
    "size": 10
  }
}

注意: 仅返回当前用户所管理部门的请假申请。若当前用户不是任何部门的主管，返回空列表。
```

### PUT /api/leaves/{id}/approve — 审批

```
Auth: 是
Permission: leave:approve
Body: { "approved": true, "comment": "同意，注意交接工作" }

Response 200:
{ "code": 1, "data": null }

Response 失败:
{ "code": 0, "msg": "该申请已被处理" }
{ "code": 0, "msg": "只有部门主管可以审批" }
```

---

## 9. 通知公告 `* /api/notifications/*`

### POST /api/notifications — 发布通知

```
Auth: 是
Permission: notification:publish
Body: { "title": "端午节放假通知", "content": "<p>6月22日-24日放假三天</p>", "type": "notice" }

Response 200:
{ "code": 1, "data": { "id": "uuid" } }
```

### GET /api/notifications — 通知列表

```
Auth: 是
Permission: notification:list
Query: ?page=1&size=10

Response 200:
{
  "code": 1,
  "data": {
    "records": [
      {
        "id": "uuid",
        "title": "端午节放假通知",
        "content": "<p>6月22日-24日放假三天</p>",
        "type": "notice",
        "publisherName": "系统管理员",
        "publishTime": "2024-06-15 09:00:00",
        "isRead": false
      }
    ],
    "total": 50,
    "page": 1,
    "size": 10
  }
}
```

### GET /api/notifications/unread-count — 未读数量

```
Auth: 是
Permission: notification:list

Response 200:
{ "code": 1, "data": { "count": 5 } }
```

### PUT /api/notifications/{id}/read — 标记已读

```
Auth: 是
Permission: notification:list

Response 200:
{ "code": 1, "data": null }
```

---

## 10. 数据看板 `GET /api/dashboard/*`

### GET /api/dashboard/summary — 看板汇总

```
Auth: 是
Permission: dashboard:view

Response 200:
{
  "code": 1,
  "data": {
    "employeeCount": 156,
    "departmentCount": 8,
    "todayAttendance": {
      "total": 150,
      "checkedIn": 142,
      "late": 3,
      "rate": 94.7
    },
    "pendingLeaveCount": 5,
    "recentNotices": [
      { "id": "uuid", "title": "端午节放假通知", "publishTime": "2024-06-15 09:00:00" },
      { "id": "uuid", "title": "6月全员大会通知", "publishTime": "2024-06-14 14:00:00" }
    ]
  }
}
```

---

## 11. 内部 Feign 接口（不经过 Gateway）

> 以下端点仅在服务间调用，Gateway 不路由 `/api/internal/**`。

### GET /api/internal/employees/{id}

```
调用方: oa-business-service (EmployeeFeignClient)
返回: { "id", "userId", "realName", "departmentId", "departmentName", "employeeNo", ... }
```

### GET /api/internal/employees/department/{deptId}

```
调用方: oa-business-service
返回: [{ "id", "realName", "employeeNo", ... }]  (该部门所有在职员工)
```

### GET /api/internal/departments/{id}

```
调用方: oa-business-service (DepartmentFeignClient)
返回: { "id", "name", "parentId", "managerId", ... }
```

### GET /api/internal/employees/count

```
调用方: oa-business-service (DashboardService)
返回: { "code": 1, "data": { "count": 156 } }
```

### GET /api/internal/departments/count

```
调用方: oa-business-service (DashboardService)
返回: { "code": 1, "data": { "count": 8 } }
```

---

## 12. HTTP 状态码规范

| 状态码 | 含义 | 触发场景 |
|--------|------|---------|
| 200 | 成功 | `code=1` |
| 400 | 请求参数错误 | `code=0`, 如"用户名已存在"、"结束日期不能早于开始日期" |
| 401 | 未认证 | Token 过期/无效/缺失 |
| 403 | 无权限 | @RequirePermission 拦截，权限不足 |
| 404 | 资源不存在 | 接口路径错误，或 ID 对应的记录不存在 |
| 500 | 服务器错误 | 未捕获异常 |

---

## 13. 权限标识汇总

| 模块 | 权限标识 | 对应操作 |
|------|---------|---------|
| 员工 | `employee:list` | 查看员工列表/详情 |
| 员工 | `employee:create` | 新增员工 |
| 员工 | `employee:update` | 编辑员工 |
| 员工 | `employee:delete` | 删除员工 |
| 部门 | `department:list` | 查看部门树 |
| 部门 | `department:create` | 新增部门 |
| 部门 | `department:update` | 编辑部门 |
| 部门 | `department:delete` | 删除部门 |
| 角色 | `role:list` | 查看角色列表 |
| 角色 | `role:create` | 新增角色 |
| 角色 | `role:update` | 编辑角色 |
| 角色 | `role:delete` | 删除角色 |
| 角色 | `role:assign` | 分配用户到角色 |
| 菜单 | `menu:list` | 查看菜单 |
| 菜单 | `menu:create` | 新增菜单 |
| 菜单 | `menu:update` | 编辑菜单 |
| 菜单 | `menu:delete` | 删除菜单 |
| 考勤 | `attendance:checkin` | 签到 |
| 考勤 | `attendance:list` | 查看考勤记录 |
| 请假 | `leave:apply` | 申请请假 |
| 请假 | `leave:list` | 查看请假记录 |
| 请假 | `leave:approve` | 审批请假 |
| 通知 | `notification:list` | 查看通知 |
| 通知 | `notification:publish` | 发布通知 |
| 看板 | `dashboard:view` | 查看数据看板 |
