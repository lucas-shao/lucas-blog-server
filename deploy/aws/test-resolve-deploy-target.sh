#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESOLVE_SH="${SCRIPT_DIR}/resolve-deploy-target.sh"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
DEPLOY_YML="${REPO_ROOT}/.github/workflows/deploy.yml"
CI_YML="${REPO_ROOT}/.github/workflows/ci.yml"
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

if [[ ! -f "$RESOLVE_SH" ]]; then
  fail "missing ${RESOLVE_SH}"
fi

# Sourcing must not resolve a target or require GitHub env vars.
# shellcheck disable=SC1091
source "$RESOLVE_SH"
pass "resolve-deploy-target.sh is sourceable without running main"

git_init_repo() {
  local repo="$1"
  mkdir -p "$repo"
  git -C "$repo" init -q
  git -C "$repo" config user.name "Deploy Target Test"
  git -C "$repo" config user.email "deploy-target-test@example.com"
  git -C "$repo" config commit.gpgsign false
}

commit_file() {
  local repo="$1"
  local path="$2"
  local content="$3"
  mkdir -p "$repo/$(dirname "$path")"
  printf '%s\n' "$content" > "$repo/$path"
  git -C "$repo" add -- "$path"
  git -C "$repo" commit -q -m "update ${path}"
}

run_resolve() {
  local stdout_file="$1"
  local stderr_file="$2"
  shift 2
  local rc=0
  env -u GITHUB_EVENT_NAME -u GITHUB_SHA -u GITHUB_EVENT_BEFORE \
    "$@" \
    bash "$RESOLVE_SH" >"$stdout_file" 2>"$stderr_file" || rc=$?
  return "$rc"
}

resolve_ok() {
  local expected="$1"
  local message="$2"
  shift 2
  local stdout_file="${TMP_DIR}/resolve.out"
  local stderr_file="${TMP_DIR}/resolve.err"
  local rc=0
  local actual=""

  run_resolve "$stdout_file" "$stderr_file" "$@" || rc=$?
  if [[ "$rc" -ne 0 ]]; then
    fail "${message}: resolver exited ${rc}. stderr: $(cat "$stderr_file")"
  fi
  actual="$(cat "$stdout_file")"
  assert_eq "$expected" "$actual" "$message"
}

resolve_fails() {
  local message="$1"
  shift
  local stdout_file="${TMP_DIR}/resolve-fail.out"
  local stderr_file="${TMP_DIR}/resolve-fail.err"
  local rc=0

  run_resolve "$stdout_file" "$stderr_file" "$@" || rc=$?
  if [[ "$rc" -eq 0 ]]; then
    fail "${message}: resolver unexpectedly succeeded with stdout [$(cat "$stdout_file")]"
  fi
}

# 1. workflow_dispatch preserves an explicit target and ignores git state.
resolve_ok "web" "workflow_dispatch target=web" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=web
resolve_ok "backend" "workflow_dispatch target=backend" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=backend
resolve_ok "all" "workflow_dispatch target=all" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=all
pass "workflow_dispatch preserves explicit web, backend, and all targets"

resolve_ok "backend" "workflow_dispatch empty target defaults to backend" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=
pass "workflow_dispatch defaults to backend when inputs.target is empty"

resolve_fails "workflow_dispatch rejects an invalid target" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=frontend
pass "workflow_dispatch fails for an invalid target"

# Even if a fake nginx change is described, dispatch must keep the chosen target.
resolve_ok "web" "workflow_dispatch ignores push SHAs" \
  EVENT_NAME=workflow_dispatch DISPATCH_TARGET=web \
  BEFORE_SHA=0000000000000000000000000000000000000000 \
  AFTER_SHA=ffffffffffffffffffffffffffffffffffffffff
pass "workflow_dispatch does not override the manual target from push SHAs"

# 2. Build a fixture repo with a backend-only commit and later trigger-path commits.
FIXTURE="${TMP_DIR}/repo"
git_init_repo "$FIXTURE"
commit_file "$FIXTURE" "src/main/java/com/lucasshao/blog/App.java" "class App {}"
BASE_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"

