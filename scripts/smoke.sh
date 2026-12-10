#!/bin/sh
# Installs the APK given as $1 on the running emulator, adds and completes a todo,
# takes screenshots into screenshots/, and fails if the app crashed or is not running.
set -eu
apk=$1
app=io.github.ac50.pintodo

# Taps the first on-screen element whose attributes contain $1, or fails.
tap() {
  adb shell uiautomator dump --windows /sdcard/ui.xml > /dev/null
  bounds=$(adb exec-out cat /sdcard/ui.xml | grep -o '<node [^>]*>' | grep -F -- "$1" | head -n 1 \
    | sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p')
  [ -n "$bounds" ] || { echo "smoke: nothing on screen matches $1" >&2; exit 1; }
  set -- $bounds
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 2
}
shot() { adb exec-out screencap -p > "screenshots/$1.png"; }

mkdir -p screenshots
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0
done
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install -r "$apk"
adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$app/.MainActivity"
sleep 2

shot 1-app
tap 'class="android.widget.EditText"'
adb shell input text smoke
adb shell input keyevent 66
sleep 2
shot 2-added
tap 'text="○"'
shot 3-done
adb shell cmd statusbar expand-notifications
sleep 2
shot 4-notifications
adb shell cmd statusbar collapse
sleep 1
tap 'text="smoke"'
shot 5-edit
adb shell input keyevent 4
sleep 1
tap 'text="✓"'
shot 6-undone

if adb logcat -b crash -d | grep -F "$app"; then
  echo "smoke: $app crashed" >&2
  exit 1
fi
[ -n "$(adb shell pidof "$app")" ] || { echo "smoke: $app is not running" >&2; exit 1; }
