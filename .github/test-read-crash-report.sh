#!/usr/bin/env bash
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
state=$(mktemp -d)
export state
trap 'rm -rf "$state"' EXIT

gh() {
  case "$1 $2 $3" in
    'api --paginate repos/dev-marzahn/tessera/releases') cat "$state/releases.json" ;;
    'api --paginate repos/dev-marzahn/tessera/actions/artifacts?name='*'&per_page=100')
      local name=${3#*name=}
      jq --arg name "${name%%&*}" '{artifacts: map(select(.name == $name))}' "$state/artifacts.json" ;;
    'release download '* | 'run download '*) cp -R "$state/$1-$3" "${!#}" ;;
    *) printf 'Unexpected gh command: %s\n' "$*" >&2; return 1 ;;
  esac
}
export -f gh

mapping_in() {
  mkdir -p "$state/$1"
  printf '%s\n' '# compiler: R8' "# pg_map_id: $3" "app.$4 -> a:" '    1:1:void open():42:42 -> b' >"$state/$1/$2"
}
report() {
  printf '%s\n' 'Tessera 100.9.0' "Platform: ${3:-Android}" '' "Crashed: 2026-12-22T14:43:06Z, Tessera $1" \
    'java.lang.NullPointerException' $'\tat a.b('"$2"':1)' >"$state/report.txt"
}
expect_translated() {
  "$scripts/read-crash-report.sh" "$state/report.txt" >"$state/out" 2>"$state/err" ||
    { printf '%s: refused\n' "$2" >&2; cat "$state/err" >&2; exit 1; }
  grep -Fq "at app.$1.open($1.java:42)" "$state/out" || { printf '%s: got\n' "$2" >&2; cat "$state/out" >&2; exit 1; }
}
expect_refused() {
  if "$scripts/read-crash-report.sh" "$state/report.txt" >"$state/out" 2>"$state/err"; then
    printf '%s: accepted\n' "$2" >&2
    exit 1
  fi
  grep -Fq "$1" "$state/err" || { printf '%s: got\n' "$2" >&2; cat "$state/err" >&2; exit 1; }
  [ ! -s "$state/out" ] || { printf '%s: printed a translation\n' "$2" >&2; exit 1; }
}

published=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
own_mapping_artifact=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
expired=cccccccccccccccccccccccccccccccccccccccc
inside_apk_artifact=dddddddddddddddddddddddddddddddddddddddd

jq -n --arg sha "$published" '[
  ("nightly", "canary" | {tag_name: ., assets: [
    {name: "Tessera-\(.).apk", label: "Tessera-\(.).apk (\($sha))"},
    {name: "Tessera-\(.)-mapping.txt", label: "Tessera-\(.)-mapping.txt (\($sha))"}]}),
  {tag_name: "v100.10.0", assets: [{name: "Tessera-100.10.0-mapping.txt", label: null}]},
  {tag_name: "v100.4.0", assets: [{name: "Tessera-100.4.0-mapping.txt", label: null}]},
  {tag_name: "v100.3.0", assets: [{name: "Tessera-100.3.0.apk", label: null}]}
]' >"$state/releases.json"
jq -n --arg own "$own_mapping_artifact" --arg inside "$inside_apk_artifact" --arg expired "$expired" '[
  {name: "android-apk", expired: false, workflow_run: {id: 10, head_sha: $inside}},
  {name: "android-apk", expired: false, workflow_run: {id: 9, head_sha: $inside}},
  {name: "nightly-mapping", expired: false, workflow_run: {id: 8, head_sha: $own}},
  {name: "canary-mapping", expired: false, workflow_run: {id: 7, head_sha: $own}},
  {name: "canary-mapping", expired: true, workflow_run: {id: 6, head_sha: $expired}}
]' >"$state/artifacts.json"
mapping_in release-v100.4.0 Tessera-100.4.0-mapping.txt 0a Stable
mapping_in release-v100.10.0 Tessera-100.10.0-mapping.txt 0d NewerStable
mapping_in release-nightly Tessera-nightly-mapping.txt 0b Nightly
mapping_in release-canary Tessera-canary-mapping.txt 0e Canary
mapping_in run-7 Tessera-canary-mapping.txt 0c CanaryMapping
mapping_in run-8 Tessera-nightly-mapping.txt 1a NightlyMapping
mapping_in run-9 Tessera-canary-mapping.txt 1b CanaryApk
mapping_in run-10 Tessera-nightly-mapping.txt 1c NightlyApk
touch "$state/run-9/Tessera-canary.apk" "$state/run-10/Tessera-nightly.apk"

report 100.4.0 r8-map-id-0a
expect_translated Stable "a stable release"
report 100.4.0 SourceFile
expect_translated Stable "a stable release from before reports named their build"
report 100.4.0+23.aaaaaaa r8-map-id-0b
expect_translated Nightly "the published nightly"
report 100.4.0+23.aaaaaaa r8-map-id-0e
expect_translated Canary "the published canary"
report 100.4.0+22.bbbbbbb r8-map-id-1a
expect_translated NightlyMapping "a replaced nightly whose run kept the mapping as its own artifact"
report 100.4.0+22.bbbbbbb r8-map-id-0c
expect_translated CanaryMapping "a replaced canary whose run kept the mapping as its own artifact"
report 100.4.0+24.ddddddd r8-map-id-1c
expect_translated NightlyApk "a replaced nightly whose run kept the mapping beside the APK"
report 100.4.0+24.ddddddd r8-map-id-1b
expect_translated CanaryApk "a replaced canary whose run kept the mapping beside the APK"

report 100.4.0 r8-map-id-ff
expect_refused "belongs to another build" "a local build with a published version"
report 100.4.0+22.bbbbbbb r8-map-id-ff
expect_refused "belongs to another build" "a local build with a canary's version"
report 100.4.0+22.bbbbbbb SourceFile
expect_refused "no frame in the report names its build" "a canary report that names no build"
report 100.10.0 SourceFile
expect_refused "no frame in the report names its build" "a report that names no build from a release whose reports do"
report 100.4.0 Main.kt macOS
expect_refused "a macOS report needs no translation" "a macOS report from a stable release"
report 100.4.0+23.aaaaaaa Main.kt macOS
expect_refused "a macOS report needs no translation" "a macOS report from a nightly"
report 100.3.0 r8-map-id-0a
expect_refused "no mapping is published" "a release without a mapping"
report 100.4.0+21.ccccccc r8-map-id-0c
expect_refused "no mapping is published" "a canary whose files GitHub deleted"
