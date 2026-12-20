set -euo pipefail

tasks=$(cut -d ' ' -f1)
for task in :cli:{startScripts,distTar,distZip} :{demo,sharedLogic,sharedUI}:bundleAndroidMainAar; do
    if ! grep -Fxq "$task" <<< "$tasks"; then
        printf 'Missing from PR Gradle dry-run: %s\n' "$task" >&2
        exit 1
    fi
done

if grep -Fxq ':androidApp:assembleRelease' <<< "$tasks"; then
    printf 'PR build must exclude :androidApp:assembleRelease\n' >&2
    exit 1
fi
