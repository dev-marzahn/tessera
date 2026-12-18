#!/usr/bin/env bash
set -euo pipefail

die() { echo "nightly-check: $*" >&2; exit 1; }
[ $# -eq 2 ] || die "usage: nightly-check.sh <commit> <repository>"
commit=$1
repository=$2

[[ $commit =~ ^[0-9a-f]{40}$ ]] || die "commit must be a 40-character SHA, not $commit"

script_dir=$(cd "$(dirname "$0")" && pwd)
nightly_sha=$("$script_dir/nightly-commit.sh" "$repository")

if [ -n "$nightly_sha" ] && [ "$nightly_sha" = "$commit" ]; then
  should_run=false
  summary="Nightly skipped: \`main\` (\`${commit}\`) is already published as \`nightly\`."
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    printf '%s\n' "$summary" >>"$GITHUB_STEP_SUMMARY"
  fi
  printf '%s\n' "$summary" >&2
else
  should_run=true
fi

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  printf 'should_run=%s\n' "$should_run" >>"$GITHUB_OUTPUT"
fi
printf 'should_run=%s\n' "$should_run"
