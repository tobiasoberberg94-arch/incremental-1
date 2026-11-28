package de.lernfuchs.app.data

import kotlinx.serialization.Serializable

/** Alles, was die App weiß. Wird als eine JSON-Datei auf dem Gerät gespeichert. */
@Serializable
data class AppState(
    val profile: Profile = Profile(),
    /** Wochentag (1 = Montag … 5 = Freitag) → Fächer an diesem Tag. */
    val timetable: Map<Int, List<String>> = emptyMap(),
    val exams: List<Exam> = emptyList(),
    val materials: List<Material> = emptyList(),
    val cards: List<Card> = emptyList(),
    val quiz: List<QuizQuestion> = emptyList(),
    val quizAnswers: List<QuizAnswer> = emptyList(),
    val reviews: List<Review> = emptyList(),
    val mockExams: List<MockExam> = emptyList(),
    val settings: Settings = Settings(),
    /** Fach → Lehrplan-Themen des Schuljahres (von den Eltern eingetragen). */
    val curriculum: Map<String, String> = emptyMap(),
    /** Termine aus importierten Kalendern (IServ, Familienkalender). */
    val events: List<CalEvent> = emptyList(),
    val projects: List<Project> = emptyList(),
    val drumPatterns: List<DrumPattern> = emptyList(),
    val vocabResults: List<VocabResult> = emptyList(),
)

@Serializable
data class Profile(
    val childName: String = "",
    val schoolType: String = "Gymnasium",
    val grade: Int = 7,
    val onboarded: Boolean = false,
    /** Bundesland (für Lehrplan-Vorschläge) oder leer. */
    val state: String = "",
)

@Serializable
data class Settings(
    val model: String = "claude-opus-5-5",
    /** Salted SHA-256 der Eltern-PIN, leer = noch keine PIN vergeben. */
    val parentPinHash: String = "",
    val remindersOn: Boolean = true,
    val reminderHour: Int = 17,
    val newCardsPerDay: Int = 20,
    /** iCal-Adressen (https), z. B. der IServ-Kalender und der Familienkalender. */
    val calendarUrls: List<String> = emptyList(),
    /** Zeitpunkt des letzten erfolgreichen Kalender-Abgleichs (ISO-Datum/Zeit) oder leer. */
    val calendarSyncedAt: String = "",
    /** https-Adresse, an die abends der Tagesbericht geschickt wird (z. B. Home-Assistant-Webhook), oder leer. */
    val reportWebhook: String = "",
    val reportHour: Int = 19,
)

/** Echte Klassenarbeit aus dem Schulkalender. */
@Serializable
data class Exam(val id: String, val subject: String, val date: String, val topics: String = "")

/**
 * Das, was der Tutor aus fotografierten Seiten gelernt hat. Die Fotos selbst
 * werden nie gespeichert – nur diese selbst formulierte Zusammenfassung.
 */
@Serializable
data class Material(
    val id: String,
    val subject: String,
    val title: String,
    val summary: String,
    val keyPoints: List<String> = emptyList(),
    val date: String,
)

@Serializable
data class Card(
    val id: String,
    val subject: String,
    val front: String,
    val back: String,
    val materialId: String? = null,
    /** Leitner-Fach: 0 = neu, 1…6 = immer größere Abstände. */
    val box: Int = 0,
    val due: String,
    val reps: Int = 0,
    val lapses: Int = 0,
    val firstSeen: String? = null,
)

@Serializable
data class QuizQuestion(
    val id: String,
    val subject: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String = "",
    val materialId: String? = null,
)

@Serializable
data class QuizAnswer(val date: String, val questionId: String, val chosen: Int, val correct: Boolean)

@Serializable
data class Review(val date: String, val cardId: String, val subject: String, val correct: Boolean)

@Serializable
data class ExamTask(
    val number: Int,
    val text: String,
    val points: Int,
    val answer: String = "",
    val awarded: Double? = null,
    val feedback: String = "",
)

@Serializable
data class MockExam(
    val id: String,
    val subject: String,
    val title: String,
    val date: String,
    val minutes: Int = 45,
    val tasks: List<ExamTask> = emptyList(),
    val overallFeedback: String = "",
    val grade: Int? = null,
    val finished: Boolean = false,
) {
    val maxPoints: Int get() = tasks.sumOf { it.points }
    val points: Double get() = tasks.sumOf { it.awarded ?: 0.0 }
}

/** Kalendertermin. `time` ist leer bei ganztägigen Terminen, sonst "HH:mm". `source` ist die iCal-Adresse. */
@Serializable
data class CalEvent(val id: String, val title: String, val date: String, val time: String = "", val source: String = "")

/** Eigenes Projekt des Kindes (Referat, Präsentation, AG …) mit daraus erzeugten Dokumenten. */
@Serializable
data class Project(
    val id: String,
    val title: String,
    val subject: String = "",
    val notes: String = "",
    val created: String,
    val outputs: List<ProjectOutput> = emptyList(),
)

@Serializable
data class ProjectOutput(val id: String, val kind: String, val text: String, val date: String)

/**
 * Schlagzeug-Übung als Raster: jede Stimme ist eine gleich lange Zeichenkette,
 * 'x' = Schlag, '-' = Pause, je Zeichen eine Sechzehntel (16 Zeichen = ein 4/4-Takt).
 */
@Serializable
data class DrumPattern(
    val id: String,
    val name: String,
    val bpm: Int = 80,
    val hihat: String,
    val snare: String,
    val bass: String,
    val tip: String = "",
)

@Serializable
data class VocabResult(val date: String, val subject: String, val correct: Int, val total: Int)

val DEFAULT_SUBJECTS = listOf(
    "Mathematik", "Deutsch", "Englisch", "Biologie", "Physik", "Chemie", "Geschichte",
    "Erdkunde", "Politik", "Französisch", "Latein", "Informatik", "Musik", "Kunst", "Religion", "Sport",
)

val SCHOOL_TYPES = listOf("Grundschule", "Gymnasium", "Realschule", "Gesamtschule", "Hauptschule", "Oberschule")

val WEEKDAYS = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag")

val GERMAN_STATES = listOf(
    "Baden-Württemberg", "Bayern", "Berlin", "Brandenburg", "Bremen", "Hamburg", "Hessen", "Mecklenburg-Vorpommern",
    "Niedersachsen", "Nordrhein-Westfalen", "Rheinland-Pfalz", "Saarland", "Sachsen", "Sachsen-Anhalt",
    "Schleswig-Holstein", "Thüringen",
)
