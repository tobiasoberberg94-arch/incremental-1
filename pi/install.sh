#!/usr/bin/env bash
# Familien-Display – Installation auf Raspberry Pi OS (Bookworm/Trixie, 64-bit, mit Desktop)
# Aufruf im Projektordner:   bash pi/install.sh
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APP_USER="${SUDO_USER:-$USER}"
APP_HOME="$(getent passwd "$APP_USER" | cut -d: -f6)"
PORT="${PORT:-8080}"

echo "==> Familien-Display wird installiert"
echo "    Ordner:   $APP_DIR"
echo "    Benutzer: $APP_USER"

# ---------- Pakete ----------
echo "==> Systempakete installieren (ffmpeg, Emoji-Schrift, Chromium, wlr-randr)"
sudo apt-get update
sudo apt-get install -y ffmpeg fonts-noto-color-emoji curl ca-certificates wlr-randr
# Widevine (Kopierschutz) – nötig für Netflix, Prime Video & Disney+ im Browser
sudo apt-get install -y libwidevinecdm0 || echo "    (libwidevinecdm0 nicht verfügbar – Netflix/Prime laufen dann nicht im Browser)"
if ! command -v chromium >/dev/null && ! command -v chromium-browser >/dev/null; then
  sudo apt-get install -y chromium || sudo apt-get install -y chromium-browser
fi

# Node.js >= 20 (Raspberry Pi OS bringt oft eine ältere Version mit)
NODE_MAJOR="$(node -v 2>/dev/null | sed -E 's/^v([0-9]+).*/\1/' || echo 0)"
if [ "${NODE_MAJOR:-0}" -lt 20 ]; then
  echo "==> Node.js 22 installieren (NodeSource)"
  curl -fsSL https://deb.nodesource.com/setup_22.x | sudo -E bash -
  sudo apt-get install -y nodejs
fi
echo "    Node $(node -v)"

# ---------- App ----------
echo "==> Abhängigkeiten installieren"
cd "$APP_DIR"
sudo -u "$APP_USER" npm ci --omit=dev || sudo -u "$APP_USER" npm install --omit=dev
sudo -u "$APP_USER" mkdir -p data photos

# ---------- Dienst ----------
echo "==> Systemdienst einrichten"
sed -e "s#__APP_DIR__#$APP_DIR#g" -e "s#__USER__#$APP_USER#g" -e "s#__PORT__#$PORT#g" \
  "$APP_DIR/pi/familien-display.service" | sudo tee /etc/systemd/system/familien-display.service >/dev/null
sudo systemctl daemon-reload
sudo systemctl enable --now familien-display
sleep 2
systemctl --no-pager --lines=5 status familien-display || true

# ---------- Kiosk ----------
echo "==> Kiosk-Modus (Chromium im Vollbild beim Start)"
chmod +x "$APP_DIR/pi/kiosk.sh" "$APP_DIR/pi/display.sh"
chown -R "$APP_USER": "$APP_DIR/pi/kiosk-extension"
# labwc (Standard ab Raspberry Pi OS Bookworm, Ende 2024)
LABWC_DIR="$APP_HOME/.config/labwc"
sudo -u "$APP_USER" mkdir -p "$LABWC_DIR"
touch "$LABWC_DIR/autostart"
grep -q "familien-display" "$LABWC_DIR/autostart" 2>/dev/null || \
  echo "$APP_DIR/pi/kiosk.sh &  # familien-display" | sudo -u "$APP_USER" tee -a "$LABWC_DIR/autostart" >/dev/null
chown "$APP_USER": "$LABWC_DIR/autostart"
# Fallback für ältere Desktops (wayfire / LXDE): XDG-Autostart
AUTOSTART_DIR="$APP_HOME/.config/autostart"
sudo -u "$APP_USER" mkdir -p "$AUTOSTART_DIR"
cat <<EOF | sudo -u "$APP_USER" tee "$AUTOSTART_DIR/familien-display.desktop" >/dev/null
[Desktop Entry]
Type=Application
Name=Familien-Display
Exec=$APP_DIR/pi/kiosk.sh
X-GNOME-Autostart-enabled=true
EOF

# ---------- Bildschirm nie abschalten, automatisch anmelden ----------
if command -v raspi-config >/dev/null; then
  echo "==> Bildschirmschoner des Systems aus, Desktop-Autologin an"
  sudo raspi-config nonint do_blanking 1 || true
  sudo raspi-config nonint do_boot_behaviour B4 || true
fi

IP="$(hostname -I | awk '{print $1}')"
cat <<EOF

✅ Fertig!

   Display:  startet nach einem Neustart automatisch   (sudo reboot)
   Handys:   http://$IP:$PORT   oder   http://$(hostname).local:$PORT
   Ring:     cd $APP_DIR && npm run ring-login   (siehe README)

EOF
