#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

ENV_FILE="$SCRIPT_DIR/.env.prod"
EXAMPLE_FILE="$SCRIPT_DIR/.env.prod.example"
COMPOSE_FILE="$SCRIPT_DIR/docker-compose.prod.yml"
PASSWORD_FILE="$SCRIPT_DIR/.admin-initial-password"

log() {
  printf '%s\n' "$*"
}

need_cmd() {
  command -v "$1" >/dev/null 2>&1
}

as_root() {
  if [[ "${EUID}" -eq 0 ]]; then
    "$@"
  else
    sudo "$@"
  fi
}

meminfo_mb() {
  local key="$1"
  awk -v key="$key" '$1 == key { printf "%d", $2 / 1024 }' /proc/meminfo
}

swapfile_active() {
  awk 'NR > 1 && $1 == "/swapfile" { found = 1 } END { exit found ? 0 : 1 }' /proc/swaps
}

ensure_swap() {
  local ram_mb swap_mb
  ram_mb="$(meminfo_mb "MemTotal:")"
  swap_mb="$(meminfo_mb "SwapTotal:")"
  log "Host memory: RAM ${ram_mb} MB, swap ${swap_mb} MB."

  if [[ "${ram_mb}" -ge 2048 || "${swap_mb}" -ge 2048 ]]; then
    log "Swap setup skipped: host already has at least 2 GB RAM or swap."
    return
  fi

  log "Low-memory host detected. Ensuring a 2 GB /swapfile..."
  if swapfile_active; then
    log "/swapfile is already active."
  else
    if [[ ! -f /swapfile ]]; then
      as_root fallocate -l 2G /swapfile || as_root dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none
    fi
    as_root chmod 600 /swapfile
    as_root mkswap /swapfile >/dev/null
    as_root swapon /swapfile
    log "Enabled 2 GB /swapfile."
  fi

  if ! as_root grep -qE '^/swapfile[[:space:]]+none[[:space:]]+swap[[:space:]]' /etc/fstab; then
    printf '%s\n' '/swapfile none swap sw 0 0' | as_root tee -a /etc/fstab >/dev/null
    log "Persisted /swapfile in /etc/fstab."
  fi

  as_root sysctl -w vm.swappiness=10 >/dev/null
  printf '%s\n' 'vm.swappiness=10' | as_root tee /etc/sysctl.d/99-lucas-blog-swap.conf >/dev/null
  log "Set vm.swappiness=10."
}

install_docker_if_missing() {
  if need_cmd docker && docker compose version >/dev/null 2>&1; then
    return
  fi

  if [[ ! -f /etc/os-release ]]; then
    log "Docker is missing and this host is not a recognized Ubuntu system."
    exit 1
  fi

  # shellcheck disable=SC1091
  . /etc/os-release
  if [[ "${ID:-}" != "ubuntu" ]]; then
    log "Docker is missing. Install Docker Engine and the Compose plugin, then re-run."
    exit 1
  fi

  log "Installing Docker Engine and the Compose plugin..."
  sudo apt-get update
  sudo apt-get install -y ca-certificates curl gnupg
  sudo install -m 0755 -d /etc/apt/keyrings
  if [[ ! -f /etc/apt/keyrings/docker.asc ]]; then
    sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
    sudo chmod a+r /etc/apt/keyrings/docker.asc
  fi
  echo \
    "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
    | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null
  sudo apt-get update
  sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin
  sudo systemctl enable --now docker
  if [[ "${EUID}" -ne 0 ]]; then
    sudo usermod -aG docker "$USER" || true
  fi
}

random_secret() {
  if need_cmd openssl; then
    openssl rand -base64 32 | tr -d '\n' | tr '/+' 'Aa'
  else
    python3 - <<'PY'
import secrets
print(secrets.token_urlsafe(32))
PY
  fi
}

bcrypt_hash() {
  local password="$1"
  docker run --rm -e "BCRYPT_PASSWORD=${password}" python:3.12-alpine \
    sh -c 'pip install -q bcrypt >/dev/null && python -c "import bcrypt,os; print(bcrypt.hashpw(os.environ[\"BCRYPT_PASSWORD\"].encode(), bcrypt.gensalt(rounds=10)).decode())"'
}

