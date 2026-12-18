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
      if [[ $3 == repos/example/app/releases/tags/nightly && ! -f $state/release ]]; then
        printf 'HTTP/2 404 Not Found\n'
        return 1
      fi ;;
    'release edit') [[ -f $state/release ]] ;;
    'api --method') printf '%s\n' "${6#sha=}" >"$state/tag" ;;
    'api repos/example/app/git/ref/tags/nightly') cat "$state/tag" ;;
    'api repos/example/app/releases/tags/nightly') jq -s '{assets: .}' "$state"/*.json ;;
    'release create'|'release upload')
      if [[ $2 == create ]]; then
        touch "$state/release"
        shift 12
      else
        shift 6
      fi
      for asset in "$@"; do
        name=$(basename "${asset%%#*}")
        if [[ $name == Tessera-nightly.dmg && -f $state/fail ]]; then return 42; fi
        jq -n --arg name "$name" --arg label "${asset#*#}" \
          '{name: $name, label: $label, state: "uploaded"}' >"$state/$name.json"
      done ;;
    *) printf 'Unexpected gh command: %s\n' "$*" >&2; return 1 ;;
  esac
}
export -f gh

source "$scripts/nightly-assets.sh"
publish() {
  publish_nightly "$1" example/app Nightly "$state/notes" "$state"
}

expect_gate() {
  actual=$("$scripts/nightly-check.sh" "$commit" example/app)
  [[ $actual == "should_run=$1" ]] || { printf 'Expected should_run=%s, got %s\n' "$1" "$actual" >&2; exit 1; }
}

touch "$state/notes" "$state/Tessera-nightly.apk" "$state/Tessera-nightly.dmg"
commit=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
expect_gate true
publish "$commit"
for name in Tessera-nightly.apk Tessera-nightly.dmg; do
  [[ $(jq -r .label "$state/$name.json") == "$name ($commit)" ]]
done
expect_gate false

commit=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
touch "$state/fail"
status=0
publish "$commit" || status=$?
[[ $status == 42 && $(<"$state/tag") == "$commit" ]]
expect_gate true
rm "$state/fail"
publish "$commit"
expect_gate false