commit_file "$FIXTURE" "src/main/java/com/lucasshao/blog/web/PublicController.java" "class PublicController {}"
BACKEND_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"

resolve_ok "backend" "push changing only backend Java code" \
  EVENT_NAME=push BEFORE_SHA="$BASE_SHA" AFTER_SHA="$BACKEND_SHA" REPO_ROOT="$FIXTURE"
pass "push changing only src/main Java code resolves to backend"

commit_file "$FIXTURE" "deploy/aws/nginx.web.conf" "server { listen 80; }"
NGINX_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing nginx.web.conf" \
  EVENT_NAME=push BEFORE_SHA="$BACKEND_SHA" AFTER_SHA="$NGINX_SHA" REPO_ROOT="$FIXTURE"
pass "push changing deploy/aws/nginx.web.conf resolves to all"

commit_file "$FIXTURE" "deploy/aws/Dockerfile.web" "FROM nginx:alpine"
DOCKERFILE_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing Dockerfile.web" \
  EVENT_NAME=push BEFORE_SHA="$NGINX_SHA" AFTER_SHA="$DOCKERFILE_SHA" REPO_ROOT="$FIXTURE"
pass "push changing deploy/aws/Dockerfile.web resolves to all"

commit_file "$FIXTURE" "deploy/aws/docker-compose.prod.yml" "name: lucas-blog"
COMPOSE_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing docker-compose.prod.yml" \
  EVENT_NAME=push BEFORE_SHA="$DOCKERFILE_SHA" AFTER_SHA="$COMPOSE_SHA" REPO_ROOT="$FIXTURE"
pass "push changing deploy/aws/docker-compose.prod.yml resolves to all"

commit_file "$FIXTURE" ".github/workflows/deploy.yml" "name: Deploy"
WORKFLOW_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing deploy.yml" \
  EVENT_NAME=push BEFORE_SHA="$COMPOSE_SHA" AFTER_SHA="$WORKFLOW_SHA" REPO_ROOT="$FIXTURE"
pass "push changing .github/workflows/deploy.yml resolves to all"

commit_file "$FIXTURE" "deploy/aws/update.sh" "#!/usr/bin/env bash"
UPDATE_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing update.sh" \
  EVENT_NAME=push BEFORE_SHA="$WORKFLOW_SHA" AFTER_SHA="$UPDATE_SHA" REPO_ROOT="$FIXTURE"
pass "push changing deploy/aws/update.sh resolves to all"

commit_file "$FIXTURE" "deploy/aws/resolve-deploy-target.sh" "#!/usr/bin/env bash"
RESOLVE_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing resolve-deploy-target.sh" \
  EVENT_NAME=push BEFORE_SHA="$UPDATE_SHA" AFTER_SHA="$RESOLVE_SHA" REPO_ROOT="$FIXTURE"
pass "push changing deploy/aws/resolve-deploy-target.sh resolves to all"

# Mixed backend + frontend change still requires a full rebuild.
commit_file "$FIXTURE" "src/main/java/com/lucasshao/blog/App.java" "class App { int n = 1; }"
commit_file "$FIXTURE" "deploy/aws/nginx.web.conf" "server { listen 80; add_header Cache-Control no-cache; }"
MIXED_SHA="$(git -C "$FIXTURE" rev-parse HEAD)"
resolve_ok "all" "push changing backend Java and nginx.web.conf" \
  EVENT_NAME=push BEFORE_SHA="$RESOLVE_SHA" AFTER_SHA="$MIXED_SHA" REPO_ROOT="$FIXTURE"
pass "push changing backend code together with nginx.web.conf resolves to all"

# 3. Zero SHA, missing before SHA, and unknown SHA fall back to all.
ZERO_OUT="${TMP_DIR}/zero.out"
ZERO_ERR="${TMP_DIR}/zero.err"
zero_rc=0
run_resolve "$ZERO_OUT" "$ZERO_ERR" \
  EVENT_NAME=push \
  BEFORE_SHA=0000000000000000000000000000000000000000 \
  AFTER_SHA="$MIXED_SHA" \
  REPO_ROOT="$FIXTURE" || zero_rc=$?