set_env_value() {
  local key="$1"
  local value="$2"
  python3 - "$ENV_FILE" "$key" "$value" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
key = sys.argv[2]
value = sys.argv[3]
lines = path.read_text().splitlines()
found = False
out = []
for line in lines:
    if line.startswith(key + "="):
        out.append(f"{key}={value}")
        found = True
    else:
        out.append(line)
if not found:
    out.append(f"{key}={value}")
path.write_text("\n".join(out) + "\n")
PY
}

load_env() {
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
}

ensure_env_file() {
  if [[ ! -f "$ENV_FILE" ]]; then
    cp "$EXAMPLE_FILE" "$ENV_FILE"
    chmod 600 "$ENV_FILE"
    log "Created .env.prod from the example file."
  fi
  chmod 600 "$ENV_FILE"

  load_env

  if [[ -z "${BLOG_DB_PASSWORD:-}" || "${BLOG_DB_PASSWORD}" == "replace-with-generated-password" ]]; then
    set_env_value "BLOG_DB_PASSWORD" "$(random_secret)"
    log "Generated a random database password and stored it in .env.prod."
  fi

  load_env

  if [[ -z "${BLOG_ADMIN_PASSWORD_HASH:-}" ]]; then
    local admin_user="${BLOG_ADMIN_USERNAME:-lucas}"
    local admin_password=""
    if [[ -t 0 ]]; then
      read -r -p "Admin username [${admin_user}]: " input_user || true
      if [[ -n "${input_user}" ]]; then
        admin_user="$input_user"
      fi
      read -r -s -p "Admin password (leave empty to auto-generate): " admin_password || true
      printf '\n'
    fi
    if [[ -z "$admin_password" ]]; then
      admin_password="$(random_secret)"
      umask 077
      printf '%s\n' "$admin_password" > "$PASSWORD_FILE"
      chmod 600 "$PASSWORD_FILE"
      log "Generated an admin password and stored it in ${PASSWORD_FILE} (mode 600). Read it once, then delete the file."
    fi
    set_env_value "BLOG_ADMIN_USERNAME" "$admin_user"
    set_env_value "BLOG_ADMIN_PASSWORD_HASH" "$(bcrypt_hash "$admin_password")"
    set_env_value "BLOG_ADMIN_PASSWORD" ""
    unset admin_password
    log "Wrote the admin BCrypt hash to .env.prod."
  fi

  load_env

  if [[ -n "${WEB_CONTEXT:-}" && "${WEB_CONTEXT}" != "." ]]; then
    set_env_value "USE_LOCAL_CONTEXT" "true"
  else
    set_env_value "WEB_CONTEXT" "."
    set_env_value "USE_LOCAL_CONTEXT" "false"
  fi
}

compose() {
  if docker compose version >/dev/null 2>&1; then
    docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
  else
    sudo docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" "$@"
  fi
}

wait_for_backend() {
  log "Waiting for backend health..."
  local i
  for i in $(seq 1 60); do
    if compose exec -T backend curl -fsS http://127.0.0.1:8080/api/v1/health >/dev/null 2>&1; then
      log "Backend container is healthy."
      return 0
    fi
    sleep 3
  done
  log "Backend did not become healthy in time."
  compose ps
  exit 1
}

verify_public_health() {
  local domain="${BLOG_DOMAIN:-lucasshao.com}"
  if curl -fsS --max-time 15 "https://${domain}/api/v1/health" >/dev/null 2>&1; then
    log "Public health check succeeded: https://${domain}/api/v1/health"
    return 0
  fi
  log "Public HTTPS health check is not ready yet. DNS or Let's Encrypt may still be propagating."
  log "Internal container health already passed. Re-check later with: curl -fsS https://${domain}/api/v1/health"
}

main() {
  ensure_swap
  install_docker_if_missing
  if ! docker info >/dev/null 2>&1; then
    if sudo docker info >/dev/null 2>&1; then
      log "Docker is installed. If this is the first install, you may need to log out and back in for group membership."
    else
      log "Docker is installed but the daemon is not reachable."
      exit 1
    fi
  fi

  ensure_env_file
  load_env

  log "Building backend image..."
  compose build backend
  log "Building web image..."
  compose build web
  log "Starting production services without rebuilding..."
  compose up -d --no-build
  wait_for_backend
  verify_public_health
  log "Deployment finished. Site: https://${BLOG_DOMAIN:-lucasshao.com}"
}

main "$@"
