#!/usr/bin/env bash
# 升级版多库循环备份脚本（备份原 app 库与独立 poetry 库，保留 14 天）
set -euo pipefail

APP_DIR="/opt/app"
BACKUP_DIR="/opt/backups/postgres"
RETENTION_DAYS=14
TIMESTAMP=$(date +"%Y%m%d_%H%M%S")

mkdir -p "$BACKUP_DIR"

set -a
source "$APP_DIR/.env"
set +a

DBS=("${POSTGRES_DB:-app}" "poetry")

cd "$APP_DIR"
for DB in "${DBS[@]}"; do
  if docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='${DB}'" | grep -q 1; then
    BACKUP_FILE="$BACKUP_DIR/${DB}_${TIMESTAMP}.dump"
    docker compose exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$DB" -Fc > "$BACKUP_FILE"
    gzip -f "$BACKUP_FILE"
    echo "[$(date -Is)] Backup completed: ${BACKUP_FILE}.gz"
  fi
done

find "$BACKUP_DIR" -type f -name "*.dump.gz" -mtime +"$RETENTION_DAYS" -delete
