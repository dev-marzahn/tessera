#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "gh-exists: usage: gh-exists.sh <endpoint>" >&2; exit 2; }
endpoint=$1

out_file=$(mktemp)
err_file=$(mktemp)
trap 'rm -f "$out_file" "$err_file"' EXIT

if gh api --include "$endpoint" >"$out_file" 2>"$err_file"; then
  exit 0
fi

status_line=$(head -n 1 "$out_file" | tr -d '\r')
if [[ $status_line =~ ^HTTP/[0-9.]+\ 404(\ |$) ]]; then
  exit 1
fi

cat "$err_file" >&2
exit 2
