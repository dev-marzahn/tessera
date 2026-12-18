#!/usr/bin/env bash
set -euo pipefail

workflow="$(cd "$(dirname "$0")" && pwd)/workflows/canary.yml"
concurrency=$(awk '/^concurrency:/ { inside = 1; next } /^[^ ]/ { inside = 0 } inside' "$workflow")

fail() { printf 'canary.yml concurrency: %s\n' "$1" >&2; exit 1; }

grep -Fxq "  group: canary-\${{ inputs.dry_run && github.run_id || github.ref }}" <<<"$concurrency" ||
  fail 'dry runs must group by run ID, pushes and publishing dispatches by ref'
grep -Fxq "  queue: \${{ github.event_name == 'pull_request' && 'single' || 'max' }}" <<<"$concurrency" ||
  fail 'keep only the latest pending PR run, but queue every push to main'
grep -Fxq "  cancel-in-progress: \${{ github.event_name == 'pull_request' }}" <<<"$concurrency" ||
  fail 'cancel stale PR runs, never a publishing build'
