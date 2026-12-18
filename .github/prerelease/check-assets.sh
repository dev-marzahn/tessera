#!/usr/bin/env bash
set -euo pipefail

inventory="$RUNNER_TEMP/assets.list"
find "$ASSETS_DIR" -type f -print0 >"$inventory"
if [ -n "$ASSETS_ARTIFACT" ] && [ ! -s "$inventory" ]; then
  echo '::error::No files downloaded for assets-artifact' >&2
  exit 1
fi

[ -n "$EXTRA_NOTES" ] || exit 0
while IFS= read -r -d '' file; do
  if [ "$file" = "$ASSETS_DIR/$EXTRA_NOTES" ]; then
    printf '\n' >>"$NOTES_FILE"
    cat "$file" >>"$NOTES_FILE"
    exit 0
  fi
done <"$inventory"
echo '::error::extra-notes must name a regular file in the download' >&2
exit 1
