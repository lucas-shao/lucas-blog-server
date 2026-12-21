#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

ENV_FILE="${ENV_FILE:-$SCRIPT_DIR/.env.prod}"
COMPOSE_FILE="${COMPOSE_FILE:-$SCRIPT_DIR/docker-compose.prod.yml}"
ARTICLE_SLUG="${ARTICLE_SLUG:-one-person-company-day-one}"
UPLOAD_PREFIX="${UPLOAD_PREFIX:-/uploads/2026/12/}"
MAX_WIDTH="${MAX_WIDTH:-1600}"
WEBP_QUALITY="${WEBP_QUALITY:-80}"
DOCKER_BIN="docker"
USE_SUDO_DOCKER=""
APPLY=0
DRY_RUN=1

log() {
  printf '%s\n' "$*"
}

err() {
  printf '%s\n' "$*" >&2
}

usage() {
  cat <<'EOF'
Usage: migrate-uploads-webp.sh [--dry-run] [--apply] [--slug SLUG]

  Convert PNG uploads referenced by one article to WebP (max width 1600px,
  quality 80) while leaving the original PNG files untouched. Then rewrite
  that article's cover_url and content_markdown in PostgreSQL.

  Default is --dry-run: print the planned file conversions and SQL, write nothing.

  --dry-run     Preview only (default).
  --apply       Convert files and update the article in a single transaction.
  --slug SLUG   Article slug (default: one-person-company-day-one).
  -h, --help    Show this help.

Rollback after --apply:
  1. Restore cover_url and content_markdown from the rollback SQL written next
     to this script, or from the latest backup-db.sh dump.
  2. Original PNG files are never deleted, so reverting the article URLs is enough.
  3. Converted .webp files may be left in place or removed later.
EOF
}

detect_docker_access() {
  if [[ -n "${USE_SUDO_DOCKER}" ]]; then
    return 0
  fi

  if docker info >/dev/null 2>&1; then
    DOCKER_BIN="docker"
    USE_SUDO_DOCKER=0
    return 0
  fi

  if sudo docker info >/dev/null 2>&1; then
    DOCKER_BIN="docker"
    USE_SUDO_DOCKER=1
    return 0
  fi

  err "Cannot reach the Docker daemon with 'docker' or 'sudo docker'."
  return 1
}

docker_cmd() {
  detect_docker_access || return 1
  if [[ "${USE_SUDO_DOCKER}" -eq 1 ]]; then
    sudo "$DOCKER_BIN" "$@"
  else
    "$DOCKER_BIN" "$@"
  fi
}

