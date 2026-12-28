#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HASH='$2b$10$abcdefghijklmnopqrstuv1234567890123456789012345678901'
JAVA_TOOL_OPTIONS='-Xms128m -Xmx384m -XX:+UseSerialGC -XX:MaxMetaspaceSize=128m'
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

fail() {
  printf 'FAIL: %s\n' "$*" >&2
  exit 1
}

pass() {
  printf 'PASS: %s\n' "$*"
}

assert_eq() {
  local expected="$1"
  local actual="$2"
  local message="$3"
  if [[ "$actual" != "$expected" ]]; then
    fail "${message}: expected [${expected}] but got [${actual}]"
  fi
}

# Sourcing must not run main() or touch the host.
# shellcheck disable=SC1091
source "$SCRIPT_DIR/deploy.sh"
pass "deploy.sh is sourceable without running main"

write_base_env() {
  local path="$1"
  cat > "$path" <<EOF
# test env
BLOG_DOMAIN=lucasshao.com
BLOG_DB_NAME=lucas_blog
BLOG_DB_USERNAME=lucas_blog
BLOG_DB_PASSWORD=secret
BLOG_ADMIN_USERNAME=lucas
BLOG_ADMIN_PASSWORD_HASH=
BLOG_ADMIN_PASSWORD=
BLOG_JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS}"
EOF
}

# 1. Writing a BCrypt hash stores a single-quoted literal in .env.prod.
ENV_FILE="$TMP_DIR/.env.prod"
write_base_env "$ENV_FILE"
set_env_value "BLOG_ADMIN_PASSWORD_HASH" "$HASH"
if ! grep -Fqx "BLOG_ADMIN_PASSWORD_HASH='${HASH}'" "$ENV_FILE"; then
  fail "set_env_value did not write a single-quoted BCrypt hash"
fi
pass "set_env_value writes single-quoted BLOG_ADMIN_PASSWORD_HASH"

# Embedded single quotes must be escaped in a Compose-safe way.
set_env_value "BLOG_ADMIN_PASSWORD_HASH" "abc'def"
if ! grep -Fqx "BLOG_ADMIN_PASSWORD_HASH='abc\\'def'" "$ENV_FILE"; then
  fail "set_env_value did not escape an embedded single quote"
fi
pass "set_env_value escapes embedded single quotes"

# Restore the hash used by later load_env checks.
set_env_value "BLOG_ADMIN_PASSWORD_HASH" "$HASH"

load_and_assert() {
  local env_path="$1"
  local label="$2"
  (
    set -euo pipefail
    # shellcheck disable=SC1091
    source "$SCRIPT_DIR/deploy.sh"
    ENV_FILE="$env_path"
    unset BLOG_ADMIN_PASSWORD_HASH BLOG_JAVA_TOOL_OPTIONS || true
    load_env
    if [[ "${BLOG_ADMIN_PASSWORD_HASH}" != "$HASH" ]]; then
      printf 'hash mismatch in %s: [%s]\n' "$label" "${BLOG_ADMIN_PASSWORD_HASH}" >&2
      exit 1
    fi
    if [[ "${BLOG_JAVA_TOOL_OPTIONS}" != "$JAVA_TOOL_OPTIONS" ]]; then
      printf 'JAVA_TOOL_OPTIONS mismatch in %s: [%s]\n' "$label" "${BLOG_JAVA_TOOL_OPTIONS}" >&2
      exit 1
    fi
  ) || fail "load_env failed for ${label}"
  pass "load_env preserves literals for ${label}"
}

# 2a. Single-quoted .env.prod loads under set -euo pipefail.
load_and_assert "$ENV_FILE" "single-quoted .env.prod"

# 2b. Legacy unquoted $2b$... hash also loads without unbound-variable errors.
LEGACY_ENV="$TMP_DIR/.env.prod.legacy"
write_base_env "$LEGACY_ENV"
python3 - "$LEGACY_ENV" "$HASH" "$JAVA_TOOL_OPTIONS" <<'PY'
from pathlib import Path
import sys
path = Path(sys.argv[1])
hash_value = sys.argv[2]
java_opts = sys.argv[3]
lines = []
for line in path.read_text().splitlines():
    if line.startswith("BLOG_ADMIN_PASSWORD_HASH="):
        lines.append(f"BLOG_ADMIN_PASSWORD_HASH={hash_value}")
    elif line.startswith("BLOG_JAVA_TOOL_OPTIONS="):
        lines.append(f'BLOG_JAVA_TOOL_OPTIONS="{java_opts}"')
    else:
        lines.append(line)
path.write_text("\n".join(lines) + "\n")
PY
if ! grep -Fqx "BLOG_ADMIN_PASSWORD_HASH=${HASH}" "$LEGACY_ENV"; then
  fail "legacy fixture is not unquoted"
