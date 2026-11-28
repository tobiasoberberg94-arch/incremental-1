package de.lernfuchs.app.data

import kotlinx.serialization.Serializable

/** Antwort der KI auf ein Stundenplan-Foto: je Tag die Fächer so, wie sie auf dem Plan stehen. */
@Serializable
data class TimetableScan(val days: List<TimetableScanDay> = emptyList(), val note: String = "")

@Serializable
data class TimetableScanDay(val day: String = "", val subjects: List<String> = emptyList())

/**
 * Geprüftes Ergebnis eines Stundenplan-Fotos, wie es in der Vorschau steht.
 * [days] enthält nur Tage (1 = Montag … 5 = Freitag) mit mindestens einem erkannten Fach.
 */
data class TimetableDraft(
    val days: Map<Int, List<String>> = emptyMap(),
    /** Einträge, die sich keinem Fach zuordnen ließen (so, wie die KI sie geliefert hat). */
    val unknownSubjects: List<String> = emptyList(),
    /** Tagesbezeichnungen, die kein Wochentag sind. */
    val unknownDays: List<String> = emptyList(),
    val note: String = "",
) {
    val unknown: List<String> get() = unknownDays + unknownSubjects
    val isEmpty: Boolean get() = days.isEmpty()
}

/** Reine Stundenplan-Logik: KI-Texte auf Wochentage und die Fächer aus [DEFAULT_SUBJECTS] abbilden. */
object TimetableLogic {
    /** Kommt im Prompt vor (Schlüsselwort für die KI-Attrappe in Tests). */
    const val PROMPT_KEY = "Stundenplan-Foto"

    private const val MAX_UNKNOWN = 20
    private const val MAX_TEXT = 40
    private const val MAX_NOTE = 300

    fun prompt(): String =
        "$PROMPT_KEY: Auf dem Bild ist der Stundenplan eines Schulkindes (Foto vom Zettel oder Screenshot, z. B. aus IServ oder Untis). " +
            "Lies ihn ab und nenne für jeden Wochentag von Montag bis Freitag die Fächer in der Reihenfolge der Stunden. " +
            "Doppelstunden nennst du nur einmal. Pausen, Freistunden und AG-Zeiten lässt du weg. " +
            "Schreibe Kürzel aus (z. B. „Ma“ → Mathematik, „Ek“ → Erdkunde) und verwende möglichst diese Fächernamen: " +
            DEFAULT_SUBJECTS.joinToString(", ") + ". Lehrerkürzel und Raumnummern gehören nicht dazu. " +
            "Gib im Feld day den ausgeschriebenen Wochentag an. Erfinde nichts: Was du nicht sicher lesen kannst, lässt du weg. " +
            "Ist ein Tag unleserlich oder gar kein Stundenplan zu sehen, gib dafür eine leere Fächerliste zurück und " +
            "erkläre es kurz auf Deutsch im Feld note. Sonst bleibt note leer."

    /** Vereinheitlicht einen Text für den Vergleich: klein, ohne Klammerzusätze, nur Buchstaben. */
    private fun key(text: String): String =
        text.replace(Regex("\\([^)]*\\)|\\[[^\\]]*]"), " ").lowercase().filter { it.isLetter() }

    private val dayNames: Map<String, Int> = listOf(
        listOf("montag", "mo", "mon"),
        listOf("dienstag", "di", "die"),
        listOf("mittwoch", "mi", "mit", "mittw"),
        listOf("donnerstag", "do", "don"),
        listOf("freitag", "fr", "fre"),
    ).flatMapIndexed { i, names -> names.map { it to i + 1 } }.toMap()

    private val weekendNames = setOf("samstag", "sa", "sam", "sonnabend", "sonntag", "so", "son")

    /** Wochentag 1 (Montag) … 5 (Freitag) zu einem Namen oder Kürzel; null bei Wochenende und Unbekanntem. */
    fun day(text: String): Int? = dayNames[key(text)]

    fun isWeekend(text: String): Boolean = key(text) in weekendNames

