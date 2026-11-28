# Lernfuchs 🦊

Eine Android-App, die ein Schulkind jeden Tag beim Lernen begleitet: Das Kind fotografiert, was im
Unterricht dran war – die App macht daraus Karteikarten, ein tägliches Quiz und Probe-Klassenarbeiten.
Eltern sehen im PIN-geschützten Bereich den Lernstand.

## Was die App kann

| Bereich | Funktion |
| --- | --- |
| **Heute gelernt** | Zeigt die Fächer des Tages laut Stundenplan. Buch- oder Heftseiten fotografieren (oder aus der Galerie wählen) → die KI erstellt Zusammenfassung, Merksätze, Karteikarten und Quizfragen. |
| **Heute üben** | Karteikarten nach dem Leitner-System: Gewusstes kommt in wachsenden Abständen wieder (1, 2, 4, 8, 16, 32 Tage), Nichtgewusstes noch in derselben Runde und am nächsten Tag. Vorlesen per Sprachausgabe. |
| **Quiz des Tages** | Jeden Tag eine Multiple-Choice-Frage, bevorzugt aus den Fächern von heute, mit Erklärung. |
| **Probe-Klassenarbeit** | Vor einer eingetragenen Klassenarbeit: 45-Minuten-Arbeit aus dem fotografierten Stoff, Antworten tippen oder diktieren, Korrektur mit Punkten, Note und Tipps. |
| **Abfragen** | Mündliches Abfragen: Der Lernfuchs liest die Frage vor, das Kind antwortet per Stimme oder Tastatur; die KI bewertet auch anders formulierte Antworten und ermuntert. Ohne KI: selbst einschätzen. |
| **Vokabeltest** | Schriftlicher Test aus den Karten eines Fachs, Auswertung auf dem Gerät (Artikel, Mehrfachlösungen und ein Tippfehler werden toleriert), mit Note. |
| **Termine** | iCal-Adressen (z. B. IServ-Schulkalender, Familienkalender) werden abgeglichen: nächste Termine auf dem Startbildschirm, erkannte Klassenarbeiten werden automatisch eingetragen. |
| **Projekte** | Eigene Projekte als Dokument ablegen (tippen, diktieren, Notizen fotografieren); daraus Präsentation, Handout, Anleitung, Zusammenfassung oder Publikumsquiz ableiten; ein Coach stellt fordernde Rückfragen. |
| **Schlagzeug** | Noten fotografieren → Erklärung und Übungsraster (Hi-Hat, Snare, Bass); neue Übungen dazu (KI oder Offline-Varianten), Anhören mit wählbarem Tempo. |
| **Fragen** | Chat mit dem Tutor („Erklär mir das Simple Past“), Spracheingabe und Vorlesen. |
| **Mein Stoff** | Alles Gelernte nach Fach, eigene Karten anlegen, Stoff wieder löschen. |
| **Eltern** | PIN-geschützt: Lernstand (Serie, Wochenverlauf, Trefferquote je Fach, Probearbeiten), Tagesbericht zum Teilen oder automatisch per Webhook aufs Eltern-Handy, Lehrplan-Themen je Fach (aus PDF, Adresse oder als KI-Vorschlag), Stundenplan per Foto einlesen, Kalender-Adressen, Stundenplan, Klassenarbeiten, KI-Zugang, Erinnerungen, Sicherung. Im Probemodus können Eltern alles ausprobieren, ohne den Lernstand zu verändern. |
| **Erinnerungen** | Tägliche Benachrichtigung zur gewählten Uhrzeit: offene Karten, offenes Quiz, Klassenarbeit in den nächsten 7 Tagen. |

## Einrichten

1. APK installieren (siehe „Bauen“) und Name, Schulform und Klasse eingeben.
2. **Eltern → PIN festlegen → KI-Zugang**: einen Anthropic-API-Schlüssel von
   [console.anthropic.com](https://console.anthropic.com) eintragen. Die Nutzung wird dort nach Verbrauch abgerechnet;
   das Modell (Opus/Sonnet/Haiku 5.5) ist im Elternbereich wählbar.
3. **Stundenplan** und **Klassenarbeiten** eintragen.

Ohne API-Schlüssel funktionieren selbst angelegte Karteikarten, das Üben und die Erinnerungen; Foto-Auswertung,
Probearbeiten, Projekt-Dokumente, das Auswerten von Schlagzeugnoten und der Chat brauchen die KI. Vokabeltest, Kalender-Abgleich und
Schlagzeug-Übungen (Starter und Offline-Varianten) funktionieren ohne.

### Tagesbericht automatisch erhalten (z. B. mit Home Assistant)

Unter **Eltern → Tagesbericht** lässt sich eine https-Adresse hinterlegen. Die App schickt den Bericht dann jeden Abend
per `POST` als JSON dorthin: `{"title": "…", "message": "…", "date": "2026-11-30"}`. In Home Assistant genügt eine
Automation mit Webhook-Auslöser, die `{{ trigger.json.message }}` als Benachrichtigung an die Eltern-Handys schickt.

## Datenschutz

- Lernstand, Stundenplan und Termine liegen ausschließlich im App-eigenen Speicher auf dem Gerät
  (kein Konto, kein Server, kein Cloud-Backup).
- Fotos werden verkleinert, zur Auswertung an die Claude-API von Anthropic geschickt und danach verworfen –
  gespeichert wird nur das selbst formulierte Lernmaterial.
- Der API-Schlüssel wird mit einem Schlüssel aus dem Android Keystore verschlüsselt.
- Kalender-Adressen werden nur auf dem Gerät gespeichert und direkt von dort abgerufen (nur https).
- Der Tagesbericht verlässt das Gerät nur, wenn er geteilt wird oder eine Webhook-Adresse hinterlegt ist (nur https).
- Im Elternbereich lässt sich der Lernstand als JSON-Datei sichern und wiederherstellen.

## Bauen

Voraussetzungen: JDK 17+, Android SDK (Plattform 35).

```sh
./gradlew assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # Lernlogik + Oberflächen-Tests (Robolectric, KI als Attrappe)
```

## Aufbau

```
app/src/main/java/de/lernfuchs/app/
  LernApp.kt          Application, Navigation (AppVm), MainActivity mit Sprachausgabe
  data/Models.kt      Datenmodell (eine JSON-Datei)
  data/Logic.kt       Lernlogik ohne Android: Leitner-System, Quiz-Auswahl, Noten, Statistik
  data/Ics.kt         iCal-Parser, Klassenarbeits-Erkennung, Kalender-Abgleich
  data/Vocab.kt       Antwortvergleich und Kartenauswahl für Abfragen und Vokabeltest
  data/…Logic.kt      Projekte (Prompts), Schlagzeug (Raster, Varianten, Klang), Tagesbericht
  data/Store.kt       Speichern/Laden, Sicherung, verschlüsselter API-Schlüssel
  ai/Tutor.kt         Schnittstelle zur KI
  ai/ClaudeTutor.kt   Umsetzung mit dem Anthropic-Java-SDK (strukturierte Ausgaben)
  notify/Reminders.kt Tägliche Erinnerung (WorkManager)
  ui/                 Oberfläche in Jetpack Compose
```
