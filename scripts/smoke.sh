#!/bin/sh
# Installs the APK given as $1 on the running emulator, adds and completes a todo in the app
# and in the floating panel, collapses the panel, drags it (also past the screen's corner) and
# restores it, takes screenshots into screenshots/, and fails if the app crashed or is not running.
set -eu
apk=$1
app=io.github.ac50.pintodo

# Prints "left top right bottom" of the first on-screen element whose attributes contain $1, or fails.
bounds() {
  adb shell uiautomator dump --windows /sdcard/ui.xml > /dev/null
  found=$(adb exec-out cat /sdcard/ui.xml | grep -o '<node [^>]*>' | grep -F -- "$1" | head -n 1 \
    | sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p')
  [ -n "$found" ] || { echo "smoke: nothing on screen matches $1" >&2; exit 1; }
  echo "$found"
}
# Prints the centre "x y" of the first on-screen element whose attributes contain $1, or fails.
centre() {
  box=$(bounds "$1") || exit 1
  set -- $box
  echo $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
# Taps the first on-screen element whose attributes contain $1, or fails.
tap() {
  at=$(centre "$1")
  adb shell input tap $at
  sleep 2
}
# Drags the panel by its title from $1 $2 to $3 $4 and sets $to to the title's new centre.
swipe() {
  adb shell input swipe "$@" 1000
  sleep 2
  to=$(centre 'text="都做完了"')
}
# Drags the panel by its title by $1 $2 pixels, and fails unless it followed the finger exactly.
drag() {
  from=$(centre 'text="都做完了"')
  set -- $from $(( ${from% *} + $1 )) $(( ${from#* } + $2 ))
  swipe "$@"
  [ "$to" = "$3 $4" ] || { echo "smoke: dragging the title from $from to $3 $4 left it at $to" >&2; exit 1; }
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

adb shell appops set "$app" SYSTEM_ALERT_WINDOW allow
adb shell am start -W -n "$app/.MainActivity"
adb shell input keyevent 3
sleep 2
shot 7-overlay
tap 'text="○"'
tap 'text="都做完了"'
drag 200 300
shot 8-collapsed
# Dragged past the bottom right corner, the panel stays on screen and the next drag moves it at once.
size=$(adb shell wm size | tr -d '\r' | sed -n 's/^Physical size: //p' | tr x ' ')
set -- $to $size
swipe $1 $2 $(( $3 - 1 )) $(( $4 - 1 ))
panel=$(bounds "package=\"$app\"")
echo "smoke: dragged past the corner of the $size screen, the panel is at $panel"
set -- $panel $size
[ "$1" -ge 0 ] && [ "$2" -ge 0 ] && [ "$3" -le "$5" ] && [ "$4" -le "$6" ] || { echo "smoke: the panel left the screen" >&2; exit 1; }
drag -150 -150
adb shell am force-stop "$app"
adb shell am start -W -n "$app/.MainActivity"
adb shell input keyevent 3
sleep 2
shot 9-restored
[ "$(centre 'text="都做完了"')" = "$to" ] || { echo "smoke: the panel did not come back where it was" >&2; exit 1; }

if adb logcat -b crash -d | grep -F "$app"; then
  echo "smoke: $app crashed" >&2
  exit 1
fi
[ -n "$(adb shell pidof "$app")" ] || { echo "smoke: $app is not running" >&2; exit 1; }
