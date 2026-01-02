#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MAIN_CLASS=${MAIN_CLASS:-}
GRADLE_CMD=${GRADLE_CMD:-gradle}

ARGS=()
for arg in "$@"; do
  ARGS+=("$arg")
done

join_args() {
  local out=()
  for arg in "$@"; do
    out+=("$(printf '%q' "$arg")")
  done
  echo "${out[*]}"
}

ARGS_STR=$(join_args "${ARGS[@]}")

if [[ -n "$MAIN_CLASS" ]]; then
  "$GRADLE_CMD" -p "$ROOT_DIR" run -PmainClass="$MAIN_CLASS" --args="$ARGS_STR"
else
  "$GRADLE_CMD" -p "$ROOT_DIR" run --args="$ARGS_STR"
fi
