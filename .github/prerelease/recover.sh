#!/usr/bin/env bash
set -euo pipefail

[ $# -eq 2 ] || { echo 'usage: recover.sh <owner/repo> <canary|nightly>' >&2; exit 2; }
channel=$2
[[ $channel =~ ^(canary|nightly)$ ]] || exit 2
script_dir=$(cd "$(dirname "$0")" && pwd)
releases="repos/$1/releases"

status=0
"$script_dir/gh-get.sh" "$releases/tags/$channel" >/dev/null || status=$?
[ "$status" -eq 1 ] || exit "$status"

pages=$(gh api --paginate --slurp "$releases?per_page=100")
backup=$(jq -r --arg channel "$channel" '
  [ .[][] | select(.draft and .prerelease and
      (.tag_name | test("^" + $channel + "-stage-[0-9a-fA-F-]{36}-old$"))) ] |
  if length > 1 then error("ambiguous retired releases")
  else .[] | [.id, .target_commitish] | @tsv end
' <<<"$pages")
[ -n "$backup" ] || exit 0
read -r id sha <<<"$backup"
[[ $id =~ ^[0-9]+$ && $sha =~ ^[0-9a-f]{40}$ ]] || { echo 'Invalid retired release' >&2; exit 2; }
gh api --method PATCH "repos/$1/git/refs/tags/$channel" -f "sha=$sha" -F force=true >/dev/null
gh api --method PATCH "$releases/$id" -f "tag_name=$channel" -F draft=false -f make_latest=false >/dev/null
