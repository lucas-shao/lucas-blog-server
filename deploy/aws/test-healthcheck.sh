#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HEALTHCHECK_SH="${SCRIPT_DIR}/healthcheck.sh"
TMP_DIR="$(mktemp -d)"
MOCK_PID=""
TLS_GOOD_PID=""
TLS_SHORT_PID=""

cleanup() {
  local pid
  for pid in "${MOCK_PID}" "${TLS_GOOD_PID}" "${TLS_SHORT_PID}"; do
    if [[ -n "${pid}" ]] && kill -0 "${pid}" >/dev/null 2>&1; then
      kill "${pid}" >/dev/null 2>&1 || true
      wait "${pid}" >/dev/null 2>&1 || true
    fi
  done
  rm -rf "${TMP_DIR}"
}
trap cleanup EXIT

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
  if [[ "${actual}" != "${expected}" ]]; then
    fail "${message}: expected [${expected}] but got [${actual}]"
  fi
}

assert_file_empty() {
  local path="$1"
  local message="$2"
  if [[ -s "${path}" ]]; then
    fail "${message}: ${path} is not empty"
  fi
}

bash -n "${HEALTHCHECK_SH}"
pass "bash -n healthcheck.sh"
bash -n "${SCRIPT_DIR}/test-healthcheck.sh"
pass "bash -n test-healthcheck.sh"

if grep -nE 'set \+euo|ALERT_WEBHOOK_SECRET.*=.*echo|echo .*ALERT_WEBHOOK' "${HEALTHCHECK_SH}" >/dev/null; then
  fail "healthcheck.sh appears to print webhook secrets"
fi
pass "healthcheck.sh does not echo webhook secrets"

CERT_DIR="${TMP_DIR}/certs"
mkdir -p "${CERT_DIR}"
openssl req -x509 -newkey rsa:2048 -sha256 -days 365 -nodes \
  -subj "/CN=lucas-healthcheck-test-ca" \
  -keyout "${CERT_DIR}/ca.key" -out "${CERT_DIR}/ca.crt" >/dev/null 2>&1

make_cert() {
  local name="$1"
  local days="$2"
  openssl req -newkey rsa:2048 -nodes -subj "/CN=lucasshao.com" \
    -keyout "${CERT_DIR}/${name}.key" -out "${CERT_DIR}/${name}.csr" >/dev/null 2>&1
  cat > "${CERT_DIR}/${name}.ext" <<EOF
subjectAltName=DNS:lucasshao.com,IP:127.0.0.1
EOF
  openssl x509 -req -in "${CERT_DIR}/${name}.csr" -CA "${CERT_DIR}/ca.crt" -CAkey "${CERT_DIR}/ca.key" \
    -CAcreateserial -days "${days}" -sha256 -extfile "${CERT_DIR}/${name}.ext" \
    -out "${CERT_DIR}/${name}.crt" >/dev/null 2>&1
}

make_cert good 90
make_cert short 5
pass "generated test CA and TLS certificates"

MOCK_STATE="${TMP_DIR}/mock-state.json"
WEBHOOK_LOG="${TMP_DIR}/webhook.jsonl"
READY_FILE="${TMP_DIR}/mock.ready"
cat > "${MOCK_STATE}" <<'EOF'
{
  "home_status": 200,
  "home_body": "<html><body>lucas home</body></html>",
  "home_delay": 0,
  "health_status": 200,
  "health_body": "{\"code\":\"OK\",\"message\":\"OK\",\"data\":{\"status\":\"UP\"}}",
  "health_delay": 0,
  "posts_status": 200,
  "posts_body": "{\"code\":\"OK\",\"data\":{\"items\":[{\"slug\":\"one-person-company-day-one\"}]}}",
  "posts_delay": 0,
  "article_status": 200,
  "article_body": "<html><body>article body</body></html>",
  "article_delay": 0,
  "server_deploy_status": 200,
  "server_deploy_conclusion": "success",
  "web_deploy_status": 200,
  "web_deploy_conclusion": "success",
  "webhook_status": 200
}
EOF
: > "${WEBHOOK_LOG}"

python3 - "${MOCK_STATE}" "${WEBHOOK_LOG}" "${READY_FILE}" <<'PY' &
import json, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

state_path, webhook_log, ready_file = sys.argv[1:4]

def load_state():
    with open(state_path, "r", encoding="utf-8") as fh:
        return json.load(fh)

