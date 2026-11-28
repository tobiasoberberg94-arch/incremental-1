package de.lernfuchs.app.data

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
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


/** Schickt den Tagesbericht an eine von den Eltern hinterlegte Adresse (z. B. einen Home-Assistant-Webhook). */
object ReportSender {
    /** In Tests austauschbar. Wirft bei Fehlern. */
    var post: (url: String, json: String) -> Unit = ::httpPost

    /** Nur https – der Bericht enthält Lerndaten eines Kindes. */
    fun validUrl(url: String): Boolean =
        runCatching { URL(url.trim()).let { it.protocol == "https" && it.host.isNotBlank() } }.getOrDefault(false)

    fun body(state: AppState, today: LocalDate): String = buildJsonObject {
        put("title", "Lernfuchs – Tagesbericht ${state.profile.childName}".trim())
        put("message", ReportLogic.daily(state, today))
        put("date", today.toString())
    }.toString()

    /** Sendet den Bericht. Ergebnis: null bei Erfolg, sonst eine Meldung für die Eltern. */
    fun send(state: AppState, today: LocalDate): String? {
        val url = state.settings.reportWebhook.trim()
        if (!validUrl(url)) return "Die Adresse muss mit https:// beginnen."
        return try {
            post(url, body(state, today))
            null
        } catch (e: Exception) {
            "Der Bericht konnte nicht gesendet werden (${e.message ?: e.javaClass.simpleName})."
        }
    }

    private fun httpPost(url: String, json: String) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(json.toByteArray()) }
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Antwort $code")
        } finally {
            connection.disconnect()
        }
    }
}