if [[ "$zero_rc" -ne 0 ]]; then
  fail "zero before SHA should fall back to all, exit ${zero_rc}. stderr: $(cat "$ZERO_ERR")"
fi
assert_eq "all" "$(cat "$ZERO_OUT")" "zero before SHA fallback"
if ! grep -Fq "Falling back to target=all" "$ZERO_ERR"; then
  fail "zero before SHA fallback did not log the reason. stderr: $(cat "$ZERO_ERR")"
fi
pass "push with before=0000000000000000000000000000000000000000 falls back to all"

MISSING_BEFORE_OUT="${TMP_DIR}/missing-before.out"
MISSING_BEFORE_ERR="${TMP_DIR}/missing-before.err"
missing_before_rc=0
run_resolve "$MISSING_BEFORE_OUT" "$MISSING_BEFORE_ERR" \
  EVENT_NAME=push \
  BEFORE_SHA= \
  AFTER_SHA="$MIXED_SHA" \
  REPO_ROOT="$FIXTURE" || missing_before_rc=$?
if [[ "$missing_before_rc" -ne 0 ]]; then
  fail "missing before SHA should fall back to all, exit ${missing_before_rc}. stderr: $(cat "$MISSING_BEFORE_ERR")"
fi
assert_eq "all" "$(cat "$MISSING_BEFORE_OUT")" "missing before SHA fallback"
pass "push with a missing before SHA falls back to all"

UNKNOWN_SHA="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
UNKNOWN_OUT="${TMP_DIR}/unknown.out"
UNKNOWN_ERR="${TMP_DIR}/unknown.err"
unknown_rc=0
run_resolve "$UNKNOWN_OUT" "$UNKNOWN_ERR" \
  EVENT_NAME=push \
  BEFORE_SHA="$UNKNOWN_SHA" \
  AFTER_SHA="$MIXED_SHA" \
  REPO_ROOT="$FIXTURE" || unknown_rc=$?
if [[ "$unknown_rc" -ne 0 ]]; then
  fail "unknown before SHA should fall back to all, exit ${unknown_rc}. stderr: $(cat "$UNKNOWN_ERR")"
fi
assert_eq "all" "$(cat "$UNKNOWN_OUT")" "unknown before SHA fallback"
if ! grep -Fq "unknown or unreachable" "$UNKNOWN_ERR"; then
  fail "unknown before SHA fallback did not log that the commit was unreachable. stderr: $(cat "$UNKNOWN_ERR")"
fi
pass "push with an unknown/unreachable before SHA falls back to all"

# 4. Unexpected git failures must not be swallowed into a silent backend deploy.
resolve_fails "push without AFTER_SHA" \
  EVENT_NAME=push BEFORE_SHA="$BASE_SHA" REPO_ROOT="$FIXTURE"
pass "push without AFTER_SHA exits non-zero"

resolve_fails "push with unreachable AFTER_SHA" \
  EVENT_NAME=push BEFORE_SHA="$BASE_SHA" AFTER_SHA="$UNKNOWN_SHA" REPO_ROOT="$FIXTURE"
pass "push with an unreachable AFTER_SHA exits non-zero"

NONGIT="${TMP_DIR}/not-a-repo"
mkdir -p "$NONGIT"
resolve_fails "push outside a git work tree" \
  EVENT_NAME=push BEFORE_SHA="$BASE_SHA" AFTER_SHA="$BACKEND_SHA" REPO_ROOT="$NONGIT"
pass "push outside a git work tree exits non-zero"

resolve_fails "missing EVENT_NAME" \
  BEFORE_SHA="$BASE_SHA" AFTER_SHA="$BACKEND_SHA" REPO_ROOT="$FIXTURE"
pass "missing EVENT_NAME exits non-zero"

resolve_fails "unsupported EVENT_NAME" \
  EVENT_NAME=schedule REPO_ROOT="$FIXTURE"