class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        return

    def _send(self, status, body, content_type="text/plain; charset=utf-8"):
        data = body.encode("utf-8") if isinstance(body, str) else body
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        state = load_state()
        path = urlparse(self.path).path
        mapping = {
            "/": ("home_status", "home_body", "home_delay", "text/html; charset=utf-8"),
            "/api/v1/health": ("health_status", "health_body", "health_delay", "application/json"),
            "/api/v1/articles": ("posts_status", "posts_body", "posts_delay", "application/json"),
            "/articles/one-person-company-day-one": ("article_status", "article_body", "article_delay", "text/html; charset=utf-8"),
        }
        if path in mapping:
            status_key, body_key, delay_key, content_type = mapping[path]
            delay = float(state.get(delay_key) or 0)
            if delay > 0:
                time.sleep(delay)
            self._send(int(state[status_key]), state[body_key], content_type)
            return
        if path.endswith("/actions/workflows/deploy.yml/runs"):
            if "/lucas-blog-web/" in path:
                status = int(state["web_deploy_status"])
                conclusion = state["web_deploy_conclusion"]
                repo = "lucas-shao/lucas-blog-web"
            else:
                status = int(state["server_deploy_status"])
                conclusion = state["server_deploy_conclusion"]
                repo = "lucas-shao/lucas-blog-server"
            if status != 200:
                self._send(status, json.dumps({"message": "denied"}), "application/json")
                return
            payload = {
                "total_count": 1,
                "workflow_runs": [
                    {
                        "id": 101,
                        "status": "completed",
                        "conclusion": conclusion,
                        "html_url": f"https://github.com/{repo}/actions/runs/101",
                        "head_branch": "main",
                    }
                ],
            }
            self._send(200, json.dumps(payload), "application/json")
            return
        self._send(404, "not found")

    def do_POST(self):
        state = load_state()
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length).decode("utf-8")
        if path != "/alert":
            self._send(404, "not found")
            return
        record = {
            "path": path,
            "authorization": self.headers.get("Authorization"),
            "content_type": self.headers.get("Content-Type"),
            "body": body,
        }
        with open(webhook_log, "a", encoding="utf-8") as fh:
            fh.write(json.dumps(record, ensure_ascii=False) + "\n")
        status = int(state.get("webhook_status") or 200)
        self._send(status, json.dumps({"ok": status < 400}), "application/json")

server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
with open(ready_file, "w", encoding="utf-8") as fh:
    fh.write(str(server.server_address[1]))
server.serve_forever()
PY
MOCK_PID=$!

for _ in $(seq 1 50); do
  if [[ -s "${READY_FILE}" ]]; then
    break
  fi
  sleep 0.1
done
[[ -s "${READY_FILE}" ]] || fail "mock HTTP server did not start"
MOCK_PORT="$(cat "${READY_FILE}")"
pass "mock HTTP server listening on ${MOCK_PORT}"

start_tls_server() {
  local cert_name="$1"
  local ready="$2"
  python3 - "${CERT_DIR}/${cert_name}.crt" "${CERT_DIR}/${cert_name}.key" "${ready}" <<'PY' &
import ssl, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

cert, key, ready_file = sys.argv[1:4]

class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        return
    def do_GET(self):
        body = b"tls-ok"
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

httpd = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(certfile=cert, keyfile=key)
httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
with open(ready_file, "w", encoding="utf-8") as fh:
    fh.write(str(httpd.server_address[1]))
httpd.serve_forever()
PY
}

TLS_GOOD_READY="${TMP_DIR}/tls-good.ready"
TLS_SHORT_READY="${TMP_DIR}/tls-short.ready"
start_tls_server good "${TLS_GOOD_READY}"
TLS_GOOD_PID=$!
start_tls_server short "${TLS_SHORT_READY}"
TLS_SHORT_PID=$!

for _ in $(seq 1 50); do
  if [[ -s "${TLS_GOOD_READY}" && -s "${TLS_SHORT_READY}" ]]; then
    break
  fi
  sleep 0.1
done
[[ -s "${TLS_GOOD_READY}" && -s "${TLS_SHORT_READY}" ]] || fail "mock TLS servers did not start"
TLS_GOOD_PORT="$(cat "${TLS_GOOD_READY}")"
TLS_SHORT_PORT="$(cat "${TLS_SHORT_READY}")"
pass "mock TLS servers listening on ${TLS_GOOD_PORT} and ${TLS_SHORT_PORT}"

