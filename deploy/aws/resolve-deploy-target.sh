#!/usr/bin/env bash
set -euo pipefail

# Resolve the Lightsail deploy target for GitHub Actions.
# Prints exactly one of: web, backend, all
#
# Environment:
#   EVENT_NAME        GitHub event name (push or workflow_dispatch)
#   DISPATCH_TARGET   workflow_dispatch inputs.target (web|backend|all)
#   BEFORE_SHA        github.event.before for push events
#   AFTER_SHA         github.sha for push events
#   REPO_ROOT         git checkout used to diff the push range (default: cwd)

ZERO_SHA="0000000000000000000000000000000000000000"

ALL_TRIGGER_PATHS=(
  "deploy/aws/nginx.web.conf"
  "deploy/aws/Dockerfile.web"
  "deploy/aws/docker-compose.prod.yml"
  "deploy/aws/update.sh"
  "deploy/aws/resolve-deploy-target.sh"
  ".github/workflows/deploy.yml"
)

err() {
  printf '%s\n' "$*" >&2
}

usage() {
  cat <<'EOF'
Usage: EVENT_NAME=push|workflow_dispatch [DISPATCH_TARGET=web|backend|all] \
         [BEFORE_SHA=<sha>] [AFTER_SHA=<sha>] [REPO_ROOT=<path>] \
         resolve-deploy-target.sh

Prints the deploy target to stdout.
EOF
}

is_valid_target() {
  case "$1" in
    web|backend|all)
      return 0
      ;;
    *)
      return 1
      ;;
  esac
}

is_blank() {
  [[ -z "${1:-}" ]]
}

is_zero_sha() {
  [[ "${1:-}" == "$ZERO_SHA" ]]
}

git_in_repo() {
  git -C "$REPO_ROOT" "$@"
}

# Look up a commit without putting git in a caller-side ||/if list that would
# hide unexpected git failures. Missing objects return 1. Other git errors
# keep their original non-zero status.
lookup_commit() {
  local sha="$1"
  local output=""
  local rc=0

  output="$(git_in_repo rev-parse --verify --quiet "${sha}^{commit}")" || rc=$?
  if [[ "$rc" -eq 0 ]]; then
    if is_blank "$output"; then
      err "git rev-parse succeeded for ${sha} but printed no commit id."
      return 1
    fi
    printf '%s' "$output"
    return 0
  fi
  if [[ "$rc" -eq 1 ]]; then
    return 1
  fi
  err "git rev-parse failed for ${sha} with exit code ${rc}."
  return "$rc"
}

commit_exists() {
  local sha="$1"
  local resolved=""
  local rc=0

  resolved="$(lookup_commit "$sha")" || rc=$?
  if [[ "$rc" -eq 0 ]]; then
    return 0
  fi
  if [[ "$rc" -eq 1 ]]; then
    return 1
  fi
  return "$rc"
}

ensure_git_repo() {
  local inside=""
  local rc=0

  inside="$(git_in_repo rev-parse --is-inside-work-tree)" || rc=$?
  if [[ "$rc" -ne 0 ]]; then
    err "Not a git work tree: ${REPO_ROOT} (git rev-parse exit ${rc})."
    return "$rc"
  fi
  if [[ "$inside" != "true" ]]; then
    err "Not a git work tree: ${REPO_ROOT}"
    return 1
  fi
}

origin_remote_url() {
  local url=""
  local rc=0

  url="$(git_in_repo remote get-url origin)" || rc=$?
  if [[ "$rc" -eq 0 ]]; then
    printf '%s' "$url"
    return 0
  fi
  return "$rc"
}

try_fetch_commit() {
  local sha="$1"
  local url=""
  local url_rc=0
  local fetch_rc=0

  url="$(origin_remote_url)" || url_rc=$?
  if [[ "$url_rc" -ne 0 ]]; then
    err "No usable git remote named origin (git remote get-url exit ${url_rc}); cannot fetch ${sha}."
    return 0
  fi
  if is_blank "$url"; then
    err "Git remote origin has an empty URL; cannot fetch ${sha}."
    return 0
  fi

  git_in_repo fetch --no-tags origin "$sha" || fetch_rc=$?
  if [[ "$fetch_rc" -ne 0 ]]; then
    err "git fetch origin ${sha} failed with exit code ${fetch_rc}."
  fi
}

