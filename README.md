# 🏡 Familien-Display

Ein selbstgebauter digitaler Familienkalender für die Wand, angelehnt an den
[Dæly Calendar](https://daely-shop.com/). Er läuft auf einem **günstigen Android-Tablet** oder einem **Raspberry Pi** mit **Touchscreen im Bilderrahmen**,
bindet **iPhone- und Android-Kalender** ein und zeigt das Bild der **Ring-Türklingel**, sobald es klingelt.
Ein Abo oder eine Cloud braucht ihr nicht, alle Daten bleiben bei euch zu Hause.

| Funktion | Was sie macht |
|---|---|
| 📅 **Kalender** | Tag/Woche/Monat. Kalender von iPhone (iCloud), Android (Google) und Outlook werden alle 10 Min. synchronisiert, wiederkehrende Termine eingeschlossen. Eigene Familientermine legt ihr direkt am Display oder am Handy an. |
| ✅ **Aufgaben & Routinen** | Pro Person, sortiert nach Morgens/Tagsüber/Abends. Aufgaben können einmalig, täglich oder an bestimmten Wochentagen sein. Für erledigte Aufgaben gibt es ⭐ Sterne (gut für Kinder), überfällige werden markiert. |
| 🍽️ **Essensplan** | Wochenplan für Frühstück, Mittag und Abend. Zuletzt gekochte Gerichte lassen sich mit einem Tipp übernehmen. Das Abendessen erscheint auch im Kalender. |
| 🛒 **Listen** | Einkaufsliste, To-dos und beliebige weitere Listen. Abhaken geht vom Handy aus, die Änderung ist sofort auch an der Wand zu sehen. |
| 🔔 **Ring** | Beim Klingeln zeigt das Display das Kamerabild im Vollbild mit Gong, auf Wunsch auch als Livebild. Bewegungen erscheinen als kleiner Hinweis. Außerdem: Kameraübersicht, Licht schalten und Status der Ring-Alarmanlage. |
| 📺 **Streaming** | Kacheln für YouTube, Netflix, Prime Video und Twitch. Disney+, ARD und ZDF lassen sich zuschalten, eigene Dienste hinzufügen. Auf dem Tablet öffnen die Kacheln die echten Apps. Am Pi gibt es einen 🏠-Knopf zurück, und beim Klingeln springt das Display automatisch zur Kamera. |
| 🖼️ **Fotorahmen** | Läuft als Diashow, wenn niemand das Display benutzt, mit Uhr und nächstem Termin. Fotos ladet ihr vom Handy hoch, auch iPhone-Fotos im HEIC-Format. |
| 🌤️ **Wetter** | Aktuell, stündlich und für 7 Tage, ohne API-Schlüssel (über Open-Meteo). |
| 🌙 **Nachtmodus** | Zu einstellbaren Zeiten wird das Display dunkel und zeigt nur eine gedimmte Uhr. |
| 📱 **Handy-App** | Dieselbe Oberfläche, fürs Handy optimiert. Ihr legt sie als App auf den Home-Bildschirm. |
| ⌨️ **Bildschirmtastatur** | Deutsche QWERTZ-Tastatur direkt am Touchscreen. |

---

## 1. Welche Hardware? (Preise Stand Ende 2026)

Die Raspberry-Pi-Preise sind wegen der weltweiten Speicherknappheit (DRAM) 2026 mehrfach gestiegen.
Ein **Pi 5 mit 4 GB** kostet inzwischen rund **110 US-Dollar** statt früher 60. Für Streaming ist der Pi außerdem nicht ideal,
denn Netflix unterstützt Linux-Browser auf dem Pi offiziell nicht.

| | 🥇 **A: Android-Tablet** (empfohlen) | B: Raspberry Pi 5 + Touchmonitor | C: Mini-PC (Intel N100/N150) + Touchmonitor |
|---|---|---|---|
| **Kosten gesamt** | **≈ 120–250 €** | ≈ 330–400 € | ≈ 450–550 € |
| Bildschirm | 10–13" (Tablet) | 15,6" | 15,6" |
| Netflix / Prime / Disney+ | ✅ offizielle Apps in **HD** (Widevine L1) | ⚠️ Prime meist ok, Netflix unsicher, höchstens 720p | ✅ im Chrome-Browser, max. 720p unter Linux |
| YouTube / Twitch | ✅ Apps | ✅ Browser | ✅ Browser |
| Ring | ✅ Display-Alarm **und** offizielle Ring-App (mit Gegensprechen!) | ✅ Display-Alarm | ✅ Display-Alarm |
| Zusätzlicher Server nötig? | nein, läuft per Termux auf dem Tablet | nein | nein |
| Stromverbrauch | ≈ 2–5 W | ≈ 10–15 W | ≈ 12–20 W |
| Bastelaufwand | gering | mittel | mittel |

**Die günstigste Lösung, die auch beim Streaming am besten ist: ein Android-Tablet.** Bildschirm, Touch, Lautsprecher, WLAN und Netzteil
sind schon dabei. Netflix und Co. laufen in den offiziellen Apps in HD. Und die offizielle Ring-App läuft ebenfalls,
inklusive Gegensprechen, was am Pi nicht geht.

### Einkaufsliste A – Android-Tablet (≈ 120–250 €)

| Teil | Worauf achten | ca. Preis |
|---|---|---|
| Android-Tablet 10–13" | **Widevine L1** (sonst nur SD bei Netflix), Android 13 oder neuer, ≥ 4 GB RAM. Sehr gut für Dauerbetrieb: Geräte mit **Ladebegrenzung** wie Samsung „Akku schützen“ (lädt nur bis 85 %, damit der Akku bei Dauerstrom nicht aufquillt). Markengeräte wie das Samsung Galaxy Tab A-Serie oder Lenovo Tab sind sicherer als No-Name-Angebote, deren Widevine-Angabe oft nicht stimmt. | 100–220 € |
| Wandhalterung | Tablet-Wandhalterung mit Kabelführung **oder** ein Bilderrahmen wie in Kapitel 2 | 15–30 € |
| Kabel | USB-C-Kabel, 2–3 m, flach und weiß, plus das Netzteil des Tablets | 10 € |

➡️ Einrichtung: siehe **[Kapitel 3b](#3b-android-tablet-einrichten-ohne-pi)**.

### Einkaufsliste B – Raspberry Pi (≈ 330–400 €)

| Teil | Empfehlung | ca. Preis |
|---|---|---|
| Rechner | **Raspberry Pi 5, 4 GB** (2 GB reichen nicht für Streaming) | ≈ 110–125 € |
| Kühlung | Offizieller *Active Cooler* für den Pi 5 | 6 € |
| Netzteil | Offizielles **27 W USB-C** Netzteil für den Pi 5 | 13 € |
| Speicher | microSD **32 GB, A2** | 12 € |
| Bildschirm | **15,6" tragbarer Monitor mit Touch**, 1920×1080, *Mini-HDMI + USB-C*, **mit Lautsprechern** (für Gong und Streaming-Ton) | 110–160 € |
| Strom Monitor | USB-C-PD-Netzteil (≥ 18 W) für den Monitor | 15 € |
| Kabel | Micro-HDMI → Mini-HDMI, USB-A → USB-C (für Touch), flaches Verlängerungskabel | 15 € |
| Rahmen | Objekt- bzw. Tiefenrahmen **ca. 40 × 30 cm, ≥ 4 cm tief** | 20–30 € |

> **Spartipps für den Pi:** Ein **gebrauchter Pi 4 (4 GB)** kostet oft deutlich weniger und reicht für Kalender und Ring.
> Streaming im Browser ruckelt darauf aber eher. Die Raspberry-Pi-Händler verkaufen 2026 außerdem nur noch zu den neuen, höheren Listenpreisen.
> **Wichtig:** Der Pi 5 kann den Monitor über USB **nicht** mit Strom versorgen. Der Monitor braucht deshalb ein eigenes USB-C-Netzteil.

**Variante C** (Mini-PC) ist am stärksten, aber am teuersten. Mit 16 GB kosten N100/N150-Geräte derzeit ab etwa 300 €.
Sie lohnt sich nur, wenn ihr einen großen Bildschirm **und** flüssiges Streaming im Browser wollt.
Unter Debian/Ubuntu installiert ihr dort **Google Chrome** statt Chromium, denn Chrome bringt Widevine mit. Die Kiosk-Erweiterung ladet ihr dann einmalig per Hand
(`chrome://extensions` → Entwicklermodus → „Entpackte Erweiterung laden“ → `pi/kiosk-extension`), weil Chrome den Startparameter dafür nicht mehr unterstützt.

## 2. Rahmen bauen

```
  Vorderseite                       Querschnitt (Seitenansicht)
 ┌──────────────────────────┐       Wand │▓│ Rahmenrückwand (Ausschnitt für Lüftung)
 │ ┌──────────────────────┐ │            │▓│  ┌─ Pi 5 mit Lüfter (mit Abstandshaltern)
 │ │                      │ │            │▓│  ▼
 │ │   Touchscreen        │ │            │▓│[Pi]
 │ │   (Passepartout-     │ │            │▓│████████  ← Monitor
 │ │    Ausschnitt =      │ │            │▓│▒▒▒▒▒▒▒▒  ← Passepartout
 │ │    sichtbare Fläche) │ │            │▓│          (KEIN Glas – sonst kein Touch!)
 │ └──────────────────────┘ │
 └──────────────────────────┘
```

1. **Glas raus.** Durch Glas funktioniert der Touch nicht.
2. Den **sichtbaren Bildbereich** des Monitors ausmessen (bei 15,6" etwa 34,5 × 19,4 cm) und das Passepartout genau so ausschneiden. Es verdeckt den Monitorrand und sieht dadurch wertig aus.
3. Den Monitor von hinten einlegen und mit Filzstreifen oder Schaumstoff-Klebepads fixieren.
4. In die **Rückwand** ein Fenster für den Pi und ein paar Lüftungslöcher sägen. Den Pi mit Abstandshaltern oder doppelseitigem Klebeband auf die Rückwand setzen, mit dem Lüfter zur Luft hin.
5. **Aufhängen:** Mit einer French-Cleat-Leiste (zwei Leisten, im 45°-Winkel geschnitten) hängt der Rahmen bündig an der Wand. Unten bleibt ein Spalt für das Kabel.
6. **Kabel:** Eine Doppelsteckdose oder einen kleinen USB-C-PD-Lader mit zwei Ports hinter den Rahmen legen. So führt nur **ein** flaches weißes Kabel zur Steckdose. Noch schöner wird es mit einer Unterputzdose hinter dem Rahmen.

Als Tischaufsteller funktioniert der Monitor auch mit seinem eigenen Ständer oder Cover.

## 3. Raspberry Pi einrichten

1. Mit dem **Raspberry Pi Imager** *Raspberry Pi OS (64-bit) mit Desktop* auf die SD-Karte schreiben.
   Dabei unter „Einstellungen“ festlegen: Hostname **`familie`**, euer WLAN, Benutzer und Passwort, und **SSH aktivieren**.
2. Den Pi starten und per SSH verbinden (`ssh pi@familie.local`) oder direkt am Display ein Terminal öffnen.
3. Die Software holen und installieren:

```bash
sudo apt-get install -y git
git clone <URL-dieses-Repos> ~/familien-display
cd ~/familien-display
bash pi/install.sh
sudo reboot
```

Nach dem Neustart öffnet sich das Display automatisch im Vollbild.

Das Installationsskript erledigt Folgendes:
- Es installiert Node.js 22, ffmpeg (für das Ring-Livebild), Chromium und eine Emoji-Schrift.
- Es richtet den Dienst `familien-display` ein, der beim Booten startet und nach Abstürzen automatisch neu startet.
- Es startet Chromium im **Kiosk-Modus** (`pi/kiosk.sh`).
- Es schaltet den Bildschirmschoner des Systems ab und meldet den Desktop automatisch an.

**Nützliche Befehle**

```bash
sudo systemctl status familien-display     # läuft der Server?
journalctl -u familien-display -f          # Logs ansehen
sudo systemctl restart familien-display    # neu starten
cd ~/familien-display && git pull && npm ci --omit=dev && sudo systemctl restart familien-display   # Update
```

**Bild steht auf dem Kopf oder Touch ist verdreht?** Im Desktop-Menü unter *Einstellungen → Screen Configuration* das Bild drehen. Falls der Touch danach nicht passt, im selben Programm unter *Touchscreen* den Monitor auswählen, damit die Berührungen dem richtigen Bildschirm zugeordnet werden.

## 3b. Android-Tablet einrichten (ohne Pi)

Der Server läuft dabei direkt auf dem Tablet, in der Linux-Umgebung **Termux**. Ihr braucht keine weitere Hardware.

1. **Termux** und **Termux:Boot** aus **F-Droid** installieren (f-droid.org). Die alte Play-Store-Version von Termux funktioniert nicht mehr.
   Termux:Boot einmal öffnen, damit Android den Autostart erlaubt.
2. In Termux eingeben:
   ```bash
   pkg install -y git
   git clone <URL-dieses-Repos> ~/familien-display
   bash ~/familien-display/android/termux-setup.sh
   ```
3. In **Chrome** `http://localhost:8080/?kiosk=1` öffnen → ⋮ → **„Zum Startbildschirm hinzufügen“**. Die Kachel startet dann im Vollbild.
4. Android-Einstellungen:
   - **Termux → Akku → „Nicht eingeschränkt“**, sonst beendet Android den Server.
   - **Entwickleroptionen → „Wach bleiben“**, damit der Bildschirm beim Laden anbleibt.
   - **Akku schützen / Ladebegrenzung** einschalten, falls vorhanden.
   - Die **Netflix-, Prime-Video-, YouTube- und Twitch-Apps** aus dem Play Store installieren und dort anmelden.
   - Optional die **Ring-App** installieren. Sie meldet das Klingeln auch, während ein Film läuft, und ihr könnt mit der Tür sprechen.
5. Ring verbinden: `cd ~/familien-display && npm run ring-login`. Danach Termux beenden und wieder öffnen, oder das Tablet neu starten.

Die Handys im WLAN öffnen `http://<IP-des-Tablets>:8080`. Die Adresse zeigt das Setup-Skript am Ende an.
Tipp: Im Router dem Tablet eine **feste IP** geben.

## 4. Kalender verknüpfen (iPhone & Android)

Am Display (oder am Handy) **⚙️ Optionen → Kalender verknüpfen → + Kalender hinzufügen** öffnen. Pro Person könnt ihr einen oder mehrere Kalender eintragen. Den Kalender einer Person zuordnen, dann bekommt er ihre Farbe.

| Woher | So bekommt ihr die ICS-Adresse |
|---|---|
| **iPhone / iCloud** | Kalender-App → unten **„Kalender“** → ⓘ neben dem gewünschten Kalender → **„Öffentlicher Kalender“** einschalten → **„Link teilen“**. Der Link beginnt mit `webcal://`. Das ist richtig so, er wird automatisch umgewandelt. |
| **Android / Google** | Am PC **calendar.google.com** öffnen → ⚙️ Einstellungen → links den Kalender wählen → **„Privatadresse im iCal-Format“** kopieren. |
| **Outlook / Microsoft 365** | outlook.com → ⚙️ → Kalender → **Freigegebene Kalender** → **„Kalender veröffentlichen“** → ICS-Link kopieren. |

Mit **„Testen“** prüft ihr den Link. Nach dem Speichern zeigt ein grüner Punkt, dass der Abruf klappt.

> Die verknüpften Kalender werden nur **gelesen**. Neue Termine, die ihr am Display anlegt, landen im gemeinsamen
> **Familienkalender**. Den könnt ihr auf den Handys abonnieren: `http://familie.local:8080/familie.ics`
> (iPhone: Einstellungen → Kalender → Accounts → Account hinzufügen → Andere → Kalenderabo hinzufügen).

## 5. Ring-Türklingel verbinden

Einmalig auf dem Pi ausführen:

```bash
cd ~/familien-display
npm run ring-login        # Ring-E-Mail, Passwort und Bestätigungscode eingeben
sudo systemctl restart familien-display
```

Der Schlüssel wird in `data/ring-token.json` gespeichert und erneuert sich danach selbst.
In der Ring-App taucht anschließend unter *Control Center → Autorisierte Clients* ein Gerät namens **„Familien-Display“** auf.

**Was dann passiert**

- **Es klingelt:** Ein Gong ertönt, das Kamerabild erscheint im Vollbild, und mit **▶ Livebild** seht ihr das Livevideo. Nach 90 Sekunden schließt sich die Ansicht von selbst.
- **Bewegung erkannt:** Ein kleiner Hinweis mit Bild erscheint (abschaltbar).
- **Menüpunkt 🔔 Tür:** Alle Kameras mit aktuellem Bild, Livebild, Licht an/aus und den letzten Ereignissen.
- **Ring Alarm:** Der aktuelle Modus (Zuhause/Abwesend/Aus) steht oben in der Kopfzeile.
- In **⚙️ Optionen** gibt es eine **Testklingel**, mit der ihr alles ohne echtes Klingeln ausprobieren könnt.

**Gut zu wissen**

- Die Anbindung nutzt die inoffizielle Bibliothek [`ring-client-api`](https://github.com/dgreif/ring), die auch Homebridge und Home Assistant verwenden. Ring kann daran jederzeit etwas ändern.
- **Sprechen und Tür öffnen** gehen weiterhin über die Ring-App am Handy.
- Das Livebild kostet bei Akku-Kameras Strom. Es beendet sich deshalb nach spätestens 3 Minuten.
- Bei Kameras mit **Ende-zu-Ende-Verschlüsselung** gibt es kein Livebild und keine Schnappschüsse von Drittanbietern. Die Klingel-Meldung kommt trotzdem an.

## 5b. Streaming (YouTube, Netflix, Prime Video, Twitch)

Unter **📺 Streaming** erscheinen große Kacheln. Unter **⚙️ Optionen → Streaming** schaltet ihr weitere Dienste zu (Disney+, ARD, ZDF)
oder fügt eigene hinzu, z. B. Spotify mit `https://open.spotify.com/`.

| Gerät | Was passiert beim Antippen |
|---|---|
| **Android-Tablet / -Handy** | Die **App** des Dienstes öffnet sich. Ist sie nicht installiert, öffnet sich die Webseite. Zurück kommt ihr mit der Zurück-Geste. |
| **iPhone / iPad** | Die App öffnet sich, falls installiert, sonst die Webseite. |
| **Raspberry Pi / Mini-PC** | Der Dienst öffnet sich im Vollbild-Browser. Oben links erscheint ein **🏠-Knopf** zurück zum Kalender. **Klingelt es, pausiert das Video**, und das Display springt automatisch zum Kamerabild. Das erledigt die Kiosk-Erweiterung in `pi/kiosk-extension`, die `pi/kiosk.sh` automatisch lädt. |

**Netflix & Prime am Raspberry Pi:** Das Installationsskript richtet den Kopierschutz **Widevine** (`libwidevinecdm0`) ein.
YouTube und Twitch laufen problemlos. **Prime Video** läuft meistens. Bei **Netflix** ist das Ergebnis unsicher, weil Netflix Chromium auf dem Pi nicht offiziell unterstützt.
Falls Netflix den Browser ablehnt, könnt ihr eine andere Browser-Kennung probieren. Dazu in `~/.config/labwc/autostart` vor den Aufruf schreiben:
`KIOSK_USER_AGENT="Mozilla/5.0 (X11; CrOS aarch64 15359.58.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"`.
Das ist ein Workaround ohne Garantie. Mehr als 720p liefern die Dienste Linux-Browsern ohnehin nicht. Wer Netflix zuverlässig will, nimmt das Android-Tablet.

## 6. Auf den Handys nutzen

Alle im WLAN können die Oberfläche am Handy öffnen: **`http://familie.local:8080`**. Falls `.local` nicht funktioniert, nehmt die IP-Adresse des Pi.

- **iPhone:** In Safari öffnen → Teilen → **„Zum Home-Bildschirm“**
- **Android:** In Chrome öffnen → ⋮ → **„Zum Startbildschirm hinzufügen“**

Von dort könnt ihr Termine anlegen, die Einkaufsliste im Supermarkt abhaken oder Fotos für die Diashow hochladen.
Jede Änderung ist sofort an der Wand zu sehen.

**Von unterwegs:** Installiert [Tailscale](https://tailscale.com/) (kostenlos) auf dem Pi und den Handys:
`curl -fsSL https://tailscale.com/install.sh | sh && sudo tailscale up`.
Danach erreicht ihr das Display überall unter `http://familie:8080`, ohne Portfreigabe im Router.

## 7. Einstellungen am Display

- **Familie:** Namen, Farben und Symbole der Personen
- **Display:** Wetter-Ort, nach wie vielen Minuten die Diashow startet, Sekunden pro Foto, Nachtmodus (von/bis), Wochenbeginn
- **PIN:** Optional, damit Kinder die Einstellungen nicht verstellen
- **Display-Modus:** Kiosk-Funktionen (Diashow, Gong, Bildschirmtastatur, Nachtmodus) laufen nur auf dem Gerät, das mit `?kiosk=1` geöffnet wurde. Das richtet `pi/kiosk.sh` automatisch ein.

Den Bildschirm nachts **komplett ausschalten** (spart Strom, aber dann weckt eine Berührung ihn nicht) erledigt `pi/display.sh` per Cronjob. Beispiele stehen in der Datei.

## 8. Entwickeln & ausprobieren (ohne Pi)

```bash
npm install
npm run demo        # Demo-Modus mit simulierter Ring-Klingel → http://localhost:8080/?kiosk=1
npm test            # Tests für den Kalender-Import
```

**Aufbau**

```
server/index.js      Express-Server, REST-API, Live-Updates (Server-Sent Events)
server/calendar.js   ICS-Abruf & Auflösen von Wiederholungen (node-ical)
server/ring.js       Ring: Klingel/Bewegung, Schnappschüsse, Livebild (WebRTC → ffmpeg → HLS)
server/weather.js    Open-Meteo Wetter & Ortssuche
server/store.js      JSON-Datenbank (data/db.json, atomar geschrieben)
public/              Oberfläche (reines HTML/CSS/JS, kein Build-Schritt)
pi/                  Installation, systemd-Dienst, Kiosk-Start, Display an/aus
pi/kiosk-extension/  Chromium-Erweiterung: 🏠-Knopf beim Streaming, Rücksprung beim Klingeln
android/             Betrieb direkt auf einem Android-Tablet (Termux)
scripts/ring-login.js  Einmalige Ring-Anmeldung
```

**Datensicherung:** Alles liegt in `data/` (Termine, Aufgaben, Listen, Einstellungen, Ring-Schlüssel) und `photos/`.
Diese beiden Ordner gelegentlich kopieren, z. B. `scp -r pi@familie.local:familien-display/{data,photos} .`

**Sicherheit:** Der Server ist nur für euer Heimnetz gedacht. Gebt ihn **nicht** per Portfreigabe ins Internet frei, sondern nutzt für den Zugriff von unterwegs Tailscale.