fi
load_and_assert "$LEGACY_ENV" "legacy unquoted .env.prod"

# 3. docker_cmd falls back to sudo docker, and compose/bcrypt_hash route through it.
MOCK_BIN="$TMP_DIR/bin"
MOCK_LOG="$TMP_DIR/docker-mock.log"
mkdir -p "$MOCK_BIN"
: > "$MOCK_LOG"

cat > "$MOCK_BIN/docker" <<'EOF'
#!/usr/bin/env bash
printf 'docker %s\n' "$*" >> "${MOCK_LOG}"
if [[ "${1:-}" == "info" ]]; then
  if [[ "${MOCK_DOCKER_INFO_OK:-0}" == "1" ]]; then
    exit 0
  fi
  printf 'permission denied while trying to connect to the Docker daemon socket\n' >&2
  exit 1
fi
if [[ "${1:-}" == "run" ]]; then
  printf '%s\n' '$2b$10$mockedhashvalue000000000000000000000000000000000000'
  exit 0
fi
exit 0
EOF

cat > "$MOCK_BIN/sudo" <<'EOF'
#!/usr/bin/env bash
printf 'sudo %s\n' "$*" >> "${MOCK_LOG}"
if [[ "${1:-}" != "docker" ]]; then
  printf 'unexpected sudo command: %s\n' "$*" >&2
  exit 1
fi
shift
printf 'sudo-docker %s\n' "$*" >> "${MOCK_LOG}"
if [[ "${1:-}" == "info" ]]; then
  if [[ "${MOCK_SUDO_DOCKER_INFO_OK:-1}" == "1" ]]; then
    exit 0
  fi
  exit 1
fi
if [[ "${1:-}" == "run" ]]; then
  printf '%s\n' '$2b$10$mockedhashvalue000000000000000000000000000000000000'
  exit 0
fi
exit 0
EOF

chmod +x "$MOCK_BIN/docker" "$MOCK_BIN/sudo"

reset_docker_detection() {
  DOCKER_BIN="docker"
  USE_SUDO_DOCKER=""
}

export MOCK_LOG
export PATH="$MOCK_BIN:$PATH"
export MOCK_DOCKER_INFO_OK=0
export MOCK_SUDO_DOCKER_INFO_OK=1

reset_docker_detection
docker_cmd info >/dev/null
assert_eq "1" "$USE_SUDO_DOCKER" "docker_cmd should enable sudo fallback"
if ! grep -Fqx "sudo-docker info" "$MOCK_LOG"; then
  fail "docker_cmd did not fall back to sudo docker info"
fi
pass "docker_cmd falls back to sudo docker when docker info fails"

: > "$MOCK_LOG"
reset_docker_detection
ENV_FILE="$TMP_DIR/.env.prod"
compose ps >/dev/null
if ! grep -Fq "sudo-docker compose " "$MOCK_LOG"; then
  fail "compose() did not route through docker_cmd/sudo docker"
fi
if grep -Eq '^docker compose ' "$MOCK_LOG"; then
  fail "compose() invoked docker compose without sudo despite missing docker.sock permission"
fi
pass "compose() routes through docker_cmd and sudo docker"

: > "$MOCK_LOG"
reset_docker_detection
hashed="$(bcrypt_hash "test-password")"
assert_eq '$2b$10$mockedhashvalue000000000000000000000000000000000000' "$hashed" "bcrypt_hash mock output"
if ! grep -Fq "sudo-docker run " "$MOCK_LOG"; then
  fail "bcrypt_hash() did not route through docker_cmd/sudo docker"
fi
if grep -Eq '^docker run ' "$MOCK_LOG"; then
  fail "bcrypt_hash() invoked docker run without sudo despite missing docker.sock permission"
fi
pass "bcrypt_hash() routes through docker_cmd and sudo docker"

# Direct docker access still wins when docker info succeeds.
: > "$MOCK_LOG"
reset_docker_detection
export MOCK_DOCKER_INFO_OK=1
docker_cmd info >/dev/null
assert_eq "0" "$USE_SUDO_DOCKER" "docker_cmd should use docker directly when permitted"
if grep -Fq "sudo-docker " "$MOCK_LOG"; then
  fail "docker_cmd used sudo even though docker info succeeded"
fi
pass "docker_cmd uses docker directly when docker info succeeds"

# Restore PATH so the mock docker binary cannot fake a successful Caddy validation.
PATH="${PATH#"$MOCK_BIN:"}"
hash -r

# 4. Caddyfile serves uploads from disk, compresses with zstd+gzip, and sets cache headers.
CADDYFILE="$SCRIPT_DIR/Caddyfile"
COMPOSE_PROD="$SCRIPT_DIR/docker-compose.prod.yml"
if [[ ! -f "$CADDYFILE" ]]; then
  fail "Caddyfile is missing: ${CADDYFILE}"
