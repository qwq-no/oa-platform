#!/bin/bash
# ============================================
# OA Platform — 一键构建 + Docker 部署
# ============================================
set -e
cd "$(dirname "$0")"

GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

echo -e "${GREEN}========================================${NC}"
echo -e "${GREEN}  OA Platform — 一键构建部署${NC}"
echo -e "${GREEN}========================================${NC}"

# ---- 1. 检查依赖 ----
echo -e "\n${YELLOW}[1/4] 检查依赖...${NC}"
for cmd in java mvn node npm docker; do
  if ! command -v $cmd &>/dev/null; then
    echo "❌ 缺少 $cmd，请先安装"
    exit 1
  fi
done
echo "✅ Java $(java -version 2>&1 | head -1 | cut -d' ' -f3 | tr -d '"')"
echo "✅ Maven $(mvn -v 2>&1 | head -1 | awk '{print $3}')"
echo "✅ Node $(node -v)"
echo "✅ Docker $(docker -v | awk '{print $3}' | tr -d ',')"

# ---- 2. 构建后端 ----
echo -e "\n${YELLOW}[2/4] 构建后端 JAR...${NC}"
mvn clean package -DskipTests -q
echo "✅ 后端构建完成"
echo "   oa-gateway/target/oa-gateway-*.jar"
echo "   oa-system-service/target/oa-system-service-*.jar"
echo "   oa-business-service/target/oa-business-service-*.jar"

# ---- 3. 构建前端 ----
echo -e "\n${YELLOW}[3/4] 构建前端...${NC}"
cd oa-frontend
npm install --silent
npm run build --silent
cd ..
echo "✅ 前端构建完成 → oa-frontend/dist/"

# ---- 4. Docker 部署 ----
echo -e "\n${YELLOW}[4/4] Docker Compose 启动...${NC}"
docker compose down --remove-orphans 2>/dev/null
docker compose up -d --build

# ---- 完成 ----
echo -e "\n${GREEN}========================================${NC}"
echo -e "${GREEN}  部署完成！${NC}"
echo -e "${GREEN}========================================${NC}"
echo ""
echo "  前端:     http://localhost"
echo "  Nacos:    http://localhost:8848/nacos  (nacos/nacos)"
echo ""
echo "  默认账号: admin / 123456"
echo ""
echo "  查看日志: docker compose logs -f"
echo "  停止服务: docker compose down"
