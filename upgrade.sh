#!/bin/bash
set -e

# 无缝升级脚本：保留现有 .env 和 mysql_data 数据卷，仅升级后端与前端容器。
# 用法：
#   1) 将修改后的 flux-panel 整个目录上传到服务器（例如 /root/flux-panel-custom）
#   2) 进入你原来的面板安装目录（包含 .env 和 docker-compose.yml 的目录），执行：
#      bash /root/flux-panel-custom/upgrade.sh
#   或者直接指定原安装目录：
#      bash /root/flux-panel-custom/upgrade.sh /root/原安装目录

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FORCE_SOURCE=0
TARGET_DIR=""

for arg in "$@"; do
  if [ "$arg" = "--source" ]; then
    FORCE_SOURCE=1
  elif [ -z "$TARGET_DIR" ]; then
    TARGET_DIR="$arg"
  fi
done

if [ -z "$TARGET_DIR" ]; then
  if [ -f "./.env" ]; then
    TARGET_DIR="$(pwd)"
  elif [ -f "$(dirname "$SCRIPT_DIR")/.env" ]; then
    TARGET_DIR="$(dirname "$SCRIPT_DIR")"
  else
    echo "❌ 未在当前目录找到 .env 文件。"
    echo "请先 cd 到原面板安装目录（包含 .env 和 docker-compose.yml 的目录），或传入目录参数："
    echo "   bash $0 /你的面板安装目录"
    exit 1
  fi
fi

TARGET_DIR="$(cd "$TARGET_DIR" && pwd)"
echo "📂 源码目录: $SCRIPT_DIR"
echo "📂 面板运行目录: $TARGET_DIR"

if [ ! -f "$TARGET_DIR/.env" ]; then
  echo "❌ 目录 $TARGET_DIR 下缺少 .env 文件，无法安全升级。"
  exit 1
fi

if command -v docker-compose >/dev/null 2>&1; then
  DOCKER_CMD="docker-compose"
elif docker compose version >/dev/null 2>&1; then
  DOCKER_CMD="docker compose"
else
  echo "❌ 未检测到 docker compose 或 docker-compose"
  exit 1
fi

# 读取 .env
set -a
source "$TARGET_DIR/.env"
set +a

# 自动备份数据库（如果 gost-mysql 正在运行）
if docker ps --format "{{.Names}}" | grep -q "^gost-mysql$"; then
  BACKUP_FILE="$TARGET_DIR/backup_before_upgrade_$(date +%Y%m%d_%H%M%S).sql"
  echo "💾 正在备份现有 MySQL 数据到 $BACKUP_FILE ..."
  if docker exec gost-mysql mysqldump -u"$DB_USER" -p"$DB_PASSWORD" "$DB_NAME" > "$BACKUP_FILE" 2>/dev/null; then
    echo "✅ 数据库备份完成"
  else
    echo "⚠️ 自动备份失败，请确认 mysql 容器正常后再继续（或手动备份）"
    rm -f "$BACKUP_FILE"
  fi
fi

# 判断是否保留 IPv6 配置
USE_V6=0
if [ -f "$TARGET_DIR/docker-compose.yml" ] && grep -q "enable_ipv6: true" "$TARGET_DIR/docker-compose.yml"; then
  USE_V6=1
fi

# 备份旧 docker-compose.yml
if [ -f "$TARGET_DIR/docker-compose.yml" ]; then
  cp "$TARGET_DIR/docker-compose.yml" "$TARGET_DIR/docker-compose.yml.bak.$(date +%Y%m%d_%H%M%S)"
fi

