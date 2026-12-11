#!/usr/bin/env bash
# 在阿里云现有 postgres 容器中初始化独立的 poetry 数据库与专属用户（幂等可重复执行）
set -euo pipefail

APP_DIR="/opt/app"
POETRY_DB="${POETRY_DB:-poetry}"
POETRY_USER="${POETRY_USER:-poetry_user}"
POETRY_PASSWORD="${POETRY_PASSWORD:?请先设置 POETRY_PASSWORD 环境变量}"

set -a
source "$APP_DIR/.env"
set +a

cd "$APP_DIR"
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres <<SQL
DO \$\$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '${POETRY_USER}') THEN
    CREATE ROLE ${POETRY_USER} LOGIN PASSWORD '${POETRY_PASSWORD}';
  END IF;
END
\$\$;
SQL

if ! docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='${POETRY_DB}'" | grep -q 1; then
  docker compose exec -T postgres createdb -U "$POSTGRES_USER" -O "$POETRY_USER" "$POETRY_DB"
  echo "✅ 已创建独立数据库 ${POETRY_DB} (owner: ${POETRY_USER})"
else
  echo "ℹ️ 数据库 ${POETRY_DB} 已存在，跳过创建"
fi
