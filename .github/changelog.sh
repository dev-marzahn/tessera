#!/usr/bin/env bash
set -euo pipefail

if [[ ${1:-} == --current ]]; then
    exec .github/git-cliff.sh --current --strip all
fi

TESSERA_CHANGELOG=1 .github/git-cliff.sh v100.1.0..HEAD "$@"
git show v100.1.0:CHANGELOG.md | sed -n '/^## 100\.1\.0 /,$p'
