#!/usr/bin/env bash
set -euo pipefail

die() { echo "publish: $*" >&2; exit 2; }
[ $# -ge 5 ] || die "usage: publish.sh <owner/repo> <canary|nightly> <commit> <title> <notes file> [asset...]"
repository=$1
channel=$2
commit=$3
title=$4
notes_file=$5
shift 5

[[ $channel =~ ^(canary|nightly)$ ]] || die "invalid channel: $channel"
[[ $commit =~ ^[0-9a-f]{40}$ ]] || die "invalid commit: $commit"
[ -f "$notes_file" ] || die "notes file not found: $notes_file"

labelled_assets=()
asset_names=()
for asset in "$@"; do
  [ -f "$asset" ] || die "asset not found: $asset"
  name=${asset##*/}
  [[ $asset != *'#'* && $name != *[[:cntrl:]]* ]] || die "unsupported asset path: $asset"
  for existing in ${asset_names[@]+"${asset_names[@]}"}; do
    [ "$existing" != "$name" ] || die "duplicate asset: $name"
  done
  asset_names+=("$name")
  labelled_assets+=("$asset#$name ($commit)")
done

script_dir=$(cd "$(dirname "$0")" && pwd)
releases="repos/$repository/releases"
refs="repos/$repository/git/refs"
"$script_dir/recover.sh" "$repository" "$channel"
previous=$("$script_dir/previous.sh" "$repository" "$channel")
status=0
release=$("$script_dir/gh-get.sh" "$releases/tags/$channel") || status=$?
case $status in
  0) old_id=$(jq -er '.id | numbers' <<<"$release") ;;
  1) old_id='' ;;
  *) exit "$status" ;;
esac

stage="$channel-stage-$(uuidgen)"
draft=$(gh api --method POST "$releases" -f "tag_name=$stage" -f "target_commitish=$commit" \
  -F draft=true -F prerelease=true -f "name=$title" -F "body=@$notes_file" --jq '.id')
[[ $draft =~ ^[0-9]+$ ]] || die 'missing draft id'

move_tag() {
  gh api --method PATCH "$refs/tags/$channel" -f "sha=$1" -F force=true >/dev/null
}

promote() {
  gh api --method PATCH "$releases/$1" -f "tag_name=$channel" -F draft=false -f make_latest=false >/dev/null
}

retired=false
moved=false
rollback() {
  set +e
  if "$moved"; then
    if [ -n "$previous" ]; then
      move_tag "$previous" || echo '::error::Failed to restore tag' >&2
    else
      gh api --method DELETE "$refs/tags/$channel" || echo '::error::Failed to remove tag' >&2
    fi
  fi
  if "$retired"; then
    promote "$old_id" || echo "::error::Failed to restore release $old_id" >&2
  fi
  gh api --method DELETE "$releases/$draft" || echo "::warning::Draft $draft remains" >&2
}
trap rollback EXIT

if [ $# -gt 0 ]; then
  gh release upload "$stage" --repo "$repository" -- "${labelled_assets[@]}"
fi
inventory=$(gh api "$releases/$draft")
expected=$(printf '%s\n' ${asset_names[@]+"${asset_names[@]}"} | jq -Rsc 'split("\n") | map(select(length > 0)) | sort')
jq -e --argjson expected "$expected" --arg sha "$commit" '
  (.assets | map(.name) | sort) == $expected and
  all(.assets[]; .state == "uploaded" and .label == "\(.name) (\($sha))")
' <<<"$inventory" >/dev/null || die 'draft assets do not match the build'

if [ -n "$old_id" ]; then
  [[ $previous =~ ^[0-9a-f]{40}$ ]] || die 'published release has no channel tag'
  gh api --method PATCH "$releases/$old_id" -F draft=true -f "tag_name=$stage-old" \
    -f "target_commitish=$previous" >/dev/null
  retired=true
fi
if [ -n "$previous" ]; then
  move_tag "$commit"
else
  gh api --method POST "$refs" -f "ref=refs/tags/$channel" -f "sha=$commit" >/dev/null
fi
moved=true
promote "$draft"
trap - EXIT
if "$retired"; then
  gh api --method DELETE "$releases/$old_id" || echo "::warning::Superseded draft $old_id remains"
fi
