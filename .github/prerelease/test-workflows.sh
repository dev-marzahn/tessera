#!/usr/bin/env bash
set -euo pipefail

step() {
  python3 -I -c '
import sys, yaml
path, job, key = sys.argv[1:]
with open(path) as workflow:
    steps = yaml.safe_load(workflow)["jobs"][job]["steps"]
body, = [s["run"] for s in steps if key in (s.get("id"), s.get("name"))]
print(body)' ".github/workflows/$1.yml" "$2" "$3"
}

version=$(step prerelease-version version version)
previous=$(step publish-prerelease publish previous)
notes=$(step publish-prerelease publish 'Write the notes')
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export SCRIPTS="$work/.prerelease/workflows/.github/prerelease"
export GITHUB_OUTPUT="$work/output" GITHUB_STEP_SUMMARY="$work/summary"
export RUNNER_TEMP="$work" NOTES_FILE="$work/notes" ASSETS_DIR="$work/assets"
export CHANNEL=nightly GITHUB_SHA=abc1234 GITHUB_REPOSITORY=o/r ASSETS_ARTIFACT=build EXTRA_NOTES=''
mkdir -p "$SCRIPTS" "$ASSETS_DIR"
cp .github/prerelease/*.sh "$SCRIPTS/"
cd "$work"
export PATH="$work:$PATH"
ln -s /usr/bin/false gh
ln -sf /usr/bin/false "$SCRIPTS/version.sh"
ln -sf /usr/bin/true "$SCRIPTS/notes.sh"

failed=0
reject() {
  if bash -e -c "$2" >log 2>&1 || [ -s "$GITHUB_OUTPUT" ] || [ -s "$GITHUB_STEP_SUMMARY" ]; then
    cat log >&2
    printf 'Expected failure without output: %s\n' "$1" >&2
    failed=1
  fi
  : >"$GITHUB_OUTPUT"
  : >"$GITHUB_STEP_SUMMARY"
}

reject 'failed version' "$version"
reject 'failed previous tag lookup' "$previous"
reject 'empty download' "$notes"
printf 'outside\n' >outside
ln -s "$work/outside" assets/link
printf 'inside\n' >assets/extra.md
EXTRA_NOTES=../outside reject 'traversal' "$notes"
EXTRA_NOTES='link' reject 'symlink' "$notes"
EXTRA_NOTES=extra.md bash -e -c "$notes"
grep -qx inside "$GITHUB_STEP_SUMMARY"
: >"$GITHUB_STEP_SUMMARY"
rm assets/link assets/extra.md
ln -s /usr/bin/false find
ASSETS_ARTIFACT='' reject 'failed asset scan even when assets optional' "$notes"
exit "$failed"
