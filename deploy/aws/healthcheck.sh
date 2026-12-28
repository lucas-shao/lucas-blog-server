#!/usr/bin/env bash
# Production availability probe for https://lucasshao.com.
# Exit 0 and skip the webhook when every check is healthy.
# Any anomaly is collected, POSTed once, and the script exits non-zero.
set -euo pipefail

HEALTHCHECK_HOME_URL="${HEALTHCHECK_HOME_URL:-https://lucasshao.com/}"
# Live public list is /api/v1/articles. /api/v1/posts returns 404 on production.
HEALTHCHECK_POSTS_URL="${HEALTHCHECK_POSTS_URL:-https://lucasshao.com/api/v1/articles}"
HEALTHCHECK_HEALTH_URL="${HEALTHCHECK_HEALTH_URL:-https://lucasshao.com/api/v1/health}"
HEALTHCHECK_ARTICLE_URL="${HEALTHCHECK_ARTICLE_URL:-https://lucasshao.com/articles/one-person-company-day-one}"
HEALTHCHECK_TLS_HOST="${HEALTHCHECK_TLS_HOST:-lucasshao.com}"
HEALTHCHECK_TLS_PORT="${HEALTHCHECK_TLS_PORT:-443}"
HEALTHCHECK_TLS_SERVERNAME="${HEALTHCHECK_TLS_SERVERNAME:-lucasshao.com}"
HEALTHCHECK_TLS_CACERT="${HEALTHCHECK_TLS_CACERT:-}"
HEALTHCHECK_TIMEOUT_SECONDS="${HEALTHCHECK_TIMEOUT_SECONDS:-10}"
HEALTHCHECK_SLOW_SECONDS="${HEALTHCHECK_SLOW_SECONDS:-5}"
HEALTHCHECK_TLS_MIN_DAYS="${HEALTHCHECK_TLS_MIN_DAYS:-15}"
HEALTHCHECK_GITHUB_API_URL="${HEALTHCHECK_GITHUB_API_URL:-https://api.github.com}"
HEALTHCHECK_SERVER_REPO="${HEALTHCHECK_SERVER_REPO:-lucas-shao/lucas-blog-server}"
HEALTHCHECK_WEB_REPO="${HEALTHCHECK_WEB_REPO:-lucas-shao/lucas-blog-web}"
HEALTHCHECK_DEPLOY_WORKFLOW="${HEALTHCHECK_DEPLOY_WORKFLOW:-deploy.yml}"
HEALTHCHECK_DEPLOY_BRANCH="${HEALTHCHECK_DEPLOY_BRANCH:-main}"
HEALTHCHECK_SERVICE="${HEALTHCHECK_SERVICE:-lucasshao.com}"
HEALTHCHECK_REPO="${HEALTHCHECK_REPO:-lucas-shao/lucas-blog-server}"
HEALTHCHECK_RUN_URL="${HEALTHCHECK_RUN_URL:-}"

WORKDIR=""
ANOMALY_FILE=""
ANOMALY_COUNT=0

cleanup() {
  if [[ -n "${WORKDIR}" && -d "${WORKDIR}" ]]; then
    rm -rf "${WORKDIR}"
  fi
}
trap cleanup EXIT

log() {
  printf '%s\n' "$*"
}

err() {
  printf '%s\n' "$*" >&2
}

need_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    err "Required command not found: $1"
    exit 1
  fi
}

json_escape_record() {
  python3 - "$1" "$2" "$3" <<'PY'
import json, sys
print(json.dumps({"check": sys.argv[1], "target": sys.argv[2], "detail": sys.argv[3]}, ensure_ascii=False))
PY
}

record_anomaly() {
  local check="$1"
  local target="$2"
  local detail="$3"
  json_escape_record "$check" "$target" "$detail" >> "${ANOMALY_FILE}"
  ANOMALY_COUNT=$((ANOMALY_COUNT + 1))
  err "ANOMALY [${check}] ${target}: ${detail}"
}

