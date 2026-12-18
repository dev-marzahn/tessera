#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 1 ] || { echo "last-stable: usage: last-stable.sh <commit>" >&2; exit 2; }
commit=$1

stable_tag=$(git tag --merged "$commit" --list 'v*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1 || true)
[ -n "$stable_tag" ] || { echo "last-stable: no v<X.Y.Z> tag is reachable from $commit" >&2; exit 1; }
echo "$stable_tag"