write_state() {
  python3 - "${MOCK_STATE}" "$@" <<'PY'
import json, sys
path = sys.argv[1]
updates = dict(arg.split("=", 1) for arg in sys.argv[2:])
with open(path, "r", encoding="utf-8") as fh:
    state = json.load(fh)
for key, value in updates.items():
    if key.endswith("_status") or key.endswith("_delay") or key == "webhook_status":
        state[key] = float(value) if key.endswith("_delay") else int(value)
    else:
        state[key] = value
with open(path, "w", encoding="utf-8") as fh:
    json.dump(state, fh)
PY
}

reset_healthy_state() {
  cat > "${MOCK_STATE}" <<'EOF'
{
  "home_status": 200,
  "home_body": "<html><body>lucas home</body></html>",
  "home_delay": 0,
  "health_status": 200,
  "health_body": "{\"code\":\"OK\",\"message\":\"OK\",\"data\":{\"status\":\"UP\"}}",
  "health_delay": 0,
  "posts_status": 200,
  "posts_body": "{\"code\":\"OK\",\"data\":{\"items\":[{\"slug\":\"one-person-company-day-one\"}]}}",
  "posts_delay": 0,
  "article_status": 200,
  "article_body": "<html><body>article body</body></html>",
  "article_delay": 0,
  "server_deploy_status": 200,
  "server_deploy_conclusion": "success",
  "web_deploy_status": 200,
  "web_deploy_conclusion": "success",
  "webhook_status": 200
}
EOF
  : > "${WEBHOOK_LOG}"
}

run_healthcheck() {
  local tls_port="$1"
  shift
  local output_file="$1"
  shift
  set +e
  env \
    HEALTHCHECK_HOME_URL="http://127.0.0.1:${MOCK_PORT}/" \
    HEALTHCHECK_HEALTH_URL="http://127.0.0.1:${MOCK_PORT}/api/v1/health" \
    HEALTHCHECK_POSTS_URL="http://127.0.0.1:${MOCK_PORT}/api/v1/articles" \
    HEALTHCHECK_ARTICLE_URL="http://127.0.0.1:${MOCK_PORT}/articles/one-person-company-day-one" \
    HEALTHCHECK_TLS_HOST="127.0.0.1" \
    HEALTHCHECK_TLS_PORT="${tls_port}" \
    HEALTHCHECK_TLS_SERVERNAME="lucasshao.com" \
    HEALTHCHECK_TLS_CACERT="${CERT_DIR}/ca.crt" \
    HEALTHCHECK_TIMEOUT_SECONDS="5" \
    HEALTHCHECK_SLOW_SECONDS="1" \
    HEALTHCHECK_TLS_MIN_DAYS="15" \
    HEALTHCHECK_GITHUB_API_URL="http://127.0.0.1:${MOCK_PORT}" \
    HEALTHCHECK_RUN_URL="https://github.com/lucas-shao/lucas-blog-server/actions/runs/999" \
    GITHUB_TOKEN="test-github-token" \
    ALERT_WEBHOOK_URL="http://127.0.0.1:${MOCK_PORT}/alert" \
    ALERT_WEBHOOK_SECRET="test-webhook-secret" \
    "$@" \
    bash "${HEALTHCHECK_SH}" > "${output_file}" 2>&1
  local rc=$?
  set -e
  printf '%s\n' "${rc}"
}

# 1. Healthy path: exit 0 and do not call the webhook.
reset_healthy_state
HEALTHY_OUT="${TMP_DIR}/healthy.out"
HEALTHY_RC="$(run_healthcheck "${TLS_GOOD_PORT}" "${HEALTHY_OUT}")"
assert_eq "0" "${HEALTHY_RC}" "healthy run exit code"
assert_file_empty "${WEBHOOK_LOG}" "healthy run must not POST the webhook"
grep -q "Webhook was not called" "${HEALTHY_OUT}" || fail "healthy run did not log that webhook was skipped"
if grep -q "test-webhook-secret" "${HEALTHY_OUT}"; then
  fail "healthy run printed the webhook secret"
fi
pass "healthy checks skip webhook and exit 0"

# 2. Combined fault injection collects every anomaly and posts a valid payload.
reset_healthy_state
write_state \
  home_status=500 \
  home_body="internal error" \
  home_delay=1.5 \
  health_body="{not-json" \
  posts_body="{bad-json" \
  article_status=200 \
  article_body="<html><title>502 Bad Gateway</title></html>" \
  server_deploy_conclusion=failure \
  web_deploy_conclusion=timed_out
FAULT_OUT="${TMP_DIR}/fault.out"
FAULT_RC="$(run_healthcheck "${TLS_SHORT_PORT}" "${FAULT_OUT}")"
assert_eq "1" "${FAULT_RC}" "fault injection exit code"
[[ -s "${WEBHOOK_LOG}" ]] || fail "fault injection did not POST the webhook"
python3 - "${WEBHOOK_LOG}" <<'PY'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as fh:
    lines = [line for line in fh if line.strip()]
