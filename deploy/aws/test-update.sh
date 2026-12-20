#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HASH='$2b$10$abcdefghijklmnopqrstuv1234567890123456789012345678901'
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
source "$SCRIPT_DIR/update.sh"
pass "update.sh is sourceable without running main"

write_env() {
  local path="$1"
  cat > "$path" <<EOF
# test env
BLOG_DOMAIN=lucasshao.com
BLOG_DB_NAME=lucas_blog
BLOG_DB_USERNAME=lucas_blog
BLOG_DB_PASSWORD=secret
BLOG_ADMIN_USERNAME=lucas
BLOG_ADMIN_PASSWORD_HASH='${HASH}'
BLOG_ADMIN_PASSWORD=
EOF
}

# 1. Argument parsing.
if parse_args --target web; then
  assert_eq "web" "$TARGET" "--target web"
else
  fail "parse_args --target web should succeed"
fi
pass "parse_args accepts --target web"

if parse_args --target backend; then
  assert_eq "backend" "$TARGET" "--target backend"
else
  fail "parse_args --target backend should succeed"
fi
pass "parse_args accepts --target backend"

if parse_args --target all; then
  assert_eq "all" "$TARGET" "--target all"
else
  fail "parse_args --target all should succeed"
fi
pass "parse_args accepts --target all"

if parse_args --target=web; then
  assert_eq "web" "$TARGET" "--target=web"
else
  fail "parse_args --target=web should succeed"
fi
pass "parse_args accepts --target=web"

if parse_args --target=backend && parse_args --target=all; then
  assert_eq "all" "$TARGET" "--target=all"
else
  fail "parse_args should accept --target=backend and --target=all"
fi
pass "parse_args accepts --target=backend and --target=all"

if parse_args >/dev/null 2>&1; then
  fail "parse_args should fail when --target is missing"
fi
pass "parse_args fails when --target is missing"

if parse_args --target >/dev/null 2>&1; then
  fail "parse_args should fail when --target has no value"
fi
pass "parse_args fails when --target has no value"

if parse_args --target frontend >/dev/null 2>&1; then
  fail "parse_args should fail for an invalid target"
fi
pass "parse_args fails for an invalid target"

MISSING_OUT="$TMP_DIR/missing-target.out"
if bash "$SCRIPT_DIR/update.sh" >"$MISSING_OUT" 2>&1; then
  fail "update.sh should exit non-zero when --target is missing"
fi
if ! grep -Fq "Usage: update.sh --target" "$MISSING_OUT"; then
  fail "missing --target did not print a usage message"
fi
pass "update.sh fails with usage when --target is missing"

INVALID_OUT="$TMP_DIR/invalid-target.out"
if bash "$SCRIPT_DIR/update.sh" --target frontend >"$INVALID_OUT" 2>&1; then
  fail "update.sh should exit non-zero for an invalid target"
fi
if ! grep -Fq "Invalid --target" "$INVALID_OUT"; then
  fail "invalid --target did not print an error"
fi
if ! grep -Fq "Usage: update.sh --target" "$INVALID_OUT"; then
  fail "invalid --target did not print a usage message"
fi
pass "update.sh fails with usage for an invalid target"

# 2. load_env preserves a BCrypt hash under set -euo pipefail.
ENV_FILE="$TMP_DIR/.env.prod"
write_env "$ENV_FILE"
(
  set -euo pipefail
  # shellcheck disable=SC1091
  source "$SCRIPT_DIR/update.sh"
  ENV_FILE="$TMP_DIR/.env.prod"
  unset BLOG_ADMIN_PASSWORD_HASH || true
  load_env
  if [[ "${BLOG_ADMIN_PASSWORD_HASH}" != "$HASH" ]]; then
    printf 'hash mismatch: [%s]\n' "${BLOG_ADMIN_PASSWORD_HASH}" >&2
    exit 1
  fi
) || fail "load_env failed for a single-quoted BCrypt hash"
pass "load_env preserves a single-quoted BCrypt hash"

# 3. docker_cmd falls back to sudo docker.
MOCK_BIN="$TMP_DIR/bin"
MOCK_LOG="$TMP_DIR/cmd-mock.log"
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
exit 0
EOF

