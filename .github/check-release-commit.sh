#!/usr/bin/env bash
set -euo pipefail

die() { echo "::error::$*" >&2; exit 1; }
[ $# -eq 2 ] || die "usage: check-release-commit.sh <commit> <repository>"
commit=$1
repository=$2

[[ $commit =~ ^[0-9a-f]{40}$ ]] || die "commit must be a 40-character SHA, not $commit"

script_dir=$(cd "$(dirname "$0")" && pwd)
nightly_sha=$("$script_dir/nightly-commit.sh" "$repository")

[ -n "$nightly_sha" ] || die "No green nightly release exists yet; wait for the nightly workflow to publish one before tagging."
[ "$commit" = "$nightly_sha" ] || die "Commit $commit was not published by a green nightly. Latest green nightly commit: $nightly_sha"

printf 'Commit %s matches the latest green nightly (%s).\n' "$commit" "$nightly_sha"
