#!/usr/bin/env bash
# Bildschirm per Zeitplan ein-/ausschalten (spart Strom, optional).
#   pi/display.sh off   |   pi/display.sh on
# Beispiel crontab -e:
#   0 23 * * * /home/pi/familien-display/pi/display.sh off
#   30 6 * * * /home/pi/familien-display/pi/display.sh on
# Hinweis: Ist der Bildschirm aus, weckt ihn eine Berührung NICHT auf.
# Wer das möchte, nutzt stattdessen nur den Nachtmodus in den Optionen (dunkel & gedimmt).
set -eu
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export WAYLAND_DISPLAY="${WAYLAND_DISPLAY:-wayland-0}"
OUTPUT="$(wlr-randr | awk '/^[A-Z]/{print $1; exit}')"
case "${1:-}" in
  on)  wlr-randr --output "$OUTPUT" --on ;;
  off) wlr-randr --output "$OUTPUT" --off ;;
  *)   echo "Aufruf: $0 on|off"; exit 1 ;;
esac