cat > "$MOCK_BIN/git" <<'EOF'
#!/usr/bin/env bash
printf 'git %s\n' "$*" >> "${MOCK_LOG}"
exit 0
EOF

cat > "$MOCK_BIN/curl" <<'EOF'
#!/usr/bin/env bash
url=""
for arg in "$@"; do
  case "$arg" in
    http://*|https://*)
      url="$arg"
      ;;
  esac
done
printf 'curl %s\n' "$url" >> "${MOCK_LOG}"
if [[ "${MOCK_HEALTH_OK:-1}" == "1" ]]; then
  printf '200'
  exit 0
fi
if [[ "$url" == *"/api/v1/health" ]]; then
  printf '%s' "${MOCK_API_STATUS:-503}"
else
  printf '%s' "${MOCK_HOME_STATUS:-503}"
fi
exit 0
EOF

chmod +x "$MOCK_BIN/docker" "$MOCK_BIN/sudo" "$MOCK_BIN/git" "$MOCK_BIN/curl"

reset_docker_detection() {
  DOCKER_BIN="docker"
  USE_SUDO_DOCKER=""
}

export MOCK_LOG
export PATH="$MOCK_BIN:$PATH"
export MOCK_DOCKER_INFO_OK=0
export MOCK_SUDO_DOCKER_INFO_OK=1
export MOCK_HEALTH_OK=1

reset_docker_detection
docker_cmd info >/dev/null
assert_eq "1" "$USE_SUDO_DOCKER" "docker_cmd should enable sudo fallback"
if ! grep -Fqx "sudo-docker info" "$MOCK_LOG"; then
  fail "docker_cmd did not fall back to sudo docker info"
fi
pass "docker_cmd falls back to sudo docker when docker info fails"

: > "$MOCK_LOG"
reset_docker_detection
export MOCK_DOCKER_INFO_OK=1
docker_cmd info >/dev/null
assert_eq "0" "$USE_SUDO_DOCKER" "docker_cmd should use docker directly when permitted"
if grep -Fq "sudo-docker " "$MOCK_LOG"; then
  fail "docker_cmd used sudo even though docker info succeeded"
fi
pass "docker_cmd uses docker directly when docker info succeeds"

# Remaining target tests use direct docker access and mocked git/curl/compose.
export MOCK_DOCKER_INFO_OK=1
COMPOSE_FILE="$TMP_DIR/docker-compose.prod.yml"
: > "$COMPOSE_FILE"
ENV_FILE="$TMP_DIR/.env.prod"
write_env "$ENV_FILE"
REPO_ROOT="$TMP_DIR/repo"
mkdir -p "$REPO_ROOT"
LOCK_FILE="$TMP_DIR/deploy.lock"
HEALTH_BASE_URL="https://lucasshao.com"
HEALTH_CHECK_TIMEOUT_SECONDS=2
HEALTH_CHECK_INTERVAL_SECONDS=0
HEALTH_CHECK_CURL_MAX_TIME=2
DEPLOY_LOCK_WAIT=5

run_update() {
  : > "$MOCK_LOG"
  reset_docker_detection
  main "$@"
}

# 4. --target web rebuilds web with --no-cache and does not git pull.
run_update --target web >/dev/null
if grep -Eq '^git ' "$MOCK_LOG"; then
  fail "--target web invoked git: $(grep -E '^git ' "$MOCK_LOG" | tr '\n' ';')"
fi
if ! grep -Fq "compose -f ${COMPOSE_FILE} --env-file ${ENV_FILE} build --no-cache web" "$MOCK_LOG"; then
  fail "--target web did not call compose build --no-cache web. log: $(cat "$MOCK_LOG")"
fi
if ! grep -Fq "compose -f ${COMPOSE_FILE} --env-file ${ENV_FILE} up -d --no-build web" "$MOCK_LOG"; then
  fail "--target web did not call compose up -d --no-build web. log: $(cat "$MOCK_LOG")"
fi
pass "--target web rebuilds web with --no-cache and does not git pull"

