#!/usr/bin/env bash
set -euo pipefail

app=dev.marzahn.tessera
activity="$app/dev.marzahn.sankaku.MainActivity"
receiver="$app/androidx.profileinstaller.ProfileInstallReceiver"
module="$(cd "$(dirname "$0")" && pwd)"
profile="$module/baselineProfiles@release/cold-start.txt"
cold_starts=5

fail() {
  echo "record-profile: $1" >&2
  exit 1
}

case "${1-}" in
  kotlin)
    build_command="env -u CONVENTIONS_CHANNEL ./kotlin build -m androidApp"
    debug_apk="$module/../build/tasks/_androidApp_buildAndroidDebug/androidApp-debug.apk"
    recording_apk="$debug_apk"
    ;;
  gradle)
    build_command="./gradlew :androidApp:assembleDebug :androidApp:assembleRelease -Ptessera.recordProfile=true"
    debug_apk="$module/build/outputs/apk/debug/androidApp-debug.apk"
    recording_apk="$module/build/outputs/apk/release/androidApp-release.apk"
    ;;
  *) fail "name the build that made the APKs: record-profile.sh kotlin|gradle" ;;
esac

wait_for_seed() {
  for _ in {1..90}; do
    if adb shell "run-as $app ls files/demo-files/demo-seed-media.txt" >/dev/null 2>&1; then return; fi
    sleep 2
  done
  fail "the seeded queue wasn't ready after 3 minutes"
}

tell_profile_installer() {
  local result="$1"
  shift
  adb shell am broadcast "$@" "$receiver" | grep -q "result=$result\b" ||
    fail "the app's profile installer refused: $*"
}

[[ -f "$debug_apk" && -f "$recording_apk" ]] || fail "build the app first:
  $build_command"
[[ "$(adb shell getprop ro.boot.qemu)" == 1 ]] || fail "this only runs on an emulator"
[[ -z "$(adb shell pm list packages "$app")" ]] || fail "uninstall $app from the emulator first: this replaces its data"

adb shell cmd connectivity airplane-mode enable
[[ "$(adb shell cmd connectivity airplane-mode)" == enabled ]] || fail "the emulator isn't in airplane mode"
trap 'adb uninstall "$app" >/dev/null || true; adb shell cmd connectivity airplane-mode disable' EXIT

adb install "$debug_apk"
adb shell am start -S -n "$activity" \
  --ez demo true --ez safeOnly true --ei seedQueue 6000 --ez seedHeavyUse true
wait_for_seed
adb shell am force-stop "$app"
adb shell "run-as $app sh -c '
  cd files &&
  cp demo-files/tabs.json demo-files/seen.json demo-files/tags.json . &&
  echo {\\\"accepted\\\":true} > first-launch.json &&
  mkdir -p ../cache && rm -rf ../cache/images && cp -r demo-files/cache/images ../cache/images'"

adb install -r "$recording_apk"
write_skip_file=10
tell_profile_installer "$write_skip_file" -a androidx.profileinstaller.action.SKIP_FILE \
  -e EXTRA_SKIP_FILE_OPERATION WRITE_SKIP_FILE
adb shell am force-stop "$app"
adb shell cmd package compile --reset "$app"

save_signal_sent=12
for ((start = 1; start <= cold_starts; start++)); do
  adb shell am start -S -W -n "$activity"
  sleep 5
  tell_profile_installer "$save_signal_sent" -a androidx.profileinstaller.action.SAVE_PROFILE
  sleep 2
done
adb shell am force-stop "$app"

without_receiver_types() { sed 's/+.*//'; }

mostly_startup_methods() {
  awk '/->/ { methods++; if (/^H?S/) startup++ } END { exit !(startup * 2 > methods) }' "$1"
}

recorded="$(mktemp)"
adb shell pm dump-profiles --dump-classes-and-methods "$app"
adb exec-out cat "/data/misc/profman/$app-primary.prof.txt" | without_receiver_types | LC_ALL=C sort -u > "$recorded"
grep -q 'Ldev/marzahn/sankaku/.*/QueuePageKt;' "$recorded" || fail "the cold starts never reached the queue page"
mostly_startup_methods "$recorded" || fail "the emulator was too slow to record the startup: run this again with less load"
mkdir -p "$(dirname "$profile")"
mv "$recorded" "$profile"
wc -l "$profile"
