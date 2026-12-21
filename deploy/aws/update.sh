#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

ENV_FILE="${ENV_FILE:-$SCRIPT_DIR/.env.prod}"
COMPOSE_FILE="${COMPOSE_FILE:-$SCRIPT_DIR/docker-compose.prod.yml}"
REPO_ROOT="${REPO_ROOT:-$(cd "$SCRIPT_DIR/../.." && pwd)}"
LOCK_FILE="${DEPLOY_LOCK_FILE:-/tmp/lucas-blog-deploy.lock}"
LOCK_WAIT_SECONDS="${DEPLOY_LOCK_WAIT:-1800}"
HEALTH_TIMEOUT_SECONDS="${HEALTH_CHECK_TIMEOUT_SECONDS:-120}"
HEALTH_INTERVAL_SECONDS="${HEALTH_CHECK_INTERVAL_SECONDS:-3}"
HEALTH_CURL_MAX_TIME="${HEALTH_CHECK_CURL_MAX_TIME:-15}"
DOCKER_BIN="docker"
USE_SUDO_DOCKER=""
TARGET=""

log() {
  printf '%s\n' "$*"
}

err() {
  printf '%s\n' "$*" >&2
}

usage() {
  cat <<'EOF'
Usage: update.sh --target web|backend|all
       update.sh --target=web|backend|all

  web      Rebuild the frontend image with --no-cache and restart web.
  backend  Fast-forward pull origin/main, rebuild backend, restart backend, and recreate caddy.
  all      Fast-forward pull origin/main, rebuild backend then web serially, restart the stack, and recreate caddy.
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

  log "Cannot reach the Docker daemon with 'docker' or 'sudo docker'."
  log "Install Docker Engine, start the daemon, and ensure this user can access /var/run/docker.sock or use sudo."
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

require_readable_env_file() {
  local owner_hint="${USER:-$(id -un)}"

  if [[ ! -e "$ENV_FILE" ]]; then
    err "Environment file is missing: ${ENV_FILE}"
    err "Run ./deploy.sh first to create .env.prod."
    return 1
  fi
  if [[ ! -f "$ENV_FILE" ]]; then
    err "Environment file is not a regular file: ${ENV_FILE}"
    return 1
  fi
  if [[ ! -r "$ENV_FILE" ]]; then
    err "Environment file is not readable: ${ENV_FILE}"
    err "Fix permissions, for example: sudo chown ${owner_hint}:${owner_hint} ${ENV_FILE} && chmod 600 ${ENV_FILE}"
    return 1
  fi
}

load_env() {
  local line key value read_rc=0

  require_readable_env_file || return 1

  # Capture unexpected read/open failures without disabling fail-fast for callers.
  # The loop body only parses KEY=VALUE lines.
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
  done < "$ENV_FILE" || read_rc=$?

  if [[ "$read_rc" -ne 0 ]]; then
    err "Failed to read environment file: ${ENV_FILE}"
    err "Fix permissions, for example: sudo chown ${USER:-$(id -un)}:${USER:-$(id -un)} ${ENV_FILE} && chmod 600 ${ENV_FILE}"
    return 1
  fi
}

compose() {
  docker_cmd compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
}

compose_up() {
  local rc=0
  # Do not read $? after `if compose up`; a completed if statement resets $? to 0.
  compose up "$@" || rc=$?
  if [[ "$rc" -ne 0 ]]; then
    err "docker compose up failed with exit code ${rc}."
    dump_recent_logs
    return "$rc"
  fi
}

parse_args() {
  TARGET=""
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --target)
        if [[ $# -lt 2 || -z "${2:-}" || "${2}" == --* ]]; then
          log "Missing value for --target."
          usage
          return 1
        fi
        TARGET="$2"
        shift 2
        ;;
      --target=*)
        TARGET="${1#--target=}"
        shift
        ;;
      -h|--help)
        usage
        return 1
        ;;
      *)
        log "Unknown argument: $1"
        usage
        return 1
        ;;
    esac
  done

  if [[ -z "$TARGET" ]]; then
    log "Missing required --target."
    usage
    return 1
  fi

  case "$TARGET" in
    web|backend|all)
      ;;
    *)
      log "Invalid --target '${TARGET}'. Expected web, backend, or all."
      usage
      return 1
      ;;
  esac
}

acquire_lock() {
  mkdir -p "$(dirname "$LOCK_FILE")"
  exec 9>"$LOCK_FILE"
  log "Waiting for deploy lock ${LOCK_FILE} (timeout ${LOCK_WAIT_SECONDS}s)..."
  if ! flock -w "$LOCK_WAIT_SECONDS" 9; then
    log "Timed out waiting for deploy lock ${LOCK_FILE}."
    return 1
  fi
  log "Acquired deploy lock ${LOCK_FILE}."
}

