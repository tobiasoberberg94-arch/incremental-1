#!/usr/bin/env bash
# Startet Chromium im Vollbild auf dem Touchscreen.
PORT="${PORT:-8080}"
URL="http://localhost:${PORT}/?kiosk=1"

# warten, bis der Server läuft
for _ in $(seq 1 60); do
  curl -fs "http://localhost:${PORT}/api/state" >/dev/null && break
  sleep 1
done

BROWSER="$(command -v chromium || command -v chromium-browser)"
PROFILE="$HOME/.config/familien-display-chromium"
# nach Stromausfall keine "Chromium wurde nicht korrekt beendet"-Meldung
sed -i 's/"exited_cleanly":false/"exited_cleanly":true/; s/"exit_type":"[^"]*"/"exit_type":"Normal"/' \
  "$PROFILE/Default/Preferences" 2>/dev/null || true

exec "$BROWSER" \
  --user-data-dir="$PROFILE" \
  --kiosk "$URL" \
  --noerrdialogs \
  --disable-infobars \
  --no-first-run \
  --disable-session-crashed-bubble \
  --disable-features=TranslateUI,Translate \
  --autoplay-policy=no-user-gesture-required \
  --overscroll-history-navigation=0 \
  --disable-pinch \
  --lang=de-DE \
  --check-for-update-interval=31536000 \
  --password-store=basic \
  --ozone-platform-hint=auto