is_blank() {
  local value="${1:-}"
  [[ -z "${value//[[:space:]]/}" ]]
}

looks_like_gateway_error() {
  local body_file="$1"
  grep -Eiq '502 Bad Gateway|503 Service( Temporarily)? Unavailable|<title>[[:space:]]*50[23]|error code:[[:space:]]*50[23]' "${body_file}"
}

float_gt() {
  python3 - "$1" "$2" <<'PY'
import sys
left = float(sys.argv[1])
right = float(sys.argv[2])
sys.exit(0 if left > right else 1)
PY
}

http_get() {
  local url="$1"
  local body_file="$2"
  local meta_file="$3"
  local curl_rc=0
  : > "${body_file}"
  : > "${meta_file}"
  set +e
  curl -sS -m "${HEALTHCHECK_TIMEOUT_SECONDS}" \
    -o "${body_file}" \
    -w '%{http_code} %{time_total}' \
    -L \
    --max-redirs 5 \
    "${url}" > "${meta_file}"
  curl_rc=$?
  set -e
  printf '%s\n' "${curl_rc}"
}

parse_http_meta() {
  local meta_file="$1"
  local http_code time_total
  http_code="$(awk '{print $1}' "${meta_file}")"
  time_total="$(awk '{print $2}' "${meta_file}")"
  if [[ -z "${http_code}" ]]; then
    http_code="000"
  fi
  if [[ -z "${time_total}" ]]; then
    time_total="0"
  fi
  printf '%s %s\n' "${http_code}" "${time_total}"
}

check_slow() {
  local check="$1"
  local target="$2"
  local time_total="$3"
  if float_gt "${time_total}" "${HEALTHCHECK_SLOW_SECONDS}"; then
    record_anomaly "${check}" "${target}" "slow response: ${time_total}s exceeds ${HEALTHCHECK_SLOW_SECONDS}s"
  fi
}

check_homepage() {
  local body_file="${WORKDIR}/home.body"
  local meta_file="${WORKDIR}/home.meta"
  local curl_rc http_code time_total
  curl_rc="$(http_get "${HEALTHCHECK_HOME_URL}" "${body_file}" "${meta_file}")"
  read -r http_code time_total < <(parse_http_meta "${meta_file}")

  if [[ "${curl_rc}" -ne 0 ]]; then
    record_anomaly "homepage" "${HEALTHCHECK_HOME_URL}" "request failed (curl exit ${curl_rc}, HTTP ${http_code}, ${time_total}s)"
    return 0
  fi
  if [[ "${http_code}" != "200" ]]; then
    record_anomaly "homepage" "${HEALTHCHECK_HOME_URL}" "expected HTTP 200, got ${http_code}"
  fi
  if [[ ! -s "${body_file}" ]]; then
    record_anomaly "homepage" "${HEALTHCHECK_HOME_URL}" "empty response body"
  elif looks_like_gateway_error "${body_file}"; then
    record_anomaly "homepage" "${HEALTHCHECK_HOME_URL}" "response body looks like a 502/503 error page"
  fi
  check_slow "homepage" "${HEALTHCHECK_HOME_URL}" "${time_total}"
}