# Also accept --target=web.
run_update --target=web >/dev/null
if grep -Eq '^git ' "$MOCK_LOG"; then
  fail "--target=web invoked git"
fi
if ! grep -Fq "build --no-cache web" "$MOCK_LOG"; then
  fail "--target=web did not rebuild web with --no-cache"
fi
pass "--target=web rebuilds web with --no-cache"

# 5. --target backend pulls main, rebuilds backend, and restarts backend.
run_update --target backend >/dev/null
if ! grep -Fq "git -C ${REPO_ROOT} pull --ff-only origin main" "$MOCK_LOG"; then
  fail "--target backend did not git pull --ff-only origin main. log: $(cat "$MOCK_LOG")"
fi
if ! grep -Fq "compose -f ${COMPOSE_FILE} --env-file ${ENV_FILE} build backend" "$MOCK_LOG"; then
  fail "--target backend did not call compose build backend. log: $(cat "$MOCK_LOG")"
fi
if ! grep -Fq "compose -f ${COMPOSE_FILE} --env-file ${ENV_FILE} up -d --no-build backend" "$MOCK_LOG"; then
  fail "--target backend did not call compose up -d --no-build backend. log: $(cat "$MOCK_LOG")"
fi
if grep -Fq "build --no-cache web" "$MOCK_LOG"; then
  fail "--target backend rebuilt web"
fi
pass "--target backend pulls main, rebuilds backend, and restarts backend"

# 6. --target all pulls, builds backend then web serially, then ups the stack.
run_update --target all >/dev/null
if ! grep -Fq "git -C ${REPO_ROOT} pull --ff-only origin main" "$MOCK_LOG"; then
  fail "--target all did not git pull --ff-only origin main"
fi
backend_line="$(grep -n "build backend" "$MOCK_LOG" | head -n1 | cut -d: -f1)"
web_line="$(grep -n "build --no-cache web" "$MOCK_LOG" | head -n1 | cut -d: -f1)"
up_line="$(grep -n "up -d --no-build" "$MOCK_LOG" | head -n1 | cut -d: -f1)"
if [[ -z "$backend_line" || -z "$web_line" || -z "$up_line" ]]; then
  fail "--target all did not record serial backend/web builds and up. log: $(cat "$MOCK_LOG")"
fi
if (( backend_line >= web_line || web_line >= up_line )); then
  fail "--target all did not build backend, then web, then up. log: $(cat "$MOCK_LOG")"
fi
pass "--target all pulls, builds backend then web serially, then restarts the stack"

# 7. flock serialization: a second invocation waits for the first lock holder.
HOLD_SECONDS=2
HOLDER_LOG="$TMP_DIR/holder.log"
WAITER_LOG="$TMP_DIR/waiter.log"
: > "$HOLDER_LOG"
: > "$WAITER_LOG"

(
  exec 8>"$LOCK_FILE"
  flock 8
  printf 'holder-acquired %s\n' "$(date +%s)" >> "$HOLDER_LOG"
  sleep "$HOLD_SECONDS"
  printf 'holder-released %s\n' "$(date +%s)" >> "$HOLDER_LOG"
) &
holder_pid=$!

# Wait until the holder actually owns the lock.
for _ in $(seq 1 50); do
  if grep -q "holder-acquired" "$HOLDER_LOG"; then
    break
  fi
  sleep 0.1
done
if ! grep -q "holder-acquired" "$HOLDER_LOG"; then
  fail "lock holder did not acquire ${LOCK_FILE}"
fi

waiter_started="$(date +%s%N)"
(
  # shellcheck disable=SC1091
  source "$SCRIPT_DIR/update.sh"
  ENV_FILE="$TMP_DIR/.env.prod"
  COMPOSE_FILE="$TMP_DIR/docker-compose.prod.yml"
  REPO_ROOT="$TMP_DIR/repo"
  LOCK_FILE="$TMP_DIR/deploy.lock"
  HEALTH_BASE_URL="https://lucasshao.com"
  HEALTH_CHECK_TIMEOUT_SECONDS=2
  HEALTH_CHECK_INTERVAL_SECONDS=0
  DEPLOY_LOCK_WAIT=10
  PATH="$MOCK_BIN:$PATH"
  MOCK_DOCKER_INFO_OK=1
  MOCK_HEALTH_OK=1
  MOCK_LOG="$TMP_DIR/waiter-cmd.log"
  : > "$MOCK_LOG"
  export MOCK_LOG MOCK_DOCKER_INFO_OK MOCK_HEALTH_OK PATH
  main --target web
  printf 'waiter-finished %s\n' "$(date +%s%N)" >> "$WAITER_LOG"
) &
waiter_pid=$!