strip_env_value() {
  local value="$1"
  if [[ ${#value} -ge 2 && "${value:0:1}" == "'" && "${value: -1}" == "'" ]]; then
    value="${value:1:${#value}-2}"
    value="${value//\\'/\'}"
  elif [[ ${#value} -ge 2 && "${value:0:1}" == '"' && "${value: -1}" == '"' ]]; then
    value="${value:1:${#value}-2}"
  fi
  printf '%s' "$value"
}

load_env() {
  local line key value

  if [[ ! -f "$ENV_FILE" ]]; then
    err "Environment file is missing: ${ENV_FILE}"
    return 1
  fi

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
      value="$(strip_env_value "${BASH_REMATCH[3]}")"
      printf -v "$key" '%s' "$value"
      export "$key"
    fi
  done < "$ENV_FILE"
}

compose() {
  docker_cmd compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
}

parse_args() {
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --dry-run)
        DRY_RUN=1
        APPLY=0
        shift
        ;;
      --apply)
        APPLY=1
        DRY_RUN=0
        shift
        ;;
      --slug)
        if [[ $# -lt 2 || -z "${2:-}" || "${2}" == --* ]]; then
          err "Missing value for --slug."
          usage
          return 1
        fi
        ARTICLE_SLUG="$2"
        shift 2
        ;;
      --slug=*)
        ARTICLE_SLUG="${1#--slug=}"
        shift
        ;;
      -h|--help)
        usage
        return 1
        ;;
      *)
        err "Unknown argument: $1"
        usage
        return 1
        ;;
    esac
  done
}

psql_query() {
  local sql="$1"
  compose exec -T postgres \
    psql -U "${BLOG_DB_USERNAME:-lucas_blog}" -d "${BLOG_DB_NAME:-lucas_blog}" \
    -v ON_ERROR_STOP=1 -Atqc "$sql"
}

sql_literal() {
  python3 - "$1" <<'PY'
import sys
print("'" + sys.argv[1].replace("'", "''") + "'")
PY
}

uploads_volume() {
  local backend_id volume
  backend_id="$(compose ps -q backend)"
  if [[ -z "$backend_id" ]]; then
    err "backend container is not running."
    return 1
  fi
  volume="$(docker_cmd inspect -f '{{range .Mounts}}{{if eq .Destination "/data/uploads"}}{{.Name}}{{end}}{{end}}' "$backend_id")"
  if [[ -z "$volume" ]]; then
    err "Could not find the backend uploads volume mounted at /data/uploads."
    return 1
  fi
  printf '%s' "$volume"
}

png_width() {
  local host_path="$1"
  python3 - "$host_path" <<'PY'
import pathlib, struct, sys
data = pathlib.Path(sys.argv[1]).read_bytes()
if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n":
    raise SystemExit("not a PNG: " + sys.argv[1])
width, height = struct.unpack(">II", data[16:24])
print(width)
PY
}

convert_png_to_webp() {
  local src="$1"
  local dest="$2"
  local width resize_args=()

  width="$(png_width "$src")"
  if (( width > MAX_WIDTH )); then
    resize_args=(-resize "$MAX_WIDTH" 0)
  fi

  if command -v cwebp >/dev/null 2>&1; then
    cwebp -quiet -q "$WEBP_QUALITY" "${resize_args[@]}" "$src" -o "$dest"
    return
  fi

  local work
  work="$(mktemp -d)"
  cp "$src" "$work/in.png"
  docker_cmd run --rm \
    -v "${work}:/work" \
    alpine:3.21 \
    sh -c "apk add --no-cache libwebp-tools >/dev/null && cwebp -quiet -q ${WEBP_QUALITY} ${resize_args[*]} /work/in.png -o /work/out.webp"
  mv "$work/out.webp" "$dest"
  rm -rf "$work"
}

copy_from_volume() {
  local rel="$1"
  local dest="$2"
  compose exec -T backend cat "/data/uploads/${rel}" > "$dest"
}

write_into_volume() {
  local src="$1"
  local rel="$2"
  local volume
  volume="$(uploads_volume)"
  docker_cmd run --rm \
    -v "${volume}:/uploads" \
    -v "${src}:/in.webp:ro" \
    alpine:3.21 \
    sh -c "mkdir -p \"/uploads/$(dirname "$rel")\" && cat /in.webp > \"/uploads/${rel}\" && chmod 644 \"/uploads/${rel}\""
}

volume_file_exists() {
  local rel="$1"
  compose exec -T backend test -f "/data/uploads/${rel}"
}

extract_png_urls() {
  python3 - "$UPLOAD_PREFIX" <<'PY'
import os, re, sys
prefix = sys.argv[1]
text = sys.stdin.read()
pattern = re.compile(r'(?:https?://[^/\s)"\']+)?' + re.escape(prefix) + r'[A-Za-z0-9._-]+\.png')
seen = []
for match in pattern.findall(text):
    if match not in seen:
        seen.append(match)
print("\n".join(seen))
PY
}

url_to_relpath() {
  local url="$1"
  url="${url#https://}"
  url="${url#http://}"
  url="${url#*/uploads/}"
  if [[ "$url" == "$1" ]]; then
    url="${1#/uploads/}"
  fi
  printf '%s' "$url"
}

replace_png_with_webp() {
  local value="$1"
  shift
  python3 - "$value" "$@" <<'PY'
import sys
value = sys.argv[1]
for png in sys.argv[2:]:
    webp = png[:-4] + ".webp" if png.endswith(".png") else png
    value = value.replace(png, webp)
print(value, end="")
PY
}

main() {
  parse_args "$@" || exit 1
  load_env

  if [[ ! -f "$COMPOSE_FILE" ]]; then
    err "Compose file is missing: ${COMPOSE_FILE}"
    exit 1
  fi

  local slug_sql cover markdown combined urls
  slug_sql="$(sql_literal "$ARTICLE_SLUG")"
  cover="$(psql_query "SELECT COALESCE(cover_url, '') FROM articles WHERE slug = ${slug_sql}")"
  markdown="$(psql_query "SELECT COALESCE(content_markdown, '') FROM articles WHERE slug = ${slug_sql}")"

  if [[ -z "$cover" && -z "$markdown" ]]; then
    local exists
    exists="$(psql_query "SELECT COUNT(*) FROM articles WHERE slug = ${slug_sql}")"
    if [[ "$exists" != "1" ]]; then
      err "Article slug '${ARTICLE_SLUG}' was not found."
      exit 1
    fi
  fi

  combined="${cover}"$'\n'"${markdown}"
  urls="$(printf '%s' "$combined" | extract_png_urls || true)"

  log "Article slug: ${ARTICLE_SLUG}"
  log "Schema columns: articles.cover_url, articles.content_markdown (HTML is rendered at read time; there is no content_html column)."
  log "PNG URL prefix: ${UPLOAD_PREFIX}"
  log "Mode: $([[ "$APPLY" -eq 1 ]] && printf 'apply' || printf 'dry-run')"
  log "Original PNG files will be preserved."

  if [[ -z "$urls" ]]; then
    log "No ${UPLOAD_PREFIX}*.png URLs found on this article. Nothing to convert."
    exit 0
  fi

  log "PNG URLs referenced by the article:"
  printf '%s\n' "$urls" | sed 's/^/  /'

  local url rel png_tmp webp_tmp webp_rel new_cover new_markdown
  local -a url_list=()
  while IFS= read -r url; do
    [[ -z "$url" ]] && continue
    url_list+=("$url")
    rel="$(url_to_relpath "$url")"
    webp_rel="${rel%.png}.webp"
    if ! volume_file_exists "$rel"; then
      err "Missing upload file for ${url} (expected /data/uploads/${rel})."
      exit 1
    fi
    if volume_file_exists "$webp_rel"; then
      log "Already present, will reuse: /uploads/${webp_rel}"
    else
      log "Will convert /uploads/${rel} -> /uploads/${webp_rel} (max width ${MAX_WIDTH}px, quality ${WEBP_QUALITY})"
    fi
  done <<< "$urls"

  new_cover="$(replace_png_with_webp "$cover" "${url_list[@]}")"
  new_markdown="$(replace_png_with_webp "$markdown" "${url_list[@]}")"

  log "Planned cover_url:"
  log "  from: ${cover}"
  log "  to:   ${new_cover}"
  log "content_markdown PNG references will be rewritten to matching .webp URLs."

  if [[ "$DRY_RUN" -eq 1 ]]; then
    log "Dry-run complete. Re-run with --apply to convert files and update PostgreSQL."
    exit 0
  fi

  local work
  work="$(mktemp -d)"
  trap 'rm -rf "$work"' EXIT

  while IFS= read -r url; do
    [[ -z "$url" ]] && continue
    rel="$(url_to_relpath "$url")"
    webp_rel="${rel%.png}.webp"
    if volume_file_exists "$webp_rel"; then
      log "Skipping conversion; /uploads/${webp_rel} already exists."
      continue
    fi
    png_tmp="${work}/$(basename "$rel")"
    webp_tmp="${png_tmp%.png}.webp"
    copy_from_volume "$rel" "$png_tmp"
    convert_png_to_webp "$png_tmp" "$webp_tmp"
    write_into_volume "$webp_tmp" "$webp_rel"
    if ! volume_file_exists "$rel"; then
      err "Original PNG disappeared during conversion: /uploads/${rel}"
      exit 1
    fi
    log "Wrote /uploads/${webp_rel}; kept /uploads/${rel}"
  done <<< "$urls"

  local rollback_file timestamp
  timestamp="$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)"
  rollback_file="${SCRIPT_DIR}/migrate-uploads-webp-rollback-${ARTICLE_SLUG}-${timestamp}.sql"
  umask 077
  cat > "$rollback_file" <<SQL
-- Rollback for ${ARTICLE_SLUG} WebP URL rewrite generated ${timestamp} Asia/Shanghai.
-- Original PNG files were left untouched.
BEGIN;
UPDATE articles
SET cover_url = $(sql_literal "$cover"),
    content_markdown = $(sql_literal "$markdown"),
    updated_at = NOW()
WHERE slug = ${slug_sql};
COMMIT;
SQL
  chmod 600 "$rollback_file"

  compose exec -T postgres \
    psql -U "${BLOG_DB_USERNAME:-lucas_blog}" -d "${BLOG_DB_NAME:-lucas_blog}" \
    -v ON_ERROR_STOP=1 <<SQL
BEGIN;
UPDATE articles
SET cover_url = $(sql_literal "$new_cover"),
    content_markdown = $(sql_literal "$new_markdown"),
    updated_at = NOW()
WHERE slug = ${slug_sql};
COMMIT;
SQL

  log "Updated article '${ARTICLE_SLUG}' in a single transaction."
  log "Rollback SQL: ${rollback_file}"
  log "To roll back: docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T postgres psql -U ${BLOG_DB_USERNAME:-lucas_blog} ${BLOG_DB_NAME:-lucas_blog} < ${rollback_file}"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
