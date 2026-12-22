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
gh api "repos/$repository/releases/tags/nightly" | jq -r --arg sha "$sha" '
  [.assets[] | select(.state == "uploaded") | "\(.name)#\(.label)"] as $uploaded
  | [("Tessera-nightly.apk", "Tessera-nightly.dmg", "Tessera-nightly-mapping.txt") | "\(.)#\(.) (\($sha))"] as $expected
  | select($expected - $uploaded == [])
  | $sha
'
