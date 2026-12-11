#!/bin/sh
# Installs the APK given as $1 on the running emulator, adds and completes a todo in the app
# and in the floating panel, collapses the panel, drags it (also past the screen's corner) and
# restores it, then in edge mode folds it into a tab, unfolds it, leaves the mode and comes back,
# moves it to the other edge, restores it and leaves the mode, takes screenshots into screenshots/,
# and fails if the app crashed or is not running.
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
# Opens the app, flips "贴边收起" in its menu, closes the menu, which a flip leaves open, and goes
# back to the home screen.
toggle_edge() {
  adb shell am start -W -n "$app/.MainActivity"
  tap 'text="⋮"'
  tap 'text="贴边收起"'
  adb shell input keyevent 4
  adb shell input keyevent 3
  sleep 2
}
# Fails unless the edge tab is at the bounds $1.
tab_at() {
  now=$(bounds 'content-desc="展开待办"')
  [ "$now" = "$1" ] || { echo "smoke: the tab is at $now, not back at $1" >&2; exit 1; }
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

# Edge mode, switched on with the panel in the right half, folds it into a tab on the right edge.
toggle_edge
shot 10-edge-tab
tab=$(bounds 'content-desc="展开待办"')
set -- $tab $size
[ "$3" -eq "$5" ] || { echo "smoke: the tab at $tab is not on the right edge of the $size screen" >&2; exit 1; }
# A swipe in from the tab unfolds the panel on that edge, and its fold button brings the tab back.
at=$(centre 'content-desc="展开待办"')
adb shell input swipe $at $(( ${at% *} - 300 )) ${at#* } 300
sleep 2
shot 11-edge-open
panel=$(bounds "package=\"$app\"")
set -- $panel $size
[ "$3" -eq "$5" ] || { echo "smoke: the unfolded panel at $panel is not on the right edge of the $size screen" >&2; exit 1; }
tap 'content-desc="折叠"'
tab_at "$tab"
# Switched off with the tab on the right, edge mode leaves the panel open where it unfolded, whole
# on the screen; switched on again, it brings the tab back.
toggle_edge
shot 12-edge-off-right
bounds 'text="smoke"' > /dev/null
now=$(bounds "package=\"$app\"")
[ "$now" = "$panel" ] || { echo "smoke: with edge mode off, the panel at $now is not where it unfolded on the right edge, at $panel" >&2; exit 1; }
toggle_edge
tab_at "$tab"
# Dragged into the left half, the panel goes to the left edge, and a tap on its title folds it there.
tap 'content-desc="展开待办"'
from=$(centre 'text="都做完了"')
swipe $from 200 ${from#* }
panel=$(bounds "package=\"$app\"")
[ "${panel%% *}" -eq 0 ] || { echo "smoke: dragged into the left half, the panel at $panel is not on the left edge" >&2; exit 1; }
tap 'text="都做完了"'
shot 13-edge-left
tab=$(bounds 'content-desc="展开待办"')
[ "${tab%% *}" -eq 0 ] || { echo "smoke: the tab at $tab is not on the left edge" >&2; exit 1; }
adb shell am force-stop "$app"
adb shell am start -W -n "$app/.MainActivity"
adb shell input keyevent 3
sleep 2
shot 14-edge-restored
tab_at "$tab"
# Switched off, edge mode leaves the panel open where the tab was, without its fold button.
folded=$(bounds "package=\"$app\"")
toggle_edge
shot 15-edge-off
bounds 'text="smoke"' > /dev/null
panel=$(bounds "package=\"$app\"")
set -- $panel $size $folded
[ "$1" -eq 0 ] && [ "$2" -eq "$8" ] && [ "$3" -le "$5" ] && [ "$4" -le "$6" ] \
  || { echo "smoke: with edge mode off, the panel at $panel is not on the left of the $size screen with its top where the tab's window at $folded had it" >&2; exit 1; }
if (bounds 'content-desc="折叠"') > /dev/null 2>&1; then
  echo "smoke: with edge mode off, the panel still has its fold button" >&2
  exit 1
fi

if adb logcat -b crash -d | grep -F "$app"; then
  echo "smoke: $app crashed" >&2
  exit 1
fi
[ -n "$(adb shell pidof "$app")" ] || { echo "smoke: $app is not running" >&2; exit 1; }