sleep 0.4
if grep -q "waiter-finished" "$WAITER_LOG"; then
  fail "second update finished while the first lock holder was still running"
fi
if ! kill -0 "$waiter_pid" 2>/dev/null; then
  fail "second update exited before the first lock holder released"
fi

wait "$holder_pid"
wait "$waiter_pid"
waiter_finished="$(awk '/waiter-finished/ { print $2 }' "$WAITER_LOG")"
if [[ -z "$waiter_finished" ]]; then
  fail "flock serialization timestamps were not recorded"
fi
waited_ns=$((waiter_finished - waiter_started))
if (( waited_ns < 1500000000 )); then
  fail "second update did not wait for the first lock holder (waited ${waited_ns} ns)"
fi
pass "flock serializes concurrent updates so a second invocation waits"

# 8. Health checks succeed on HTTP 200 for both public URLs.
export MOCK_HEALTH_OK=1
HEALTH_OUT="$TMP_DIR/health-ok.out"
run_update --target web >"$HEALTH_OUT"
if ! grep -Fq "curl https://lucasshao.com/api/v1/health" "$MOCK_LOG"; then
  fail "health check did not request /api/v1/health"
fi
if ! grep -Fq "curl https://lucasshao.com/" "$MOCK_LOG"; then
  fail "health check did not request /"
fi
if ! grep -Fq "Public health checks succeeded" "$HEALTH_OUT"; then
  fail "successful health check did not report success"
fi
pass "health check passes when /api/v1/health and / return HTTP 200"

# 9. Failed health checks dump logs and exit non-zero.
export MOCK_HEALTH_OK=0
export MOCK_API_STATUS=503
export MOCK_HOME_STATUS=502
HEALTH_FAIL_OUT="$TMP_DIR/health-fail.out"
set +e
(
  export MOCK_HEALTH_OK MOCK_API_STATUS MOCK_HOME_STATUS MOCK_LOG MOCK_DOCKER_INFO_OK PATH
  # shellcheck disable=SC1091
  source "$SCRIPT_DIR/update.sh"
  ENV_FILE="$TMP_DIR/.env.prod"
  COMPOSE_FILE="$TMP_DIR/docker-compose.prod.yml"
  REPO_ROOT="$TMP_DIR/repo"
  LOCK_FILE="$TMP_DIR/deploy.lock"
  HEALTH_BASE_URL="https://lucasshao.com"
  HEALTH_CHECK_TIMEOUT_SECONDS=1
  HEALTH_CHECK_INTERVAL_SECONDS=0
  HEALTH_CHECK_CURL_MAX_TIME=2
  reset_docker_detection() { DOCKER_BIN="docker"; USE_SUDO_DOCKER=""; }
  reset_docker_detection
  main --target web
) >"$HEALTH_FAIL_OUT" 2>&1
health_fail_status=$?
set -e
if [[ "$health_fail_status" -eq 0 ]]; then
  fail "health check failure should exit non-zero"
fi
if ! grep -Fq "Public health checks failed" "$HEALTH_FAIL_OUT"; then
  fail "failed health check did not report failure. output: $(cat "$HEALTH_FAIL_OUT")"
fi
if ! grep -Fq "logs --tail=80 backend web caddy" "$MOCK_LOG"; then
  fail "failed health check did not dump compose logs. log: $(cat "$MOCK_LOG") output: $(cat "$HEALTH_FAIL_OUT")"
fi
pass "health check failure dumps container logs and exits non-zero"

printf 'All update.sh regression tests passed.\n'