path_triggers_all() {
  local changed="$1"
  local trigger=""
  for trigger in "${ALL_TRIGGER_PATHS[@]}"; do
    if [[ "$changed" == "$trigger" ]]; then
      return 0
    fi
  done
  return 1
}

resolve_dispatch_target() {
  local target="${DISPATCH_TARGET:-}"
  if is_blank "$target"; then
    target="backend"
  fi
  if ! is_valid_target "$target"; then
    err "Invalid workflow_dispatch target: ${target}"
    return 1
  fi
  printf '%s\n' "$target"
}

fallback_all() {
  local reason="$1"
  err "${reason} Falling back to target=all."
  printf '%s\n' "all"
}

resolve_repo_root() {
  if is_blank "${REPO_ROOT:-}"; then
    REPO_ROOT="$(pwd)"
  fi
}

resolve_push_target() {
  local before="${BEFORE_SHA:-}"
  local after="${AFTER_SHA:-}"
  local changed_files=""
  local diff_rc=0
  local path=""
  local saw_all=0
  local exists_rc=0

  resolve_repo_root
  ensure_git_repo

  if is_blank "$after"; then
    err "AFTER_SHA is required for push events."
    return 1
  fi

  exists_rc=0
  commit_exists "$after" || exists_rc=$?
  if [[ "$exists_rc" -eq 1 ]]; then
    err "AFTER_SHA ${after} is not a reachable commit in ${REPO_ROOT}."
    return 1
  fi
  if [[ "$exists_rc" -ne 0 ]]; then
    return "$exists_rc"
  fi

  if is_blank "$before" || is_zero_sha "$before"; then
    fallback_all "Push before SHA is missing or the zero SHA (${ZERO_SHA})."
    return 0
  fi

  exists_rc=0
  commit_exists "$before" || exists_rc=$?
  if [[ "$exists_rc" -ne 0 && "$exists_rc" -ne 1 ]]; then
    return "$exists_rc"
  fi
  if [[ "$exists_rc" -eq 1 ]]; then
    err "Push before SHA ${before} is not present locally; attempting to fetch it."
    try_fetch_commit "$before"
    exists_rc=0
    commit_exists "$before" || exists_rc=$?
    if [[ "$exists_rc" -ne 0 && "$exists_rc" -ne 1 ]]; then
      return "$exists_rc"
    fi
  fi

  if [[ "$exists_rc" -eq 1 ]]; then
    fallback_all "Push before SHA ${before} is unknown or unreachable."
    return 0
  fi

  # --no-renames reports both sides of a rename so a moved trigger path still matches.
  changed_files="$(git_in_repo diff --name-only --no-renames "$before" "$after")" || diff_rc=$?
  if [[ "$diff_rc" -ne 0 ]]; then
    err "git diff --name-only --no-renames ${before} ${after} failed with exit code ${diff_rc}."
    return "$diff_rc"
  fi

  if is_blank "$changed_files"; then
    printf '%s\n' "backend"
    return 0
  fi

  while IFS= read -r path || [[ -n "$path" ]]; do
    if is_blank "$path"; then
      continue
    fi
    if path_triggers_all "$path"; then
      saw_all=1
      break
    fi
  done <<< "$changed_files"

  if [[ "$saw_all" -eq 1 ]]; then
    printf '%s\n' "all"
  else
    printf '%s\n' "backend"
  fi
}

resolve_deploy_target() {
  local event_name="${EVENT_NAME:-${GITHUB_EVENT_NAME:-}}"

  case "$event_name" in
    workflow_dispatch)
      resolve_dispatch_target
      ;;
    push)
      resolve_push_target
      ;;
    "")
      err "EVENT_NAME is required."
      usage >&2
      return 1
      ;;
    *)
      err "Unsupported EVENT_NAME: ${event_name}"
      return 1
      ;;
  esac
}

main() {
  if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    usage
    return 0
  fi
  if [[ $# -gt 0 ]]; then
    err "Unknown argument: $1"
    usage >&2
    return 1
  fi
  resolve_deploy_target
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
