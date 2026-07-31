#!/bin/bash
# 只启动基础设施（MySQL + Redis + Nacos），后端和前端在本地 IDE 跑
set -e
cd "$(dirname "$0")"

echo "=== 启动 OA 基础设施 ==="
docker compose up -d mysql redis nacos

echo ""
echo "=== 容器状态 ==="
docker compose ps mysql redis nacos 2>/dev/null || docker ps --format "table {{.Names}}\t{{.Status}}"

echo ""
echo "Nacos: http://localhost:8848/nacos (nacos/nacos)"
echo "MySQL: localhost:3306 (root)"
echo "Redis: localhost:6379"
echo ""
echo "接下来启动后端: Gateway → system-service → business-service"
