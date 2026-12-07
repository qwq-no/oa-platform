# OA 办公系统

基于 Spring Cloud 微服务 + Vue 3 的全栈 OA 办公平台，面试展示项目。

## 技术栈

| 层级 | 技术 |
|------|------|
| 后端框架 | Spring Boot 3.5 + Spring Cloud 2025.x + Spring Cloud Alibaba 2023.x |
| ORM | MyBatis-Plus 3.5 |
| 注册中心 | Nacos 2.4 |
| 网关 | Spring Cloud Gateway（Reactive，JWT 鉴权 + 路径权限） |
| 数据库 | MySQL 8.0 |
| 缓存 | Redis 7 |
| 前端 | Vue 3 + Vite + Element Plus + Pinia + Axios |
| 构建 | Maven 多模块 + Docker Compose |

## 项目结构

```
oa-platform
├── oa-common              # 公共模块（JWT、统一响应、全局异常、权限注解）
├── oa-gateway             # 网关（路由转发、JWT 鉴权、路径权限校验）
├── oa-system-service      # 系统服务（认证、员工、部门、角色、菜单）
├── oa-business-service    # 业务服务（考勤、请假、通知、看板）
├── oa-frontend            # Vue 3 前端
│   ├── src/views/         # 页面组件
│   ├── src/components/    # 公共组件（台灯登录动画等）
│   ├── src/stores/        # Pinia 状态管理
│   └── src/api/           # Axios 请求封装（无感刷新 Token）
├── sql/                   # 数据库初始化（自动执行）
│   ├── 01-init.sql        # 建表
│   └── 02-seed.sql        # 种子数据（17 部门、29 员工、5 角色）
└── docker-compose.yml     # 一键部署编排（7 个容器）
```

## 架构

```
  Browser :80
     │
  oa-frontend (Nginx)      基础设施容器
     │ /api/*               ├─ mysql:3306
     ▼                      ├─ redis:6379
  oa-gateway :8080          └─ nacos:8848
     │
  ┌──┴──────────┐
  ▼              ▼
system :8081   business :8082
  │                │
  └──────┬─────────┘
         ▼
      MySQL (oa_platform)
```

## 快速启动

> 前置依赖：Docker Desktop、JDK 17、Maven 3.9+、Node.js 20+

### 一键部署

```bash
# 克隆项目
git clone https://github.com/<your-username>/oa-platform.git
cd oa-platform

# 一键构建 + 部署（需 3-5 分钟）
chmod +x deploy.sh
./deploy.sh
```

访问 **http://localhost**（前端 80 端口）

### 手动部署

```bash
# 1. 构建后端 JAR
mvn clean package -DskipTests

# 2. 构建前端
cd oa-frontend
npm install
npm run build
cd ..

# 3. 启动全部容器
docker compose up -d --build
```

### 本地开发

```bash
# 只启动基础设施
docker compose up -d mysql redis nacos

# 按顺序启动后端（IDE 或命令行）
# → oa-gateway → oa-system-service → oa-business-service

# 前端开发
cd oa-frontend
npm install
npm run dev    # http://localhost:5173，自动代理 /api → Gateway
```

## 默认账号

> 所有用户初始密码：`123456`

| 用户名 | 角色 | 权限范围 |
|--------|------|----------|
| `admin` | 超级管理员 | 全部 |
| `zhangsan` | 总经理 | 全部 |
| `lisi` | 人事总监 | 员工/部门管理 |
| `wangwu` | 研发组长 | 本部门 |
| `zhaoliu` | 普通员工 | 个人 |

完整账号列表见 `sql/02-seed.sql`。

## Nacos 控制台

- 地址：http://localhost:8848/nacos
- 账号：`nacos` / `nacos`

## 环境变量

| 变量 | 默认值 | 说明 |
|------|--------|------|
| `NACOS_ADDR` | `localhost:8848` | Nacos 注册中心 |
| `REDIS_HOST` | `localhost` | Redis 地址 |
| `DB_HOST` | `localhost` | MySQL 地址 |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_USER` | `root` | MySQL 用户 |
| `DB_PASSWORD` | **无默认值（必填）** | MySQL 密码，通过环境变量设置；仓库里不写真实口令 |

Docker 部署时由 `docker-compose.yml` 注入（默认值仅为占位符 `change-me`，真实口令**必须**由环境变量提供）。
`start-all.ps1` 会先读当前进程的 `DB_PASSWORD`，没有则读一次用户级环境变量；两处都没有就报错退出。
设置方式：`setx DB_PASSWORD <你的口令>`（新终端生效）。

## 功能模块

- **认证** — JWT 双 Token（Access 30min + Refresh 7天轮转），Gateway 统一鉴权
- **员工管理** — 17 部门 29 员工，完整汇报关系链
- **部门管理** — 树形组织架构，支持主管设置
- **角色管理** — RBAC 5 角色，3 级数据权限范围（全部/本部门/个人）
- **菜单管理** — 动态路由，角色→菜单→按钮权限
- **考勤** — 打卡、记录、时间配置
- **请假** — 申请→审批流程
- **通知** — 公告发布、通知列表、已读/未读
- **看板** — ECharts 数据可视化
- **台灯登录页** — 拉灯绳开灯后才能登录的创意交互

## License

MIT