fi
if ! grep -Fq "encode zstd gzip" "$CADDYFILE"; then
  fail "Caddyfile does not enable encode zstd gzip"
fi
if grep -Eq '^[[:space:]]*encode gzip[[:space:]]*$' "$CADDYFILE"; then
  fail "Caddyfile still uses gzip-only encode"
fi
if ! grep -Fq "handle_path /uploads/*" "$CADDYFILE"; then
  fail "Caddyfile does not serve /uploads/* with handle_path"
fi
if grep -A6 "handle /uploads/" "$CADDYFILE" | grep -Fq "reverse_proxy backend:8080"; then
  fail "Caddyfile still reverse-proxies /uploads to backend"
fi
if ! grep -Fq "root * /srv/uploads" "$CADDYFILE"; then
  fail "Caddyfile uploads handler does not use root /srv/uploads"
fi
if ! grep -Fq 'Cache-Control "public, max-age=31536000, immutable"' "$CADDYFILE"; then
  fail "Caddyfile does not set immutable long-term Cache-Control"
fi
if ! grep -Fq "file_server" "$CADDYFILE"; then
  fail "Caddyfile does not enable file_server for uploads"
fi
if grep -Eq 'file_server[[:space:]]+browse|browse' "$CADDYFILE"; then
  fail "Caddyfile must not enable directory browsing"
fi
if ! grep -Fq "handle /assets/*" "$CADDYFILE"; then
  fail "Caddyfile does not handle /assets/*"
fi
if ! grep -Fq 'path /avatar.*' "$CADDYFILE"; then
  fail "Caddyfile does not match /avatar.*"
fi
if ! grep -Fq 'Cache-Control "public, max-age=86400"' "$CADDYFILE"; then
  fail "Caddyfile does not set 1-day Cache-Control for avatars"
fi
if ! grep -Fq "handle /rss.xml" "$CADDYFILE"; then
  fail "Caddyfile does not reverse-proxy /rss.xml"
fi
if ! grep -Fq "handle /sitemap.xml" "$CADDYFILE"; then
  fail "Caddyfile does not reverse-proxy /sitemap.xml"
fi
if ! grep -Fq "handle /favicon.svg" "$CADDYFILE"; then
  fail "Caddyfile does not handle /favicon.svg"
fi
if ! grep -Fq "handle /og-default.png" "$CADDYFILE"; then
  fail "Caddyfile does not handle /og-default.png"
fi
if ! grep -Fq 'Cache-Control "no-cache"' "$CADDYFILE"; then
  fail "Caddyfile does not set HTML Cache-Control no-cache"
fi
if ! grep -Fq "http://www.{\$BLOG_DOMAIN:lucasshao.com}" "$CADDYFILE"; then
  fail "Caddyfile does not single-hop redirect HTTP www to the HTTPS apex"
fi
if ! grep -Fq "path_regexp trailing" "$CADDYFILE"; then
  fail "Caddyfile does not canonicalize trailing slashes"
fi
if ! grep -Fq "reverse_proxy backend:8080" "$CADDYFILE"; then
  fail "Caddyfile does not reverse-proxy HTML/SEO routes to backend"
fi
if grep -A3 '^	handle {$' "$CADDYFILE" | grep -Fq "reverse_proxy web:80"; then
  fail "Caddyfile still sends the HTML catch-all to the web container"
fi
if ! grep -Fq "BLOG_SPA_INDEX_URL" "$COMPOSE_PROD"; then
  fail "docker-compose.prod.yml does not pass BLOG_SPA_INDEX_URL to the backend"
fi
if ! grep -Fq "uploads:/srv/uploads:ro" "$COMPOSE_PROD"; then
  fail "docker-compose.prod.yml does not mount the backend uploads volume into caddy as read-only"
fi
if ! grep -Fq -- "- uploads:/data/uploads" "$COMPOSE_PROD"; then
  fail "backend uploads volume name changed unexpectedly"
fi
pass "Caddyfile and compose encode, cache, and serve /uploads from the shared volume"

if command -v caddy >/dev/null 2>&1; then
  if ! BLOG_DOMAIN=lucasshao.com caddy validate --config "$CADDYFILE" --adapter caddyfile >/dev/null; then
    fail "caddy validate rejected ${CADDYFILE}"
  fi
  pass "caddy validate accepted Caddyfile"
elif docker info >/dev/null 2>&1; then
  if ! docker run --rm -e BLOG_DOMAIN=lucasshao.com -v "${CADDYFILE}:/etc/caddy/Caddyfile:ro" caddy:2-alpine \
      caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null; then
    fail "docker caddy validate rejected ${CADDYFILE}"
  fi
  pass "docker caddy validate accepted Caddyfile"
else
  pass "caddy binary and docker unavailable; skipped live Caddyfile validation"
fi

printf 'All deploy.sh regression tests passed.\n'