if len(lines) != 1:
    raise SystemExit(f"expected exactly one webhook POST, got {len(lines)}")
record = json.loads(lines[0])
if record.get("authorization") != "Bearer test-webhook-secret":
    raise SystemExit(f"unexpected Authorization header: {record.get('authorization')!r}")
content_type = record.get("content_type") or ""
if "application/json" not in content_type:
    raise SystemExit(f"unexpected Content-Type: {content_type!r}")
payload = json.loads(record["body"])
for key in ("service", "repo", "checkedAt", "runUrl", "anomalies"):
    if key not in payload:
        raise SystemExit(f"missing payload field {key}")
if payload["service"] != "lucasshao.com":
    raise SystemExit("service mismatch")
if payload["repo"] != "lucas-shao/lucas-blog-server":
    raise SystemExit("repo mismatch")
if not str(payload["checkedAt"]).endswith("+08:00"):
    raise SystemExit(f"checkedAt is not UTC+8 ISO-8601: {payload['checkedAt']}")
if payload["runUrl"] != "https://github.com/lucas-shao/lucas-blog-server/actions/runs/999":
    raise SystemExit("runUrl mismatch")
checks = {item["check"] for item in payload["anomalies"]}
required = {"homepage", "health", "posts", "article", "tls", "deploy_server", "deploy_web"}
missing = required - checks
if missing:
    raise SystemExit(f"missing anomaly checks: {sorted(missing)}; got {sorted(checks)}")
details = " ".join(item["detail"] for item in payload["anomalies"] if item["check"] == "homepage")
if "slow response" not in details:
    raise SystemExit(f"homepage slow response was not collected: {details}")
for item in payload["anomalies"]:
    for key in ("check", "target", "detail"):
        if not item.get(key):
            raise SystemExit(f"anomaly missing {key}: {item}")
print("payload-ok")
PY
if grep -q "test-webhook-secret" "${FAULT_OUT}"; then
  fail "fault injection printed the webhook secret"
fi
pass "fault injection collects all anomalies and posts authorized JSON"

# 3. Missing webhook secret must fail loudly.
reset_healthy_state
write_state home_status=500 home_body="boom"
MISSING_OUT="${TMP_DIR}/missing.out"
MISSING_RC="$(run_healthcheck "${TLS_GOOD_PORT}" "${MISSING_OUT}" ALERT_WEBHOOK_SECRET=)"
assert_eq "1" "${MISSING_RC}" "missing webhook secret exit code"
assert_file_empty "${WEBHOOK_LOG}" "missing secret must not POST the webhook"
grep -q "ALERT_WEBHOOK_URL and ALERT_WEBHOOK_SECRET are required" "${MISSING_OUT}" \
  || fail "missing secret did not print a clear error"
pass "missing webhook secret exits non-zero without swallowing the error"

# 4. Webhook HTTP 500 must fail loudly.
reset_healthy_state
write_state home_status=500 home_body="boom" webhook_status=500
WEBHOOK_FAIL_OUT="${TMP_DIR}/webhook-fail.out"
WEBHOOK_FAIL_RC="$(run_healthcheck "${TLS_GOOD_PORT}" "${WEBHOOK_FAIL_OUT}")"
assert_eq "1" "${WEBHOOK_FAIL_RC}" "webhook 500 exit code"
grep -q "Failed to POST anomaly alert to webhook" "${WEBHOOK_FAIL_OUT}" \
  || fail "webhook 500 did not print a clear error"
pass "webhook HTTP 500 exits non-zero without swallowing the error"

# 5. Unreadable web repo is logged, not treated as a silent skip or a healthy-day alert.
reset_healthy_state
write_state web_deploy_status=403
WEB_PERM_OUT="${TMP_DIR}/web-perm.out"
WEB_PERM_RC="$(run_healthcheck "${TLS_GOOD_PORT}" "${WEB_PERM_OUT}")"
assert_eq "0" "${WEB_PERM_RC}" "web permission gap exit code"
assert_file_empty "${WEBHOOK_LOG}" "web permission gap must not POST the webhook"
grep -q "cannot read lucas-shao/lucas-blog-web Deploy workflow runs (HTTP 403)" "${WEB_PERM_OUT}" \
  || fail "web permission gap was not logged clearly"
pass "lucas-blog-web 403 is logged and does not create a healthy-day alert"

pass "all healthcheck regression tests passed"