check_health() {
  local body_file="${WORKDIR}/health.body"
  local meta_file="${WORKDIR}/health.meta"
  local curl_rc http_code time_total parsed
  curl_rc="$(http_get "${HEALTHCHECK_HEALTH_URL}" "${body_file}" "${meta_file}")"
  read -r http_code time_total < <(parse_http_meta "${meta_file}")

  if [[ "${curl_rc}" -ne 0 ]]; then
    record_anomaly "health" "${HEALTHCHECK_HEALTH_URL}" "request failed (curl exit ${curl_rc}, HTTP ${http_code}, ${time_total}s)"
    return 0
  fi
  if [[ "${http_code}" != "200" ]]; then
    record_anomaly "health" "${HEALTHCHECK_HEALTH_URL}" "expected HTTP 200, got ${http_code}"
  fi

  set +e
  parsed="$(python3 - "${body_file}" <<'PY'
import json, sys
path = sys.argv[1]
try:
    with open(path, "r", encoding="utf-8") as fh:
        payload = json.load(fh)
except Exception as exc:
    print(f"invalid JSON: {exc}")
    sys.exit(2)
if not isinstance(payload, dict):
    print("JSON root is not an object")
    sys.exit(2)
code = payload.get("code")
data = payload.get("data")
status = data.get("status") if isinstance(data, dict) else None
problems = []
if code != "OK":
    problems.append(f'code is {code!r}, expected "OK"')
if status != "UP":
    problems.append(f'data.status is {status!r}, expected "UP"')
if problems:
    print("; ".join(problems))
    sys.exit(3)
print("ok")
PY
)"
  local parse_rc=$?
  set -e
  if [[ "${parse_rc}" -ne 0 ]]; then
    record_anomaly "health" "${HEALTHCHECK_HEALTH_URL}" "${parsed}"
  fi
  check_slow "health" "${HEALTHCHECK_HEALTH_URL}" "${time_total}"
}

check_posts() {
  local body_file="${WORKDIR}/posts.body"
  local meta_file="${WORKDIR}/posts.meta"
  local curl_rc http_code time_total parsed
  curl_rc="$(http_get "${HEALTHCHECK_POSTS_URL}" "${body_file}" "${meta_file}")"
  read -r http_code time_total < <(parse_http_meta "${meta_file}")

  if [[ "${curl_rc}" -ne 0 ]]; then
    record_anomaly "posts" "${HEALTHCHECK_POSTS_URL}" "request failed (curl exit ${curl_rc}, HTTP ${http_code}, ${time_total}s)"
    return 0
  fi
  if [[ "${http_code}" != "200" ]]; then
    record_anomaly "posts" "${HEALTHCHECK_POSTS_URL}" "expected HTTP 200, got ${http_code}"
  fi
  if [[ ! -s "${body_file}" ]]; then
    record_anomaly "posts" "${HEALTHCHECK_POSTS_URL}" "empty response body"
    return 0
  fi

  set +e
  parsed="$(python3 - "${body_file}" <<'PY'
import json, sys
path = sys.argv[1]
try:
    with open(path, "r", encoding="utf-8") as fh:
        raw = fh.read()
    if not raw.strip():
        print("empty JSON body")
        sys.exit(2)
    payload = json.loads(raw)
except Exception as exc:
    print(f"invalid JSON: {exc}")
    sys.exit(2)
if payload in (None, {}, []):
    print("JSON payload is empty")
    sys.exit(3)
print("ok")
PY
)"
  local parse_rc=$?
  set -e
  if [[ "${parse_rc}" -ne 0 ]]; then
    record_anomaly "posts" "${HEALTHCHECK_POSTS_URL}" "${parsed}"
  fi
}

check_article() {
  local body_file="${WORKDIR}/article.body"
  local meta_file="${WORKDIR}/article.meta"
  local curl_rc http_code time_total
  curl_rc="$(http_get "${HEALTHCHECK_ARTICLE_URL}" "${body_file}" "${meta_file}")"
  read -r http_code time_total < <(parse_http_meta "${meta_file}")

  if [[ "${curl_rc}" -ne 0 ]]; then
    record_anomaly "article" "${HEALTHCHECK_ARTICLE_URL}" "request failed (curl exit ${curl_rc}, HTTP ${http_code}, ${time_total}s)"
    return 0
  fi
  if [[ "${http_code}" != "200" ]]; then
    record_anomaly "article" "${HEALTHCHECK_ARTICLE_URL}" "expected HTTP 200, got ${http_code}"
  fi
  if [[ ! -s "${body_file}" ]]; then
    record_anomaly "article" "${HEALTHCHECK_ARTICLE_URL}" "empty response body"
  elif looks_like_gateway_error "${body_file}"; then
    record_anomaly "article" "${HEALTHCHECK_ARTICLE_URL}" "response body looks like a 502/503 error page"
  fi
}

