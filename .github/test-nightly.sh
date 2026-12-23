#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
state=$(mktemp -d)
export state
trap 'rm -rf "$state"' EXIT
unset GITHUB_OUTPUT GITHUB_STEP_SUMMARY

gh() {
  case "$1 $2" in
    'api --include')
      if [[ $3 == repos/example/app/releases/tags/nightly && ! -f $state/tag ]]; then
        printf 'HTTP/2 404 Not Found\n'
        return 1
      fi ;;
    'api repos/example/app/git/ref/tags/nightly') cat "$state/tag" ;;
    'api repos/example/app/releases/tags/nightly') jq -s '{assets: .}' "$state"/*.json ;;
    *) printf 'Unexpected gh command: %s\n' "$*" >&2; return 1 ;;
  esac
}
export -f gh

tag_at() { printf '%s\n' "$1" >"$state/tag"; }
uploaded() {
  jq -n --arg name "$1" --arg label "$1 ($2)" '{name: $name, label: $label, state: "uploaded"}' >"$state/$1.json"
}
expect_gate() {
  actual=$("$scripts/nightly-check.sh" "$commit" example/app)
  [[ $actual == "should_run=$1" ]] || { printf '%s: expected should_run=%s, got %s\n' "$2" "$1" "$actual" >&2; exit 1; }
}

a=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
b=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb

commit=$a
expect_gate true "no nightly release yet"

tag_at "$a"
uploaded Tessera-nightly.apk "$a"
uploaded Tessera-nightly.dmg "$a"
expect_gate true "the APK and the DMG were published without the APK's mapping"

uploaded Tessera-nightly-mapping.txt "$a"
expect_gate false "every asset uploaded for the tagged commit"


commit=$b
tag_at "$b"
uploaded Tessera-nightly.apk "$b"
uploaded Tessera-nightly-mapping.txt "$b"
expect_gate true "the tag moved but the DMG is still the previous commit's"

uploaded Tessera-nightly.dmg "$b"
expect_gate false "the retry uploaded every asset"
