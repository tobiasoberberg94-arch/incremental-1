#!/data/data/com.termux/files/usr/bin/bash
# Familien-Display direkt auf einem Android-Tablet betreiben (ohne Raspberry Pi).
# Voraussetzung: Termux und Termux:Boot aus F-Droid installiert (NICHT die alte Play-Store-Version).
# Aufruf in Termux:   bash android/termux-setup.sh
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
echo "==> Pakete installieren (Node.js, ffmpeg)"
pkg update -y
pkg install -y nodejs-lts ffmpeg git

echo "==> Abhängigkeiten installieren"
cd "$APP_DIR"
# --ignore-scripts: überspringt den ffmpeg-Download (wir nutzen das ffmpeg von Termux)
npm install --omit=dev --ignore-scripts
mkdir -p data photos

echo "==> Autostart nach dem Einschalten (Termux:Boot)"
mkdir -p ~/.termux/boot
cat > ~/.termux/boot/familien-display.sh <<BOOT
#!/data/data/com.termux/files/usr/bin/bash
termux-wake-lock
exec bash "$APP_DIR/android/run.sh"
BOOT
chmod +x ~/.termux/boot/familien-display.sh "$APP_DIR/android/run.sh"

echo "==> Server jetzt starten"
termux-wake-lock || true
nohup bash "$APP_DIR/android/run.sh" >/dev/null 2>&1 &
sleep 3

cat <<MSG

✅ Fertig! Der Server läuft auf dem Tablet.

  1. Chrome öffnen:  http://localhost:8080/?kiosk=1
     → ⋮ → „Zum Startbildschirm hinzufügen“ (startet dann im Vollbild)
  2. Ring verbinden:  cd $APP_DIR && npm run ring-login
  3. Android-Einstellungen:
     - Akku-Optimierung für Termux AUS (Einstellungen → Apps → Termux → Akku → Nicht eingeschränkt)
     - Entwickleroptionen → „Wach bleiben“ (Bildschirm bleibt beim Laden an)
     - Samsung: Akku → „Akku schützen“ (lädt nur bis 85 % – wichtig bei Dauerbetrieb!)
  Handys im WLAN:  http://$(ip -4 addr show wlan0 2>/dev/null | awk '/inet /{sub("/.*","",\$2); print \$2}'):8080

MSG
