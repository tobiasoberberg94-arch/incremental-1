package de.lernfuchs.app.data

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

/** Ergebnis eines Antwortvergleichs. FAST = ein Tippfehler in einem längeren Wort. */
enum class Match { RICHTIG, FAST, FALSCH }

/** Antwortvergleich und Kartenauswahl fürs Abfragen und den Vokabeltest – reine Logik ohne Android. */
object Vocab {
    /** Führende Artikel/Partikel, die beim Vergleich keine Rolle spielen. */
    val ARTICLES = setOf("der", "die", "das", "ein", "eine", "the", "a", "an", "to")

    /** Ab dieser Wortlänge wird ein einzelner Tippfehler verziehen. */
    const val TYPO_MIN_LENGTH = 5

    /**
     * Vergleicht die Antwort des Kindes mit der Musterlösung.
     * [expected] darf mehrere Lösungen enthalten (getrennt durch Komma, Semikolon oder Schrägstrich) – eine genügt.
     * Groß-/Kleinschreibung, Leerraum, Satzzeichen und führende Artikel sind egal, Zusätze in Klammern optional.
     */
    fun check(expected: String, given: String): Match {
        val solutions = candidates(expected)
        if (solutions.isEmpty()) return Match.FALSCH
        fun best(answers: List<List<String>>): Match =
            answers.minOfOrNull { a -> solutions.minOf { s -> compare(s, a) } } ?: Match.FALSCH

        val whole = best(variants(given))
        if (whole == Match.RICHTIG) return whole
        // Nennt das Kind mehrere Lösungen („Haus, Gebäude“), muss jede einzelne stimmen.
        val parts = splitAlternatives(given).map { variants(it) }.filter { it.isNotEmpty() }
        val each = if (parts.size > 1) parts.maxOf { best(it) } else Match.FALSCH
        return minOf(whole, each)
    }

    /** Alle erlaubten Lösungen als Wortlisten: jede Alternative einzeln, dazu die Musterlösung als Ganzes. */
    private fun candidates(expected: String): List<List<String>> {
        val parts = splitAlternatives(expected)
        return ((if (parts.size > 1) parts else emptyList()) + expected).flatMap { variants(it) }.distinct()
    }

    /** Trennt an Komma, Semikolon und Schrägstrich – aber nicht in Klammern und nicht zwischen Ziffern (3,5 oder 1/2). */
    private fun splitAlternatives(text: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        text.forEachIndexed { i, c ->
            when {
                c == '(' -> { depth++; current.append(c) }
                c == ')' -> { depth = (depth - 1).coerceAtLeast(0); current.append(c) }
                depth == 0 && c in ",;/" && !(text.getOrNull(i - 1)?.isDigit() == true && text.getOrNull(i + 1)?.isDigit() == true) -> {
                    parts += current.toString(); current.clear()
                }
                else -> current.append(c)
            }
        }
        parts += current.toString()
        return parts.filter { it.isNotBlank() }
    }

    /** Eine Lösung ohne und mit ihren Klammer-Zusätzen, jeweils als bereinigte Wortliste. */
    private fun variants(text: String): List<List<String>> =
        listOf(text.replace(Regex("\\([^)]*\\)?"), " "), text).map(::words).filter { it.isNotEmpty() }.distinct()

    /** Kleinschreibung, Satzzeichen weg, in Wörter zerlegt, führende Artikel entfernt (ein Artikel allein bleibt stehen). */
    private fun words(text: String): List<String> {
        val clean = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        val tokens = clean.split(' ').filter { it.isNotEmpty() }
        return tokens.dropWhile { it in ARTICLES }.ifEmpty { tokens.takeLast(1) }
    }

    private fun compare(solution: List<String>, answer: List<String>): Match {
        val s = solution.joinToString("")
        val a = answer.joinToString("")
        if (s == a) return Match.RICHTIG
        if (solution.size == answer.size) {
            // Genau ein Wort weicht ab – und zwar um einen Buchstaben in einem Wort ab 5 Buchstaben.
            val diff = solution.indices.filter { solution[it] != answer[it] }
            val i = diff.singleOrNull() ?: return Match.FALSCH
            return if (typo(solution[i], answer[i])) Match.FAST else Match.FALSCH
        }
        // Anders getrennt geschrieben („ice cream“ / „icecreem“): als ein Wort vergleichen.
        return if (typo(s, a)) Match.FAST else Match.FALSCH
    }

    private fun typo(solution: String, answer: String): Boolean =
        solution.length >= TYPO_MIN_LENGTH && solution.none { it.isDigit() } && answer.none { it.isDigit() } &&
            levenshtein(solution, answer) == 1

    fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                row[j] = minOf(prev[j] + 1, row[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = row
        }
        return prev[b.length]
    }

    // ---- Kartenauswahl ----

    /** Fächer, in denen es mindestens [min] Karten gibt, in der Reihenfolge ihres ersten Vorkommens. */
    fun subjects(cards: List<Card>, min: Int = 1): List<String> =
        cards.groupBy { it.subject }.filter { it.value.size >= min }.keys.toList()

    /**
     * Karten fürs mündliche Abfragen: höchstens [limit], schwache zuerst (viele Fehler, niedriges Fach, fällig).
     * [subject] = null heißt alle Fächer. Gleich schwache Karten kommen in zufälliger Reihenfolge.
     */
    fun quizCards(cards: List<Card>, subject: String?, today: LocalDate, random: Random, limit: Int = 10): List<Card> =
        cards.filter { subject == null || it.subject == subject }
            .shuffled(random)
            .sortedWith(compareByDescending<Card> { it.lapses }.thenBy { it.box }.thenBy { if (it.due <= today.toString()) 0 else 1 })
            .take(limit)

    /** Karten für den Vokabeltest: höchstens [limit] zufällige Karten eines Fachs. */
    fun testCards(cards: List<Card>, subject: String, random: Random, limit: Int = 10): List<Card> =
        cards.filter { it.subject == subject }.shuffled(random).take(limit)

    /** Aufmunternder Satz zur Zusammenfassung. */
    fun cheer(right: Int, total: Int): String = when {
        total <= 0 -> "Hier gibt es noch nichts zu üben."
        right == total -> "Alles gewusst – du bist spitze! 🌟"
        right * 2 >= total -> "Gut gemacht! Den Rest schaffst du beim nächsten Mal. 💪"
        else -> "Aller Anfang ist schwer – bleib dran, es wird jedes Mal besser! 🦊"
    }
}
