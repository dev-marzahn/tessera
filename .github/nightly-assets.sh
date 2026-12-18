#!/usr/bin/env bash

nightly_assets_for() {
  local commit=$1 prefix=${2-} name
  nightly_assets=()
  for name in Tessera-nightly.apk Tessera-nightly.dmg; do
    nightly_assets+=("$prefix$name#$name ($commit)")
  done
}

publish_nightly() {
  local commit=$1 repository=$2 title=$3 notes=$4 directory=$5
  nightly_assets_for "$commit" "$directory/"
  "$(dirname "${BASH_SOURCE[0]}")/publish-prerelease.sh" nightly "$commit" "$repository" "$title" "$notes" \
    "${nightly_assets[@]}"
}