check_tls() {
  local target="${HEALTHCHECK_TLS_HOST}:${HEALTHCHECK_TLS_PORT}"
  local pem_file="${WORKDIR}/tls.pem"
  local s_client_log="${WORKDIR}/tls.s_client.log"
  local openssl_args=(
    s_client
    -servername "${HEALTHCHECK_TLS_SERVERNAME}"
    -connect "${target}"
    -verify_hostname "${HEALTHCHECK_TLS_SERVERNAME}"
  )
  if [[ -n "${HEALTHCHECK_TLS_CACERT}" ]]; then
    openssl_args+=(-CAfile "${HEALTHCHECK_TLS_CACERT}")
  fi

  set +e
  echo | openssl "${openssl_args[@]}" > "${s_client_log}" 2>&1
  local s_client_rc=$?
  set -e

  if ! awk '/BEGIN CERTIFICATE/,/END CERTIFICATE/ { print }' "${s_client_log}" > "${pem_file}"; then
    record_anomaly "tls" "${target}" "failed to extract certificate from openssl s_client output"
    return 0
  fi
  if [[ ! -s "${pem_file}" ]]; then
    record_anomaly "tls" "${target}" "openssl s_client did not return a certificate (exit ${s_client_rc})"
    return 0
  fi

  local verify_line
  verify_line="$(grep -E 'Verify return code:' "${s_client_log}" | tail -n 1 || true)"
  if [[ "${verify_line}" != *"Verify return code: 0 (ok)"* ]]; then
    record_anomaly "tls" "${target}" "certificate is not valid: ${verify_line:-missing verify result}"
  fi

  set +e
  openssl x509 -in "${pem_file}" -noout -checkend 0 >/dev/null 2>&1
  local unexpired_rc=$?
  openssl x509 -in "${pem_file}" -noout -checkend "$((HEALTHCHECK_TLS_MIN_DAYS * 86400))" >/dev/null 2>&1
  local min_days_rc=$?
  local enddate
  enddate="$(openssl x509 -in "${pem_file}" -noout -enddate 2>/dev/null | sed 's/^notAfter=//')"
  set -e

  if [[ "${unexpired_rc}" -ne 0 ]]; then
    record_anomaly "tls" "${target}" "certificate is expired or not yet valid (notAfter=${enddate:-unknown})"
  elif [[ "${min_days_rc}" -ne 0 ]]; then
    record_anomaly "tls" "${target}" "certificate expires in fewer than ${HEALTHCHECK_TLS_MIN_DAYS} days (notAfter=${enddate:-unknown})"
  fi
}

github_api_get() {
  local url="$1"
  local token="$2"
  local body_file="$3"
  local meta_file="$4"
  local curl_rc=0
  local -a headers=(-H "Accept: application/vnd.github+json" -H "X-GitHub-Api-Version: 2022-11-28")
  if [[ -n "${token}" ]]; then
    headers+=(-H "Authorization: Bearer ${token}")
  fi
  : > "${body_file}"
  : > "${meta_file}"
  set +e
  curl -sS -m "${HEALTHCHECK_TIMEOUT_SECONDS}" \
    -o "${body_file}" \
    -w '%{http_code}' \
    "${headers[@]}" \
    "${url}" > "${meta_file}"
  curl_rc=$?
  set -e
  printf '%s\n' "${curl_rc}"
}

latest_completed_deploy() {
  local body_file="$1"
  python3 - "${body_file}" <<'PY'
import json, sys
path = sys.argv[1]
with open(path, "r", encoding="utf-8") as fh:
    payload = json.load(fh)
runs = payload.get("workflow_runs") if isinstance(payload, dict) else None
if not isinstance(runs, list):
    print("INVALID")
    sys.exit(2)
for run in runs:
    if isinstance(run, dict) and run.get("status") == "completed":
        conclusion = run.get("conclusion") or ""
        html_url = run.get("html_url") or ""
        run_id = run.get("id") or ""
        print(f"{conclusion}\t{html_url}\t{run_id}")
        sys.exit(0)
print("NONE")
sys.exit(3)
PY
}

