#!/usr/bin/env bash
set -euo pipefail

maintenance=(HEAD..HEAD --with-commit 'chore(release): 1.2.3')
notes=$(.github/git-cliff.sh "${maintenance[@]}" --strip all --tag v1.2.3)
test "$notes" = 'No new features or fixes.'
changelog=$(TESSERA_CHANGELOG=1 .github/git-cliff.sh "${maintenance[@]}" --tag v1.2.3)
test "$changelog" = $'# Changelog\n\n## 1.2.3\n\n'"$notes"
prerelease=$(.github/git-cliff.sh "${maintenance[@]}" --strip all)
test -z "$prerelease"

changes=$(.github/git-cliff.sh HEAD..HEAD --strip all \
    --with-commit 'feature: internal' --with-commit 'fixup(queue): do not ship' \
    --with-commit 'feat(grid)!: add filters' --with-commit 'fix!: repair tabs')
test "$changes" = $'### Added\n\n- **Grid:** Add filters\n\n### Fixed\n\n- Repair tabs'
