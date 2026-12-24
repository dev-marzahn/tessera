#!/usr/bin/env bash
set -euo pipefail

die() { echo "read-crash-report: $*" >&2; exit 1; }
[ $# -le 1 ] || die "usage: read-crash-report.sh [report file], or paste the report on standard input"
repository=dev-marzahn/tessera
last_release_without_map_id=100.4.0

properties="$(cd "$(dirname "$0")/.." && pwd)/local.properties"
sdk=${ANDROID_HOME:-}
if [ -z "$sdk" ] && [ -f "$properties" ]; then sdk=$(sed -n 's/^sdk\.dir=//p' "$properties"); fi
[ -n "$sdk" ] || die "the Android SDK path is missing; set ANDROID_HOME, or sdk.dir in local.properties"
retrace="$sdk/cmdline-tools/latest/bin/retrace"
[ -x "$retrace" ] || die "no retrace in $sdk; run: sdkmanager 'cmdline-tools;latest'"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
report="$work/report.txt"
sources="$work/sources"
cat -- "${1:--}" | tr -d '\r' >"$report"

version=$(sed -n 's/^Crashed: .*, Tessera \([^ ]*\)$/\1/p' "$report")
[ -n "$version" ] || die "no \"Crashed: <time>, Tessera <version>\" line in the report"
platform=$(sed -n '/^Platform: /{s///p;q;}' "$report")
[ -n "$platform" ] || die "no \"Platform: <name>\" line in the report"
[ "$platform" = Android ] || die "a $platform report needs no translation: only the Android app's names are shortened"
report_map_id=$(sed -n 's/.*(r8-map-id-\([0-9a-f]*\).*/\1/p' "$report" | sort -u)

require_map_id() {
  [ -n "$report_map_id" ] ||
    die "no frame in the report names its build, so there is nothing to match a mapping with"
}

released_without_map_id() {
  [ "$(printf '%s\n' "$1" "$last_release_without_map_id" | sort -V | tail -n 1)" = "$last_release_without_map_id" ]
}

release_mappings() {
  gh api --paginate "repos/$repository/releases" | jq -r --arg label "$1" '
    .[] | .tag_name as $tag | select($tag | IN($ARGS.positional[]))
    | .assets[] | select(.name | endswith("-mapping.txt"))
    | select((.label // "") | contains($label))
    | "release \($tag) \(.name)"' --args "${@:2}"
}

run_mappings() {
  gh api --paginate "repos/$repository/actions/artifacts?name=$1&per_page=100" | jq -r --arg commit "$2" '
    .artifacts[] | select(.expired | not) | select(.workflow_run.head_sha | startswith($commit))
    | "run \(.workflow_run.id) \(.name)"'
}

if [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  released_without_map_id "$version" || require_map_id
  release_mappings "" "v$version" >"$sources"
  [ -n "$report_map_id" ] ||
    echo "read-crash-report: the report names no build, so this assumes the published $version" >&2
elif [[ $version =~ ^[0-9.]+\+[0-9]+\.([0-9a-f]{7,40})$ ]]; then
  commit=${BASH_REMATCH[1]}
  require_map_id
  {
    release_mappings "($commit" nightly canary
    for artifact in android-apk nightly-mapping canary-mapping; do
      run_mappings "$artifact" "$commit"
    done
  } >"$sources"
else
  die "$version is not the version of a stable release, a nightly or a canary"
fi
[ -s "$sources" ] || die "no mapping is published for $version, or GitHub no longer keeps it"

while read -r kind origin name; do
  rm -rf "$work/download"
  if [ "$kind" = release ]; then
    gh release download "$origin" --repo "$repository" --pattern "$name" --dir "$work/download"
  else
    gh run download "$origin" --repo "$repository" --name "$name" --dir "$work/download"
  fi
  mapping=$(find "$work/download" -name '*-mapping.txt')
  mapping_id=$(sed -n -e 's/^# pg_map_id: //p' -e '/^[^#]/q' "$mapping")
  if [ "${report_map_id:-$mapping_id}" = "$mapping_id" ]; then
    "$retrace" "$mapping" "$report"
    exit 0
  fi
done <"$sources"
die "the mapping published for $version belongs to another build than the report"