check_deploy_repo() {
  local check="$1"
  local repo="$2"
  local token="$3"
  local permission_soft="$4"
  local url="${HEALTHCHECK_GITHUB_API_URL%/}/repos/${repo}/actions/workflows/${HEALTHCHECK_DEPLOY_WORKFLOW}/runs?branch=${HEALTHCHECK_DEPLOY_BRANCH}&per_page=20"
  local body_file="${WORKDIR}/${check}.body"
  local meta_file="${WORKDIR}/${check}.meta"
  local curl_rc http_code parsed parse_rc conclusion html_url run_id

  curl_rc="$(github_api_get "${url}" "${token}" "${body_file}" "${meta_file}")"
  http_code="$(tr -d '[:space:]' < "${meta_file}")"
  if [[ -z "${http_code}" ]]; then
    http_code="000"
  fi

  if [[ "${curl_rc}" -ne 0 ]]; then
    record_anomaly "${check}" "${repo}" "GitHub API request failed (curl exit ${curl_rc}, HTTP ${http_code})"
    return 0
  fi

  if [[ "${http_code}" == "401" || "${http_code}" == "403" || "${http_code}" == "404" ]]; then
    if [[ "${permission_soft}" == "1" ]]; then
      log "NOTE: cannot read ${repo} Deploy workflow runs (HTTP ${http_code})."
      log "NOTE: ${repo} is checked when it is public or when CROSS_REPO_GH_TOKEN can read its Actions."
      log "NOTE: this permission gap is logged on purpose and is not treated as a site outage."
      return 0
    fi
    record_anomaly "${check}" "${repo}" "GitHub API returned HTTP ${http_code} while reading Deploy workflow runs"
    return 0
  fi

  if [[ "${http_code}" != "200" ]]; then
    record_anomaly "${check}" "${repo}" "GitHub API returned HTTP ${http_code} while reading Deploy workflow runs"
    return 0
  fi

  set +e
  parsed="$(latest_completed_deploy "${body_file}")"
  parse_rc=$?
  set -e
  if [[ "${parse_rc}" -eq 2 ]]; then
    record_anomaly "${check}" "${repo}" "GitHub API response is not a workflow run list"
    return 0
  fi
  if [[ "${parse_rc}" -eq 3 || "${parsed}" == "NONE" ]]; then
    record_anomaly "${check}" "${repo}" "no completed Deploy workflow run found on ${HEALTHCHECK_DEPLOY_BRANCH}"
    return 0
  fi
  if [[ "${parse_rc}" -ne 0 ]]; then
    record_anomaly "${check}" "${repo}" "failed to parse GitHub Deploy workflow runs"
    return 0
  fi

  IFS=$'\t' read -r conclusion html_url run_id <<< "${parsed}"
  log "Latest completed Deploy run for ${repo}: conclusion=${conclusion} id=${run_id} ${html_url}"
  if [[ "${conclusion}" == "failure" || "${conclusion}" == "timed_out" ]]; then
    record_anomaly "${check}" "${repo}" "latest completed Deploy run conclusion is ${conclusion} (${html_url})"
  fi
}

check_deploys() {
  if is_blank "${GITHUB_TOKEN:-}"; then
    record_anomaly "deploy_server" "${HEALTHCHECK_SERVER_REPO}" "GITHUB_TOKEN is missing; cannot read Deploy workflow status"
  else
    check_deploy_repo "deploy_server" "${HEALTHCHECK_SERVER_REPO}" "${GITHUB_TOKEN}" "0"
  fi

  local web_token=""
  if ! is_blank "${CROSS_REPO_GH_TOKEN:-}"; then
    web_token="${CROSS_REPO_GH_TOKEN}"
  elif ! is_blank "${GITHUB_TOKEN:-}"; then
    web_token="${GITHUB_TOKEN}"
  fi
  check_deploy_repo "deploy_web" "${HEALTHCHECK_WEB_REPO}" "${web_token}" "1"
}

