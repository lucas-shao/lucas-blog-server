#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

ENV_FILE="$SCRIPT_DIR/.env.prod"
COMPOSE_FILE="$SCRIPT_DIR/docker-compose.prod.yml"

if [[ ! -f "$ENV_FILE" ]]; then
  echo ".env.prod is missing. Run ./deploy.sh first." >&2
  exit 1
fi

load_env() {
  local line key value
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    if [[ "$line" =~ ^[[:space:]]*$ ]]; then
      continue
    fi
    if [[ "$line" =~ ^[[:space:]]*# ]]; then
      continue
    fi
    if [[ "$line" =~ ^[[:space:]]*(export[[:space:]]+)?([A-Za-z_][A-Za-z0-9_]*)=(.*)$ ]]; then
      key="${BASH_REMATCH[2]}"
      value="${BASH_REMATCH[3]}"
      if [[ ${#value} -ge 2 && "${value:0:1}" == "'" && "${value: -1}" == "'" ]]; then
        value="${value:1:${#value}-2}"
        value="${value//\\'/\'}"
      elif [[ ${#value} -ge 2 && "${value:0:1}" == '"' && "${value: -1}" == '"' ]]; then
        value="${value:1:${#value}-2}"
      fi
      printf -v "$key" '%s' "$value"
      export "$key"
    fi
  done < "$ENV_FILE"
}

load_env

BACKUP_DIR="${BACKUP_DIR:-/var/backups/lucas-blog}"
mkdir -p "$BACKUP_DIR"

timestamp="$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)"
outfile="${BACKUP_DIR}/lucas_blog_${timestamp}.sql.gz"

compose() {
  if docker compose version >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
    docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
  else
    sudo docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
  fi
}

compose exec -T postgres pg_dump -U "${BLOG_DB_USERNAME:-lucas_blog}" "${BLOG_DB_NAME:-lucas_blog}" | gzip > "$outfile"
chmod 600 "$outfile"

find "$BACKUP_DIR" -type f -name 'lucas_blog_*.sql.gz' -mtime +14 -delete

echo "Backup written to ${outfile}"
