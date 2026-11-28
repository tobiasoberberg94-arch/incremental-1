package de.lernfuchs.app.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Tagesbericht für die Eltern: was heute gelernt wurde und wo es gehakt hat. */
object ReportLogic {
    fun daily(state: AppState, today: LocalDate): String = buildString {
        val day = today.toString()
        val name = state.profile.childName.ifBlank { "dein Kind" }
        appendLine("Tagesbericht für $name – ${today.format(DateTimeFormatter.ofPattern("EEEE, dd.MM.", Locale.GERMAN))}")

        val reviews = state.reviews.filter { it.date == day }
        val quiz = Logic.todaysAnswer(state, today)
        val materials = state.materials.filter { it.date == day }
        val exams = state.mockExams.filter { it.finished && it.date == day }
        val vocab = state.vocabResults.filter { it.date == day }
        if (reviews.isEmpty() && quiz == null && materials.isEmpty() && exams.isEmpty() && vocab.isEmpty()) {
            appendLine("Heute wurde noch nicht gelernt.")
        }

        if (materials.isNotEmpty()) {
            appendLine("📷 Neu fotografiert: " + materials.joinToString("; ") { "${it.subject} – ${it.title}" })
        }
        if (reviews.isNotEmpty()) {
            val cards = reviews.map { it.cardId }.distinct().size
            val right = reviews.count { it.correct }
            appendLine("🗂️ $cards Karten geübt, ${right * 100 / reviews.size} % der Antworten gewusst.")
            // Karten, die heute mindestens einmal nicht gewusst wurden – das sind die Stolpersteine.
            val missed = reviews.filter { !it.correct }.map { it.cardId }.distinct()
                .mapNotNull { id -> state.cards.firstOrNull { it.id == id } }
            if (missed.isNotEmpty()) {
                appendLine("❌ Noch unsicher: " + missed.take(5).joinToString("; ") { "${it.front} (${it.subject})" } +
                    if (missed.size > 5) " und ${missed.size - 5} weitere" else "")
            }
        }
        quiz?.let { appendLine(if (it.correct) "🧠 Quiz des Tages: richtig." else "🧠 Quiz des Tages: falsch beantwortet.") }
        vocab.forEach { appendLine("📝 Vokabeltest ${it.subject}: ${it.correct} von ${it.total} richtig.") }
        exams.forEach { appendLine("📋 Probearbeit ${it.subject}: Note ${it.grade} (${it.points.toInt()} von ${it.maxPoints} Punkten).") }

        val streak = Logic.streak(state, today)
        if (streak > 1) appendLine("🔥 $streak Tage in Folge gelernt.")
        Logic.nextExam(state, today)?.let { exam ->
            val days = Logic.daysUntil(exam.date, today)
            if (days <= 14) appendLine("⏰ Nächste Klassenarbeit: ${exam.subject} am ${Logic.germanDate(exam.date)} (in $days Tagen).")
        }
    }.trim()
}
