#!/usr/bin/env bash
set -euo pipefail

if [[ ${0##*/} == gh ]]; then
  echo "$*" >>"$work/calls"
  case "$*" in
    'api --include repos/o/r/git/ref/tags/nightly'|'api --include repos/o/r/releases/tags/nightly')
      if [ "$failure" = first ] || [[ $* == *releases* && $(<"$work/release") == draft ]]; then
        printf 'HTTP/2 404 Not Found\n\n'
        exit 1
      fi
      printf 'HTTP/2 200 OK\n\n{"id":1,"object":{"sha":"%s"}}\n' "$old" ;;
    'api --paginate --slurp repos/o/r/releases?per_page=100')
      if [ "$failure" = first ]; then printf '[[]]\n'; exit 0; fi
      printf '[[{"id":1,"tag_name":"nightly-stage-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-old","draft":true,"prerelease":true,"target_commitish":"%s"}]]\n' "$old" ;;
    'release upload '*) [ "$failure" != upload ] ;;
    'api repos/o/r/releases/2')
      [ "$failure" != inventory ] || exit 1
      if [ "$failure" = empty ]; then printf '{"assets":[]}\n'; exit 0; fi
      printf '{"assets":[{"name":"app.zip","label":"app.zip (%s)","state":"uploaded"}]}\n' "$commit" ;;
    'api --method POST repos/o/r/releases '*)
      [ "$failure" != first ] || exit 1
      echo 2 ;;
    *'git/refs'*"sha=$commit"*) echo new >"$work/tag" ;;
    *'git/refs'*"sha=$old"*) echo old >"$work/tag" ;;
    *'releases/1 '*draft=true*) echo draft >"$work/release" ;;
    *'releases/1 '*draft=false*) echo old >"$work/release" ;;
    *'releases/2 '*draft=false*) [ "$failure" != promote ] || exit 1; echo new >"$work/release" ;;
    'api --method DELETE repos/o/r/releases/1'|'api --method DELETE repos/o/r/releases/2') ;;
    *) echo "unexpected gh: $*" >>"$work/unexpected"; exit 2 ;;
  esac
  exit $?
fi

publish=$(dirname "$0")/publish.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export work PATH="$work:$PATH"
mkdir "$work/linux" "$work/mac"
touch "$work/linux/app.zip" "$work/mac/app.zip" "$work/bad#name" "$work/notes"
export old=1111111111111111111111111111111111111111
export commit=2222222222222222222222222222222222222222

run() {
  "$publish" o/r nightly "$commit" title "$work/notes" "$@"
}

ln -s "$(cd "$(dirname "$0")" && pwd)/test-publish.sh" "$work/gh"
test -x "$work/gh"
for invalid in "$work/mac/app.zip" "$work/bad#name"; do
  if run "$work/linux/app.zip" "$invalid" || [ -e "$work/calls" ]; then
    echo "accepted ambiguous asset $invalid" >&2
    exit 1
  fi
done

export failure
failed=0
for failure in inventory upload first promote; do
  echo old >"$work/tag"
  echo old >"$work/release"
  if run "$work/linux/app.zip" || [ "$(<"$work/tag")" != old ] || [ "$(<"$work/release")" != old ]; then
    echo "failed $failure did not stop safely" >&2
    failed=1
  fi
done
failure=upload
echo draft >"$work/release"
echo new >"$work/tag"
if run "$work/linux/app.zip" || [ "$(<"$work/release")" != old ] || [ "$(<"$work/tag")" != old ]; then
  echo 'retry failed to restore the interrupted release before upload' >&2
  failed=1
fi
failure=none
run "$work/linux/app.zip"
[ "$(<"$work/tag")" = new ]
[ "$(<"$work/release")" = new ]
grep -F "app.zip#app.zip ($commit)" "$work/calls"
failure=empty
run
if [ -s "$work/unexpected" ]; then cat "$work/unexpected" >&2; exit 1; fi
exit "$failed"
