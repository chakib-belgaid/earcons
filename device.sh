#!/usr/bin/env bash
# Phone-side helpers for Earcons. Usage: ./device.sh install|enable|disable|uninstall|play <category>|log|status|log-on|log-off|pull-log|delete-log
set -euo pipefail
cd "$(dirname "$0")"
SELF="$PWD/$(basename "$0")"

PKG=dev.chakib.earcons
LISTENER=$PKG/.EarconListener
RECEIVER=$PKG/.AdbReceiver
SAVED=.previous_notification_sound   # the default sound before `enable`, for `disable`
EVENTS=/sdcard/Android/data/$PKG/files   # the learning log (see EventLog.java)

# Nothing OS: with generative notification sounds on, every default-sound channel plays a generated tone
# whatever notification_sound says. A Nothing phone that never touched the setting may not have the key
# yet (and treat that as on), so go by brand; other phones are left alone unless they have the key.
nothing_generative_off() {
  brand=$(adb shell getprop ro.product.brand | tr -d '\r')
  case "$brand" in
    [Nn]othing) ;;
    *) [ "$(adb shell settings get secure nt_generative_notification_enable | tr -d '\r')" != null ] || return 0 ;;
  esac
  adb shell settings put secure nt_generative_notification_enable 0
}

case "${1:-}" in
  install)
    adb install -r build/earcons.apk ;;
  enable)
    current=$(adb shell settings get system notification_sound | tr -d '\r')
    case "$current" in null|*Earcons_silent*) ;; *) [ -s "$SAVED" ] || printf '%s' "$current" > "$SAVED" ;; esac
    adb shell cmd notification allow_listener "$LISTENER"
    # Not "None": on Nothing OS a None default switches to its generated notification sounds.
    # A 50 ms silent file keeps the system quiet while Earcons plays the category tone.
    adb push device/Earcons_silent.wav /sdcard/Notifications/Earcons_silent.wav >/dev/null
    id=""
    for _ in 1 2 3 4 5 6 7 8 9 10; do
      id=$(adb shell "content query --uri content://media/external/audio/media --projection _id \
        --where \"_display_name='Earcons_silent.wav'\"" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
      [ -n "$id" ] && break
      sleep 1
    done
    [ -n "$id" ] || { echo "Earcons_silent.wav was not indexed by the media provider" >&2; exit 1; }
    adb shell "settings put system notification_sound 'content://media/external/audio/media/$id?title=Earcons_silent'"
    nothing_generative_off
    echo "listener on; default notification sound set to Earcons_silent (was: $(cat "$SAVED" 2>/dev/null || echo unknown))" ;;
  disable)
    adb shell cmd notification disallow_listener "$LISTENER"
    if [ -s "$SAVED" ]; then
      adb shell "settings put system notification_sound '$(cat "$SAVED")'"
      nothing_generative_off   # picking a specific sound in Nothing's picker turns it off too
      echo "default notification sound restored to $(cat "$SAVED")"
      rm -f "$SAVED"   # the next enable records whatever is set then
    else
      echo "no saved default sound: pick one in Settings > Sound > Default notification sound"
    fi ;;
  uninstall)
    "$SELF" disable
    adb uninstall "$PKG" ;;
  play)
    adb shell am broadcast -a $PKG.PLAY --es category "${2:?category}" -n "$RECEIVER" >/dev/null ;;
  log)
    adb logcat -v time -s Earcons ;;
  log-on|log-off)
    on=$([ "$1" = log-on ] && echo true || echo false)
    adb shell am broadcast -a $PKG.EVENT_LOG --ez on "$on" -n "$RECEIVER" >/dev/null
    echo "learning log ${1#log-}" ;;
  delete-log)
    adb shell am broadcast -a $PKG.EVENT_LOG --ez delete true -n "$RECEIVER" >/dev/null
    echo "learning log deleted on the phone (local/events.csv is kept)" ;;
  pull-log)
    # One CSV, oldest first: the rotated file (if any) without its header, then the current one.
    mkdir -p local
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    adb pull "$EVENTS/events.csv" "$tmp/events.csv" >/dev/null 2>&1 \
      || { echo "no log on the phone yet: turn it on (in the app or ./device.sh log-on) and wait for a notification" >&2; exit 1; }
    adb pull "$EVENTS/events.1.csv" "$tmp/events.1.csv" >/dev/null 2>&1 || true
    { head -1 "$tmp/events.csv"; [ -f "$tmp/events.1.csv" ] && tail -n +2 "$tmp/events.1.csv"; tail -n +2 "$tmp/events.csv"; } \
      > local/events.csv
    echo "local/events.csv: $(($(wc -l < local/events.csv) - 1)) events" ;;
  status)
    adb shell settings get system notification_sound
    # Only the "Live notification listeners" list has "ComponentInfo{...} (user N): <binder>" lines;
    # the approved-listener lists name the component too, bound or not.
    adb shell dumpsys notification | grep -qE "ComponentInfo\{$PKG/[^}]*EarconListener\} \(user [0-9]+\): " \
      && echo "listener: bound" || echo "listener: NOT bound" ;;
  *)
    sed -n '2p' "$SELF"; exit 1 ;;
esac
