#!/usr/bin/env bash
set -euo pipefail

die() { echo "publish-prerelease: $*" >&2; exit 1; }
[ $# -ge 5 ] || die "usage: publish-prerelease.sh <tag> <commit> <repository> <title> <notes-file> [asset...]"
tag=$1
commit=$2
repository=$3
title=$4
notes_file=$5
shift 5

[[ $tag =~ ^[A-Za-z0-9._-]+$ ]] || die "invalid tag: $tag"
[[ $commit =~ ^[0-9a-f]{40}$ ]] || die "commit must be a 40-character SHA, not $commit"
[ -f "$notes_file" ] || die "notes file not found: $notes_file"
for asset in "$@"; do
  [ -f "${asset%%#*}" ] || die "asset not found: $asset"
done

script_dir=$(cd "$(dirname "$0")" && pwd)

tag_status=0
"$script_dir/gh-exists.sh" "repos/$repository/git/ref/tags/$tag" || tag_status=$?
if [ "$tag_status" -eq 0 ]; then
  gh api --method PATCH "repos/$repository/git/refs/tags/$tag" -f "sha=$commit" -F force=true >/dev/null
elif [ "$tag_status" -eq 1 ]; then
  gh api --method POST "repos/$repository/git/refs" -f "ref=refs/tags/$tag" -f "sha=$commit" >/dev/null
else
  exit "$tag_status"
fi

release_status=0
"$script_dir/gh-exists.sh" "repos/$repository/releases/tags/$tag" || release_status=$?
if [ "$release_status" -eq 0 ]; then
  gh release edit "$tag" \
    --repo "$repository" \
    --target "$commit" \
    --prerelease \
    --latest=false \
    --title "$title" \
    --notes-file "$notes_file"
  if [ $# -gt 0 ]; then
    gh release upload "$tag" --repo "$repository" --clobber "$@"
  fi
elif [ "$release_status" -eq 1 ]; then
  gh release create "$tag" \
    --repo "$repository" \
    --verify-tag \
    --prerelease \
    --latest=false \
    --title "$title" \
    --notes-file "$notes_file" \
    "$@"
else
  exit "$release_status"
fi