# 判断使用预编译包还是现场源码编译
BACKEND_DOCKERFILE="Dockerfile"
FRONTEND_DOCKERFILE="Dockerfile"
if [ "$FORCE_SOURCE" -eq 0 ] \
   && ls "$SCRIPT_DIR"/springboot-backend/target/*.jar >/dev/null 2>&1 \
   && [ -d "$SCRIPT_DIR/vite-frontend/dist" ]; then
  echo "⚡ 检测到预编译产物，使用极速构建模式（跳过容器内 Maven/NPM 编译，低内存 VPS 友好）"
  BACKEND_DOCKERFILE="Dockerfile.prebuilt"
  FRONTEND_DOCKERFILE="Dockerfile.prebuilt"
else
  echo "🔨 使用源码模式构建镜像（如需强制源码构建可加 --source）"
fi

# 确保 gost.sql 存在
if [ ! -f "$TARGET_DIR/gost.sql" ] && [ -f "$SCRIPT_DIR/gost.sql" ]; then
  cp "$SCRIPT_DIR/gost.sql" "$TARGET_DIR/gost.sql"
fi

# 生成新的 docker-compose.yml（保持与原版完全一致的卷名和网络名）
if [ "$USE_V6" -eq 1 ]; then
  cat > "$TARGET_DIR/docker-compose.yml" <<EOF
services:
  mysql:
    image: mysql:5.7
    container_name: gost-mysql
    restart: unless-stopped
    environment:
      MYSQL_ROOT_PASSWORD: \${DB_PASSWORD}
      MYSQL_DATABASE: \${DB_NAME}
      MYSQL_USER: \${DB_USER}
      MYSQL_PASSWORD: \${DB_PASSWORD}
      TZ: Asia/Shanghai
    volumes:
      - mysql_data:/var/lib/mysql
      - ./gost.sql:/docker-entrypoint-initdb.d/init.sql:ro
    command: >
      --default-authentication-plugin=mysql_native_password
      --character-set-server=utf8mb4
      --collation-server=utf8mb4_unicode_ci
      --max_connections=1000
      --innodb_buffer_pool_size=256M
    networks:
      - gost-network
    healthcheck:
      test: ["CMD", "mysqladmin", "ping", "-h", "localhost"]
      timeout: 10s
      retries: 10

  backend:
    build:
      context: $SCRIPT_DIR/springboot-backend
      dockerfile: $BACKEND_DOCKERFILE
    image: flux-panel-backend:custom
    container_name: springboot-backend
    restart: unless-stopped
    environment:
      DB_HOST: mysql
      DB_NAME: \${DB_NAME}
      DB_USER: \${DB_USER}
      DB_PASSWORD: \${DB_PASSWORD}
      JWT_SECRET: \${JWT_SECRET}
      LOG_DIR: /app/logs
      JAVA_OPTS: "-Xms256m -Xmx512m -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"
    ports:
      - "\${BACKEND_PORT}:6365"
    volumes:
      - backend_logs:/app/logs
    depends_on:
      mysql:
        condition: service_healthy
    networks:
      - gost-network
    healthcheck:
      test: ["CMD", "sh", "-c", "wget --no-verbose --tries=1 --spider http://localhost:6365/flow/test || exit 1"]
      interval: 30s
      timeout: 10s
      retries: 5
      start_period: 90s

  frontend:
    build:
      context: $SCRIPT_DIR/vite-frontend
      dockerfile: $FRONTEND_DOCKERFILE
    image: flux-panel-frontend:custom
    container_name: vite-frontend
    restart: unless-stopped
    ports:
      - "\${FRONTEND_PORT}:80"
    depends_on:
      backend:
        condition: service_healthy
    networks:
      - gost-network

volumes:
  mysql_data:
    name: mysql_data
    driver: local
  backend_logs:
    name: backend_logs
    driver: local

networks:
  gost-network:
    name: gost-network
    driver: bridge
    enable_ipv6: true
    ipam:
      config:
        - subnet: 172.20.0.0/16
        - subnet: fd00:dead:beef::/48
EOF
else
  cat > "$TARGET_DIR/docker-compose.yml" <<EOF
services:
  mysql:
    image: mysql:5.7
    container_name: gost-mysql
    restart: unless-stopped
    environment:
      MYSQL_ROOT_PASSWORD: \${DB_PASSWORD}
      MYSQL_DATABASE: \${DB_NAME}
      MYSQL_USER: \${DB_USER}
      MYSQL_PASSWORD: \${DB_PASSWORD}
      TZ: Asia/Shanghai
    volumes:
      - mysql_data:/var/lib/mysql
      - ./gost.sql:/docker-entrypoint-initdb.d/init.sql:ro
    command: >
      --default-authentication-plugin=mysql_native_password
      --character-set-server=utf8mb4
      --collation-server=utf8mb4_unicode_ci
      --max_connections=1000
      --innodb_buffer_pool_size=256M
    networks:
      - gost-network
    healthcheck:
      test: ["CMD", "mysqladmin", "ping", "-h", "localhost"]
      timeout: 10s
      retries: 10

  backend:
    build:
      context: $SCRIPT_DIR/springboot-backend
      dockerfile: $BACKEND_DOCKERFILE
    image: flux-panel-backend:custom
    container_name: springboot-backend
    restart: unless-stopped
    environment:
      DB_HOST: mysql
      DB_NAME: \${DB_NAME}
      DB_USER: \${DB_USER}
      DB_PASSWORD: \${DB_PASSWORD}
      JWT_SECRET: \${JWT_SECRET}
      LOG_DIR: /app/logs
      JAVA_OPTS: "-Xms256m -Xmx512m -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"
    ports:
      - "\${BACKEND_PORT}:6365"
    volumes:
      - backend_logs:/app/logs
    depends_on:
      mysql:
        condition: service_healthy
    networks:
      - gost-network
    healthcheck:
      test: ["CMD", "sh", "-c", "wget --no-verbose --tries=1 --spider http://localhost:6365/flow/test || exit 1"]
      interval: 30s
      timeout: 10s
      retries: 5
      start_period: 90s

  frontend:
    build:
      context: $SCRIPT_DIR/vite-frontend
      dockerfile: $FRONTEND_DOCKERFILE
    image: flux-panel-frontend:custom
    container_name: vite-frontend
    restart: unless-stopped
    ports:
      - "\${FRONTEND_PORT}:80"
    depends_on:
      backend:
        condition: service_healthy
    networks:
      - gost-network

volumes:
  mysql_data:
    name: mysql_data
    driver: local
  backend_logs:
    name: backend_logs
    driver: local

networks:
  gost-network:
    name: gost-network
    driver: bridge
    ipam:
      config:
        - subnet: 172.20.0.0/16
EOF
fi

cd "$TARGET_DIR"
echo "🚀 正在构建并重建 backend / frontend（mysql 数据卷保持不动）..."
$DOCKER_CMD up -d --build backend frontend

echo "⏳ 等待后端启动并自动迁移数据库字段..."
for i in $(seq 1 90); do
  HEALTH=$(docker inspect -f '{{.State.Health.Status}}' springboot-backend 2>/dev/null || echo "unknown")
  if [ "$HEALTH" = "healthy" ]; then
    echo "✅ 升级完成！后端与前端已成功启动（所有节点无需重装 Agent）。"
    echo "🌐 访问地址: http://服务器IP:$FRONTEND_PORT"
    exit 0
  fi
  sleep 2
done

echo "⚠️ 后端启动较慢，请执行 'docker logs -f springboot-backend' 查看启动日志。"
