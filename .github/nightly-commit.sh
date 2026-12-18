#!/usr/bin/env bash
set -euo pipefail

die() { echo "nightly-commit: $*" >&2; exit 1; }
[ $# -eq 1 ] || die "usage: nightly-commit.sh <repository>"
repository=$1

script_dir=$(cd "$(dirname "$0")" && pwd)

status=0
"$script_dir/gh-exists.sh" "repos/$repository/releases/tags/nightly" || status=$?
if [ "$status" -eq 1 ]; then
  exit 0
elif [ "$status" -ne 0 ]; then
  exit "$status"
fi

sha=$(gh api "repos/$repository/git/ref/tags/nightly" --jq '.object.sha')
[[ $sha =~ ^[0-9a-f]{40}$ ]] || die "unexpected nightly commit SHA: $sha"
source "$script_dir/nightly-assets.sh"
nightly_assets_for "$sha"
gh api "repos/$repository/releases/tags/nightly" | jq -r --arg sha "$sha" --args '
  [.assets[] | select(.state == "uploaded") | "\(.name)#\(.label)"] as $uploaded
  | select($ARGS.positional - $uploaded == [])
  | $sha
' "${nightly_assets[@]}"
