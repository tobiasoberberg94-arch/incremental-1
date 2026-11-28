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
| **Fragen** | Chat mit dem Tutor („Erklär mir das Simple Past“), Spracheingabe und Vorlesen. |
| **Mein Stoff** | Alles Gelernte nach Fach, eigene Karten anlegen, Stoff wieder löschen. |
| **Eltern** | PIN-geschützt: Lernstand (Serie, Wochenverlauf, Trefferquote je Fach, Probearbeiten), Stundenplan, Klassenarbeiten, KI-Zugang, Erinnerungen, Sicherung. |
| **Erinnerungen** | Tägliche Benachrichtigung zur gewählten Uhrzeit: offene Karten, offenes Quiz, Klassenarbeit in den nächsten 7 Tagen. |

## Einrichten

1. APK installieren (siehe „Bauen“) und Name, Schulform und Klasse eingeben.
2. **Eltern → PIN festlegen → KI-Zugang**: einen Anthropic-API-Schlüssel von
   [console.anthropic.com](https://console.anthropic.com) eintragen. Die Nutzung wird dort nach Verbrauch abgerechnet;
   das Modell (Opus/Sonnet/Haiku 5.5) ist im Elternbereich wählbar.
3. **Stundenplan** und **Klassenarbeiten** eintragen.

Ohne API-Schlüssel funktionieren selbst angelegte Karteikarten, das Üben und die Erinnerungen; Foto-Auswertung,
Probearbeiten und der Chat brauchen die KI.

## Datenschutz

- Lernstand, Stundenplan und Termine liegen ausschließlich im App-eigenen Speicher auf dem Gerät
  (kein Konto, kein Server, kein Cloud-Backup).
- Fotos werden verkleinert, zur Auswertung an die Claude-API von Anthropic geschickt und danach verworfen –
  gespeichert wird nur das selbst formulierte Lernmaterial.
- Der API-Schlüssel wird mit einem Schlüssel aus dem Android Keystore verschlüsselt.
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
  data/Store.kt       Speichern/Laden, Sicherung, verschlüsselter API-Schlüssel
  ai/Tutor.kt         Schnittstelle zur KI
  ai/ClaudeTutor.kt   Umsetzung mit dem Anthropic-Java-SDK (strukturierte Ausgaben)
  notify/Reminders.kt Tägliche Erinnerung (WorkManager)
  ui/                 Oberfläche in Jetpack Compose
```