resolve_run_url() {
  if ! is_blank "${HEALTHCHECK_RUN_URL}"; then
    printf '%s\n' "${HEALTHCHECK_RUN_URL}"
    return 0
  fi
  if ! is_blank "${GITHUB_SERVER_URL:-}" && ! is_blank "${GITHUB_REPOSITORY:-}" && ! is_blank "${GITHUB_RUN_ID:-}"; then
    printf '%s/%s/actions/runs/%s\n' "${GITHUB_SERVER_URL}" "${GITHUB_REPOSITORY}" "${GITHUB_RUN_ID}"
    return 0
  fi
  printf '%s\n' "https://github.com/${HEALTHCHECK_REPO}/actions"
}

checked_at_utc8() {
  TZ=Asia/Shanghai date +%Y-%m-%dT%H:%M:%S+08:00
}

build_payload() {
  local payload_file="$1"
  python3 - "${ANOMALY_FILE}" "${payload_file}" \
    "${HEALTHCHECK_SERVICE}" "${HEALTHCHECK_REPO}" "$(checked_at_utc8)" "$(resolve_run_url)" <<'PY'
import json, sys
anomaly_path, payload_path, service, repo, checked_at, run_url = sys.argv[1:7]
anomalies = []
with open(anomaly_path, "r", encoding="utf-8") as fh:
    for line in fh:
        line = line.strip()
        if line:
            anomalies.append(json.loads(line))
payload = {
    "service": service,
    "repo": repo,
    "checkedAt": checked_at,
    "runUrl": run_url,
    "anomalies": anomalies,
}
with open(payload_path, "w", encoding="utf-8") as fh:
    json.dump(payload, fh, ensure_ascii=False)
    fh.write("\n")
PY
}

send_alert() {
  local payload_file="$1"
  if is_blank "${ALERT_WEBHOOK_URL:-}" || is_blank "${ALERT_WEBHOOK_SECRET:-}"; then
    err "ALERT_WEBHOOK_URL and ALERT_WEBHOOK_SECRET are required to send an anomaly alert."
    err "Refusing to swallow the webhook configuration error."
    return 1
  fi

  local response_file="${WORKDIR}/webhook.body"
  local curl_rc=0
  set +e
  curl --fail-with-body -sS -m 15 -X POST "${ALERT_WEBHOOK_URL}" \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer ${ALERT_WEBHOOK_SECRET}" \
    --data-binary @"${payload_file}" \
    -o "${response_file}"
  curl_rc=$?
  set -e
  if [[ "${curl_rc}" -ne 0 ]]; then
    err "Failed to POST anomaly alert to webhook (curl exit ${curl_rc})."
    if [[ -s "${response_file}" ]]; then
      err "Webhook response body:"
      cat "${response_file}" >&2
      printf '\n' >&2
    fi
    return 1
  fi
  log "Anomaly alert posted to webhook."
  return 0
}

main() {
  need_cmd curl
  need_cmd openssl
  need_cmd python3
  need_cmd awk
  need_cmd grep

  WORKDIR="$(mktemp -d)"
  ANOMALY_FILE="${WORKDIR}/anomalies.jsonl"
  : > "${ANOMALY_FILE}"

  log "Starting production healthcheck for ${HEALTHCHECK_SERVICE}"
  check_homepage
  check_health
  check_posts
  check_article
  check_tls
  check_deploys

  if [[ "${ANOMALY_COUNT}" -eq 0 ]]; then
    log "All health checks passed. Webhook was not called."
    exit 0
  fi

  local payload_file="${WORKDIR}/alert.json"
  build_payload "${payload_file}"
  log "Collected ${ANOMALY_COUNT} anomaly(ies)."

  local alert_rc=0
  set +e
  send_alert "${payload_file}"
  alert_rc=$?
  set -e
  if [[ "${alert_rc}" -ne 0 ]]; then
    err "Healthcheck found anomalies and failed to deliver the webhook alert."
    exit 1
  fi

  err "Healthcheck found anomalies; exiting non-zero after a successful webhook alert."
  exit 1
}

main "$@"