release_lock() {
  flock -u 9 >/dev/null 2>&1 || true
  exec 9>&- || true
}

pull_main() {
  log "Fast-forwarding ${REPO_ROOT} to origin/main..."
  if ! git -C "$REPO_ROOT" pull --ff-only origin main; then
    err "git pull --ff-only origin main failed."
    return 1
  fi
}

build_service() {
  if ! compose build "$@"; then
    err "docker compose build failed: $*"
    return 1
  fi
}

update_web() {
  log "Rebuilding web image with --no-cache so Dockerfile.web clones the latest frontend main..."
  build_service --no-cache web
  log "Restarting web without rebuilding..."
  compose_up -d --no-build web
}

recreate_caddy() {
  # Recreate so Compose picks up volume-mount changes and the bind-mounted
  # Caddyfile is re-read even when git replaced the file inode.
  log "Recreating caddy so Caddyfile, encode, cache headers, and uploads mount take effect..."
  compose_up -d --no-build --force-recreate caddy
}

update_backend() {
  pull_main
  log "Rebuilding backend image..."
  build_service backend
  log "Restarting backend and caddy without rebuilding..."
  compose_up -d --no-build backend caddy
  recreate_caddy
}

update_all() {
  pull_main
  log "Rebuilding backend image..."
  build_service backend
  log "Rebuilding web image with --no-cache..."
  build_service --no-cache web
  log "Starting production services without rebuilding..."
  compose_up -d --no-build
  recreate_caddy
}

health_base_url() {
  if [[ -n "${HEALTH_BASE_URL:-}" ]]; then
    printf '%s' "${HEALTH_BASE_URL}"
    return
  fi
  printf 'https://%s' "${BLOG_DOMAIN:-lucasshao.com}"
}

http_status() {
  local url="$1"
  local status
  status="$(curl -sS -o /dev/null -w '%{http_code}' --max-time "$HEALTH_CURL_MAX_TIME" "$url" || true)"
  printf '%s' "${status:-000}"
}

dump_recent_logs() {
  log "Recent container logs (backend, web, caddy):"
  compose logs --tail=80 backend web caddy || true
}

verify_public_health() {
  local base api_url home_url api_status home_status
  local deadline now
  base="$(health_base_url)"
  api_url="${base}/api/v1/health"
  home_url="${base}/"
  deadline=$((SECONDS + HEALTH_TIMEOUT_SECONDS))

  log "Polling ${api_url} and ${home_url} for HTTP 200 (timeout ${HEALTH_TIMEOUT_SECONDS}s)..."
  while true; do
    api_status="$(http_status "$api_url")"
    home_status="$(http_status "$home_url")"
    if [[ "$api_status" == "200" && "$home_status" == "200" ]]; then
      log "Public health checks succeeded: ${api_url} and ${home_url}"
      return 0
    fi

    now="$SECONDS"
    if (( now >= deadline )); then
      break
    fi
    log "Health checks not ready yet (api=${api_status}, home=${home_status}); retrying..."
    sleep "$HEALTH_INTERVAL_SECONDS"
  done

  log "Public health checks failed after ${HEALTH_TIMEOUT_SECONDS}s (api=${api_status}, home=${home_status})."
  dump_recent_logs
  return 1
}

main() {
  parse_args "$@" || exit 1

  require_readable_env_file || exit 1
  if [[ ! -f "$COMPOSE_FILE" ]]; then
    log "Compose file is missing: ${COMPOSE_FILE}"
    exit 1
  fi

  acquire_lock

  # Capture the update status without putting run_locked_update in a
  # conditional/|| list. Those contexts disable set -e for the whole
  # function body, which hid failures such as an unreadable .env.prod.
  # A subshell that is not itself in a ||/if list keeps errexit enabled.
  local rc=0
  set +e
  (
    set -euo pipefail
    run_locked_update
  )
  rc=$?
  set -e

  release_lock
  if [[ "$rc" -ne 0 ]]; then
    return "$rc"
  fi
  log "Update finished for target '${TARGET}'. Site: https://${BLOG_DOMAIN:-lucasshao.com}"
}

run_locked_update() {
  load_env

  case "$TARGET" in
    web)
      update_web
      ;;
    backend)
      update_backend
      ;;
    all)
      update_all
      ;;
  esac

  verify_public_health
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