    private val aliases: Map<String, String> = mapOf(
        "Mathematik" to "mathematik mathe math ma m",
        "Deutsch" to "deutsch deu de d",
        "Englisch" to "englisch english eng en e",
        "Biologie" to "biologie bio bi",
        "Physik" to "physik phy ph",
        "Chemie" to "chemie che ch",
        "Geschichte" to "geschichte geschi gesch ge",
        "Erdkunde" to "erdkunde erdk ek geographie geografie geo",
        "Politik" to "politik pol powi politikwirtschaft politikundwirtschaft sozialkunde sk gemeinschaftskunde",
        "Französisch" to "französisch franzoesisch franzosisch franz frz fra fr f",
        "Latein" to "latein lat la l",
        "Informatik" to "informatik info inf if",
        "Musik" to "musik mus mu",
        "Kunst" to "kunst ku bildendekunst",
        "Religion" to "religion religionslehre reli rel re evreligion evangelischereligion kathreligion katholischereligion " +
            "ethik eth werteundnormen wn",
        "Sport" to "sport sp spo",
    ).flatMap { (subject, names) -> names.split(' ').map { it to subject } }.toMap()

    private val breaks = setOf("pause", "mittagspause", "frühstückspause", "hofpause", "freistunde", "frei", "entfällt", "entfall")

    /** Kanonischer Fächername aus [DEFAULT_SUBJECTS] oder null, wenn der Text kein bekanntes Fach ist. Rät nicht. */
    fun subject(text: String): String? = aliases[key(text)]

    /** Pausen, Freistunden und leere Felder – gehören nicht in den Plan und sind auch nichts „Unbekanntes“. */
    fun isBreak(text: String): Boolean = key(text).let { it.isEmpty() || it in breaks }

    private fun shown(text: String): String = text.trim().replace(Regex("\\s+"), " ").take(MAX_TEXT)

    /** Prüft die KI-Antwort: Tage und Fächer zuordnen, Dubletten entfernen, Unbekanntes getrennt sammeln. */
    fun interpret(scan: TimetableScan): TimetableDraft {
        val days = sortedMapOf<Int, MutableList<String>>()
        val unknownSubjects = mutableListOf<String>()
        val unknownDays = mutableListOf<String>()
        for (entry in scan.days) {
            if (isWeekend(entry.day)) continue
            val day = day(entry.day)
            if (day == null) {
                // Ohne Tag lassen sich die Fächer nicht einsortieren – nur melden, wenn überhaupt etwas dranhängt.
                if (entry.day.isNotBlank() && entry.subjects.any { !isBreak(it) }) unknownDays += shown(entry.day)
                continue
            }
            for (raw in entry.subjects) {
                if (isBreak(raw)) continue
                val subject = subject(raw)
                if (subject == null) unknownSubjects += shown(raw)
                else days.getOrPut(day) { mutableListOf() }.let { if (subject !in it) it += subject }
            }
        }
        return TimetableDraft(
            days = days.mapValues { it.value.toList() },
            unknownSubjects = unknownSubjects.distinctBy { it.lowercase() }.take(MAX_UNKNOWN),
            unknownDays = unknownDays.distinctBy { it.lowercase() }.take(MAX_UNKNOWN),
            note = scan.note.trim().take(MAX_NOTE),
        )
    }

    /** Vorschauzeilen in Wochentagsreihenfolge, z. B. „Montag: Mathematik, Deutsch“. */
    fun previewLines(draft: TimetableDraft): List<String> = WEEKDAYS.indices.mapNotNull { i ->
        draft.days[i + 1]?.takeIf { it.isNotEmpty() }?.let { "${WEEKDAYS[i]}: ${it.joinToString(", ")}" }
    }

    /** Fügt das Ergebnis in den bestehenden Stundenplan ein: ersetzt nur Tage, für die etwas erkannt wurde. */
    fun merge(current: Map<Int, List<String>>, draft: TimetableDraft): Map<Int, List<String>> =
        current + draft.days.filter { (day, subjects) -> day in 1..WEEKDAYS.size && subjects.isNotEmpty() }
}