pass "unsupported EVENT_NAME exits non-zero"

# Fault-inject git diff after both commits are known to exist.
REAL_GIT="$(command -v git)"
MOCK_BIN="${TMP_DIR}/bin"
mkdir -p "$MOCK_BIN"
cat > "${MOCK_BIN}/git" <<EOF
#!/usr/bin/env bash
set -euo pipefail
for arg in "\$@"; do
  if [[ "\$arg" == "diff" ]]; then
    printf 'injected git diff failure\n' >&2
    exit 42
  fi
done
exec "${REAL_GIT}" "\$@"
EOF
chmod +x "${MOCK_BIN}/git"

DIFF_FAIL_OUT="${TMP_DIR}/diff-fail.out"
DIFF_FAIL_ERR="${TMP_DIR}/diff-fail.err"
diff_fail_rc=0
PATH="${MOCK_BIN}:$PATH" run_resolve "$DIFF_FAIL_OUT" "$DIFF_FAIL_ERR" \
  EVENT_NAME=push \
  BEFORE_SHA="$BASE_SHA" \
  AFTER_SHA="$BACKEND_SHA" \
  REPO_ROOT="$FIXTURE" || diff_fail_rc=$?
if [[ "$diff_fail_rc" -eq 0 ]]; then
  fail "injected git diff failure should exit non-zero, stdout [$(cat "$DIFF_FAIL_OUT")]"
fi
if [[ "$diff_fail_rc" -ne 42 ]]; then
  fail "injected git diff failure should preserve exit code 42, got ${diff_fail_rc}. stderr: $(cat "$DIFF_FAIL_ERR")"
fi
if grep -Eq '^(web|backend|all)$' "$DIFF_FAIL_OUT"; then
  fail "injected git diff failure printed a deploy target: $(cat "$DIFF_FAIL_OUT")"
fi
if ! grep -Fq "git diff --name-only --no-renames" "$DIFF_FAIL_ERR"; then
  fail "injected git diff failure did not report the git diff error. stderr: $(cat "$DIFF_FAIL_ERR")"
fi
pass "injected git diff failure exits non-zero and does not print a target"

# 5. Workflow wiring: push to main is unfiltered, dispatch input remains, resolver is invoked.
if [[ ! -f "$DEPLOY_YML" ]]; then
  fail "missing ${DEPLOY_YML}"
fi
if grep -Eq '^[[:space:]]+paths:' "$DEPLOY_YML"; then
  fail "deploy.yml must not use on.push.paths; frontend and workflow changes have to trigger deploys"
fi
if ! grep -Fq "branches: [main]" "$DEPLOY_YML"; then
  fail "deploy.yml does not trigger on push to main"
fi
if ! grep -Fq "workflow_dispatch:" "$DEPLOY_YML"; then
  fail "deploy.yml is missing workflow_dispatch"
fi
if ! grep -Fq "fetch-depth: 0" "$DEPLOY_YML"; then
  fail "deploy.yml deploy checkout must use fetch-depth: 0"
fi
if ! grep -Fq "deploy/aws/resolve-deploy-target.sh" "$DEPLOY_YML"; then
  fail "deploy.yml does not invoke resolve-deploy-target.sh"
fi
if ! grep -Fq "inputs.target" "$DEPLOY_YML"; then
  fail "deploy.yml no longer reads workflow_dispatch inputs.target"
fi
if grep -Fq "inputs.target || 'backend'" "$DEPLOY_YML"; then
  fail "deploy.yml still defaults every push to target=backend"
fi
if ! grep -Fq "test-resolve-deploy-target.sh" "$DEPLOY_YML"; then
  fail "deploy.yml verify job does not run test-resolve-deploy-target.sh"
fi
if ! grep -Fq "test-resolve-deploy-target.sh" "$CI_YML"; then
  fail "ci.yml does not run test-resolve-deploy-target.sh"
fi
pass "deploy.yml and ci.yml wire unfiltered main pushes, dispatch input, full history, and resolver tests"

printf 'All resolve-deploy-target.sh regression tests passed.\n'
