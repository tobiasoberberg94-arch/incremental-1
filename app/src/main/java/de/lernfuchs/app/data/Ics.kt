package de.lernfuchs.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Fehler beim Kalender-Abruf mit einer Meldung, die man Eltern so zeigen kann. */
class CalendarException(message: String) : Exception(message)

/**
 * iCalendar lesen, Klassenarbeiten erkennen und Termine zusammenführen – reine Logik ohne Android.
 *
 * Grenzen des Parsers (bewusst einfach gehalten):
 * - Wiederholungen (RRULE) werden nur für die üblichen Formen aufgelöst: täglich, wöchentlich (auch mit
 *   BYDAY=MO,WE…), monatlich und jährlich am selben Kalendertag sowie monatlich am n-ten Wochentag
 *   (BYDAY=1MO, BYDAY=-1FR, BYDAY=MO;BYSETPOS=1), jeweils mit INTERVAL, COUNT, UNTIL, EXDATE und verschobenen
 *   Einzelterminen (RECURRENCE-ID). Andere Regeln (BYWEEKNO, BYYEARDAY, jährlich am n-ten Wochentag …) werden
 *   nicht aufgelöst – dann zählt nur der erste Termin.
 * - Ganztägige mehrtägige Termine (DTEND exklusiv, oder DURATION) werden als ein [CalEvent] je Tag gespeichert,
 *   alle mit derselben ID und demselben Titel. Aufeinanderfolgende Tage mit gleicher Quelle, ID und gleichem
 *   Titel gelten überall (Anzeige, Klassenarbeits-Erkennung) als EIN Termin. So gelten Zeitfenster, IDs und die
 *   „schon gesehen“-Erkennung unverändert je Tag, und eine Spanne, die vor dem Zeitfenster begann, läuft weiter.
 * - Termine mit Uhrzeit bleiben an ihrem Starttag, auch wenn sie über Mitternacht oder mehrere Tage gehen.
 */
object Ics {
    private val HEX8 = Regex("^\\d{8}$")
    private val STAMP = Regex("^(\\d{8})T(\\d{2})(\\d{2})(\\d{2})?(Z?)$")
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

    /** Windows-Zeitzonennamen, wie Outlook/Exchange sie für Mitteleuropa schreibt. */
    private val WINDOWS_ZONES = setOf(
        "W. Europe Standard Time", "Central Europe Standard Time", "Central European Standard Time", "Romance Standard Time",
    )

    private class Prop(val name: String, val params: Map<String, String>, val value: String)

    /** Zeitpunkt wie im Kalender notiert: `time == null` heißt ganztägig. */
    private class When(val date: LocalDate, val time: LocalTime?, val zone: ZoneId) {
        fun local(): LocalDateTime = date.atTime(time ?: LocalTime.MIDNIGHT)
        fun at(d: LocalDate) = When(d, time, zone)
    }

    private class Raw(
        val uid: String?, val title: String, val start: When, val rrule: Map<String, String>?,
        val exdates: Set<String>, val overrides: String?, val cancelled: Boolean,
        /** Länge in Tagen; nur bei ganztägigen Terminen größer als 1. */
        val days: Int = 1,
    )

    /** Längere Spannen werden abgeschnitten (Schutz vor unsinnigen Angaben). */
    private const val MAX_SPAN_DAYS = 400L
    private val DURATION = Regex("^\\+?P(?:(\\d{1,4})W)?(?:(\\d{1,4})D)?(?:T(?:(\\d{1,5})H)?(?:\\d{1,6}M)?(?:\\d{1,7}S)?)?$")

    /** Länge eines ganztägigen Termins in Tagen aus DTEND (exklusiv) oder DURATION; im Zweifel 1. */
    private fun spanDays(start: When, end: Prop?, duration: Prop?, zone: ZoneId): Int {
        if (start.time != null) return 1
        val days = when {
            end != null -> parseWhen(end, zone)?.takeIf { it.time == null }?.let { ChronoUnit.DAYS.between(start.date, it.date) }
            duration != null -> DURATION.matchEntire(duration.value.trim().uppercase())?.let { m ->
                fun n(i: Int) = m.groupValues[i].toLongOrNull() ?: 0L
                n(1) * 7 + n(2) + n(3) / 24
            }
            else -> null
        }
        return (days ?: 1L).coerceIn(1L, MAX_SPAN_DAYS).toInt()
    }

    /** Fortsetzungszeilen (beginnen mit Leerzeichen oder Tab) wieder anhängen; CRLF, LF und CR verstehen. */
    fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        for (line in text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) out[out.lastIndex] = out.last() + line.substring(1)
            else if (line.isNotEmpty()) out += line
        }
        return out
    }

    /** `\,` `\;` `\\` auflösen; Zeilenumbrüche (`\n`) werden zu Leerzeichen, weil Titel einzeilig sind. */
    fun unescape(value: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val n = value[i + 1]
                sb.append(if (n == 'n' || n == 'N') ' ' else n)
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun prop(line: String): Prop? {
        // Der erste Doppelpunkt außerhalb von Anführungszeichen trennt Name/Parameter vom Wert.
        var quoted = false
        var colon = -1
        for ((i, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted else if (c == ':' && !quoted) { colon = i; break }
        }
        if (colon <= 0) return null
        val head = mutableListOf<String>()
        val part = StringBuilder()
        quoted = false
        for (c in line.substring(0, colon)) {
            if (c == '"') quoted = !quoted
            else if (c == ';' && !quoted) { head += part.toString(); part.clear() }
            else part.append(c)
        }
        head += part.toString()
        val params = head.drop(1).mapNotNull { p ->
            val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq).trim().uppercase() to p.substring(eq + 1).trim()
        }.toMap()
        // Apple schreibt manchmal Gruppen-Präfixe („item1.SUMMARY“) – nur der letzte Teil zählt.
        return Prop(head[0].trim().uppercase().substringAfterLast('.'), params, line.substring(colon + 1))
    }

    private fun zoneOf(tzid: String?, fallback: ZoneId): ZoneId {
        val id = tzid?.trim()?.removePrefix("/")?.takeIf { it.isNotEmpty() } ?: return fallback
        if (id in WINDOWS_ZONES) return ZoneId.of("Europe/Berlin")
        // Unbekannte Zone: wie eine lokale Zeit behandeln.
        return runCatching { ZoneId.of(id) }.getOrDefault(fallback)
    }

    private fun parseWhen(p: Prop, zone: ZoneId): When? = runCatching {
        val v = p.value.trim()
        if (HEX8.matches(v)) return@runCatching When(LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE), null, zone)
        val m = STAMP.matchEntire(v) ?: return@runCatching null
        val date = LocalDate.parse(m.groupValues[1], DateTimeFormatter.BASIC_ISO_DATE)
        val time = LocalTime.of(m.groupValues[2].toInt(), m.groupValues[3].toInt())
        When(date, time, if (m.groupValues[5] == "Z") ZoneOffset.UTC else zoneOf(p.params["TZID"], zone))
    }.getOrNull()

    /** Datum und Uhrzeit in der Zeitzone des Geräts. */
    private fun target(w: When, zone: ZoneId): Pair<String, String> {
        if (w.time == null) return w.date.toString() to ""
        val z = ZonedDateTime.of(w.date, w.time, w.zone).withZoneSameInstant(zone)
        return z.toLocalDate().toString() to z.toLocalTime().format(HHMM)
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(5).joinToString("") { "%02x".format(it) }

    /**
     * Liest alle VEVENTs. Kaputte Einträge werden übersprungen, es wird nie geworfen.
     * Mit [window] werden Wiederholungen innerhalb dieses Zeitraums aufgelöst (siehe Grenzen oben);
     * ohne [window] liefert ein Serientermin nur seinen ersten Termin.
     */
    fun parse(text: String, source: String, zone: ZoneId, window: ClosedRange<LocalDate>? = null): List<CalEvent> {
        val raws = mutableListOf<Raw>()
        var props: MutableList<Prop>? = null
        var nested = 0
        for (line in unfold(text)) {
            val p = prop(line) ?: continue
            val block = p.value.trim().uppercase()
            when {
                p.name == "BEGIN" && block == "VEVENT" && props == null -> { props = mutableListOf(); nested = 0 }
                p.name == "BEGIN" && props != null -> nested++ // z. B. VALARM – dessen Felder gehören nicht zum Termin
                p.name == "END" && block == "VEVENT" && props != null -> {
                    runCatching { raw(props!!, zone) }.getOrNull()?.let { raws += it }
                    props = null
                }
                p.name == "END" && props != null -> nested = (nested - 1).coerceAtLeast(0)
                props != null && nested == 0 -> props!! += p
            }
        }
        // Verschobene oder abgesagte Einzeltermine einer Serie ersetzen den regulären Termin an diesem Tag.
        val overridden = raws.filter { it.uid != null && it.overrides != null }.map { it.uid + "|" + it.overrides }.toSet()
        val out = mutableListOf<CalEvent>()
        for (r in raws) {
            if (r.cancelled) continue
            val series = r.rrule != null || r.overrides != null
            // Ein mehrtägiger Serientermin, der kurz vor dem Zeitfenster beginnt, kann noch hineinreichen.
            val starts = if (r.rrule != null && window != null) {
                occurrences(r.start, r.rrule, window.start.minusDays(r.days - 1L)..window.endInclusive, zone)
            } else listOf(r.start)
            for (s in starts) {
                val (date, time) = target(s, zone)
                if (r.rrule != null && ("$date$time" in r.exdates || date in r.exdates || r.uid + "|" + date in overridden)) continue
                val id = when {
                    r.uid == null -> "gen-" + hash("${r.title}|$date|$time")
                    series -> "${r.uid}#$date"
                    else -> r.uid
                }
                out += CalEvent(id, r.title, date, time, source)
                // Mehrtägig: jeder weitere Tag bekommt einen Eintrag mit derselben ID (mit Zeitfenster nur darin).
                if (r.days > 1) {
                    val first = LocalDate.parse(date)
                    for (n in 1L until r.days) {
                        val d = first.plusDays(n)
                        if (window != null && (d < window.start.minusDays(1) || d > window.endInclusive.plusDays(1))) continue
                        out += CalEvent(id, r.title, d.toString(), time, source)
                    }
                }
            }
        }
        return out.distinctBy { Triple(it.id, it.date, it.time) }
    }

    private fun raw(props: List<Prop>, zone: ZoneId): Raw? {
        fun first(name: String) = props.firstOrNull { it.name == name }
        val start = parseWhen(first("DTSTART") ?: return null, zone) ?: return null
        val title = unescape(first("SUMMARY")?.value.orEmpty()).take(200).ifEmpty { "Termin" }
        val rrule = first("RRULE")?.value?.split(';')?.mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else part.substring(0, eq).trim().uppercase() to part.substring(eq + 1).trim().uppercase()
        }?.toMap()
        val exdates = props.filter { it.name == "EXDATE" }.flatMap { p ->
            p.value.split(',').mapNotNull { v -> parseWhen(Prop(p.name, p.params, v), zone) }
        }.map { target(it, zone).let { (d, t) -> d + t } }.toSet()
        return Raw(
            uid = first("UID")?.value?.trim()?.takeIf { it.isNotEmpty() },
            title = title, start = start, rrule = rrule, exdates = exdates,
            overrides = first("RECURRENCE-ID")?.let { parseWhen(it, zone) }?.let { target(it, zone).first },
            cancelled = first("STATUS")?.value?.trim().equals("CANCELLED", ignoreCase = true),
            days = spanDays(start, first("DTEND"), first("DURATION"), zone),
        )
    }

    private val DAYS = mapOf(
        "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY,
        "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
    )

    private val BYDAY = Regex("^([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)$")

    /** Termine einer Serie bis zum Ende von [window]. Nicht unterstützte Regeln liefern nur den ersten Termin. */
    private fun occurrences(start: When, rule: Map<String, String>, window: ClosedRange<LocalDate>, zone: ZoneId): List<When> {
        val only = listOf(start)
        val freq = rule["FREQ"] ?: return only
        val interval = (rule["INTERVAL"]?.toLongOrNull() ?: 1L).takeIf { it in 1..1000 } ?: return only
        val count = rule["COUNT"]?.let { it.toIntOrNull() ?: return only }
        val until = rule["UNTIL"]?.let { u ->
            val w = parseWhen(Prop("UNTIL", emptyMap(), u), start.zone) ?: return only
            if (w.time == null) w.date.atTime(LocalTime.MAX)
            else ZonedDateTime.of(w.date, w.time, w.zone).withZoneSameInstant(start.zone).toLocalDateTime()
        }
        // BYDAY-Einträge als (Position, Wochentag); Position 0 heißt „ohne“ (z. B. „MO“), sonst „1MO“, „-1FR“.
        val byDayAll = rule["BYDAY"]?.split(',')?.map { part ->
            val m = BYDAY.matchEntire(part.trim()) ?: return only
            val pos = if (m.groupValues[1].isEmpty()) 0 else m.groupValues[1].toInt()
            if (pos !in -5..5 || (pos == 0 && m.groupValues[1].isNotEmpty())) return only
            pos to DAYS.getValue(m.groupValues[2])
        }
        val setPos = rule["BYSETPOS"]?.let { p -> p.toIntOrNull()?.takeIf { it in -5..5 && it != 0 } ?: return only }
        // „n-ter Wochentag im Monat“: BYDAY=1MO (auch mehrere) oder die Outlook-Form BYDAY=MO;BYSETPOS=1.
        val nth: List<Pair<Int, DayOfWeek>>? = when {
            byDayAll == null -> null
            setPos != null -> if (byDayAll.size == 1 && byDayAll[0].first == 0) listOf(setPos to byDayAll[0].second) else return only
            byDayAll.all { it.first != 0 } -> byDayAll
            byDayAll.any { it.first != 0 } -> return only
            else -> null
        }
        if (setPos != null && nth == null) return only
        val byDay = if (nth != null) null else byDayAll?.map { it.second }?.distinct()?.sorted()
        val start0 = start.date
        // Nur Zusatzregeln zulassen, die nichts am „selben Kalendertag“ ändern.
        val extra = rule.keys - setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "WKST", "BYMONTH", "BYMONTHDAY", "BYSETPOS")
        if (extra.isNotEmpty()) return only
        if (nth != null && (freq != "MONTHLY" || "BYMONTH" in rule || "BYMONTHDAY" in rule)) return only
        if (rule["BYMONTHDAY"]?.let { it != start0.dayOfMonth.toString() || freq !in setOf("MONTHLY", "YEARLY") } == true) return only
        if (rule["BYMONTH"]?.let { it != start0.monthValue.toString() || freq != "YEARLY" } == true) return only
        if (byDay != null && freq !in setOf("DAILY", "WEEKLY")) return only

        // Etwas Luft, weil die Umrechnung in die Geräte-Zeitzone das Datum um einen Tag verschieben kann.
        val from = window.start.minusDays(1)
        val to = window.endInclusive.plusDays(1)
        val out = mutableListOf<When>()
        var emitted = 0
        // Liefert false, sobald die Serie zu Ende ist.
        fun emit(d: LocalDate): Boolean {
            if (d > to || (count != null && emitted >= count)) return false
            val w = start.at(d)
            if (until != null && w.local() > until) return false
            emitted++
            if (d >= from) out += w
            return true
        }
        // Ohne COUNT darf man direkt in die Nähe des Zeitfensters springen.
        fun skip(unitDays: Long): Long =
            if (count != null || from <= start0) 0 else ChronoUnit.DAYS.between(start0, from) / (unitDays * interval)
        when (freq) {
            "DAILY" -> {
                var n = skip(1)
                var guard = 0
                while (guard++ < 20000) {
                    val d = start0.plusDays(n++ * interval)
                    if (byDay != null && d.dayOfWeek !in byDay) { if (d > to) break else continue }
                    if (!emit(d)) break
                }
            }
            "WEEKLY" -> {
                val days = byDay ?: listOf(start0.dayOfWeek)
                val week0 = start0.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                var n = skip(7)
                var guard = 0
                loop@ while (guard++ < 20000) {
                    val week = week0.plusWeeks(n++ * interval)
                    for (day in days) {
                        val d = week.plusDays((day.value - 1).toLong())
                        if (d < start0) continue
                        if (!emit(d)) break@loop
                    }
                }
            }
            "MONTHLY", "YEARLY" -> if (nth != null) {
                val month0 = start0.withDayOfMonth(1)
                var n = 0L
                var guard = 0
                loop@ while (guard++ < 5000) {
                    val month = month0.plusMonths(n++ * interval)
                    if (month > to) break
                    val days = nth.mapNotNull { (pos, day) ->
                        val d = if (pos > 0) month.with(TemporalAdjusters.firstInMonth(day)).plusWeeks(pos - 1L)
                        else month.with(TemporalAdjusters.lastInMonth(day)).minusWeeks(-pos - 1L)
                        // Einen fünften Montag gibt es nicht in jedem Monat.
                        d.takeIf { it.month == month.month }
                    }.distinct().sorted()
                    for (d in days) {
                        if (d < start0) continue
                        if (!emit(d)) break@loop
                    }
                }
            } else {
                var n = 0L
                var guard = 0
                while (guard++ < 5000) {
                    val d = if (freq == "MONTHLY") start0.plusMonths(n++ * interval) else start0.plusYears(n++ * interval)
                    // Den 31. bzw. 29. Februar gibt es nicht immer – solche Monate/Jahre fallen aus.
                    if (d.dayOfMonth != start0.dayOfMonth) { if (d > to) break else continue }
                    if (!emit(d)) break
                }
            }
            else -> return only
        }
        return out
    }

    // ---- Klassenarbeiten erkennen ----

    /** Je Fach: voller Name zuerst, dann gängige Kurzformen (klein geschrieben). */
    private val SUBJECT_GROUPS = listOf(
        listOf("Mathematik", "mathe", "ma"),
        listOf("Deutsch", "deu", "de"),
        listOf("Englisch", "eng", "en"),
        listOf("Biologie", "bio", "bi"),
        listOf("Physik", "phy", "ph"),
        listOf("Chemie", "che", "ch"),
        listOf("Geschichte", "geschi", "ge"),
        listOf("Erdkunde", "geo", "geographie", "geografie", "erdk", "ek"),
        listOf("Politik", "powi"),
        listOf("Französisch", "franz", "frz", "franzoesisch"),
        listOf("Latein", "lat", "la"),
        listOf("Informatik", "info", "if"),
        listOf("Religion", "reli"),
    )

    /** Endungen, mit denen ein Fach zu einem Wort verschmilzt („Mathearbeit“, „Biotest“, „Englisch-KA“). */
    private val EXAM_SUFFIXES = listOf(
        "klassenarbeit", "vokabeltest", "schulaufgabe", "lernkontrolle", "klausur", "arbeit", "test", "ka",
    )
    private val EXAM_ENDINGS = listOf(
        "klassenarbeit", "kursarbeit", "schularbeit", "vergleichsarbeit", "klausur", "schulaufgabe", "lernkontrolle", "lernzielkontrolle",
    )
    private val NOT_A_TEST = setOf("protest", "attest", "contest", "schnelltest", "selbsttest", "coronatest", "sehtest", "hörtest")

    /** Die Arbeit selbst findet an so einem Termin nicht statt. */
    private val BLOCKERS = setOf("rückgabe", "rueckgabe", "besprechung", "berichtigung")
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val KA = Regex("ka\\d{0,2}")

    private fun words(text: String): List<String> = WORD.findAll(text.lowercase()).map { it.value }.toList()

    /** Kurzform/Name (als Wortfolge) → Fachname, wie er in der App heißt. */
    private fun aliases(subjects: List<String>): List<Pair<List<String>, String>> {
        val out = mutableListOf<Pair<List<String>, String>>()
        val grouped = mutableSetOf<String>()
        for (group in SUBJECT_GROUPS) {
            val names = group.map { it.lowercase() }
            // Heißt das Fach im Stundenplan z. B. „Mathe“, wird die Arbeit auch unter „Mathe“ eingetragen.
            val canonical = subjects.firstOrNull { it.trim().lowercase() in names } ?: group[0]
            names.forEach { out += listOf(it) to canonical }
            grouped += names
        }
        for (s in subjects) {
            val w = words(s)
            if (w.isNotEmpty() && s.trim().lowercase() !in grouped) out += w to s
        }
        return out
    }

    /**
     * Erkennt, ob ein Kalendertitel eine Klassenarbeit meint, und liefert dann den Fachnamen.
     * Nötig sind ein Prüfungs-Stichwort („Klassenarbeit“, „Klausur“, „Arbeit“, „KA“ als eigenes Wort, „Test“,
     * „Schulaufgabe“, „Lernkontrolle“, „Vokabeltest“) UND ein Fach aus [subjects] oder eine gängige Kurzform.
     */
    fun detectExam(title: String, subjects: List<String>): String? {
        val tokens = words(title)
        if (tokens.isEmpty() || tokens.any { it in BLOCKERS }) return null
        val aliases = aliases(subjects)
        // Zusammengesetzte Wörter wie „Mathearbeit“: Fach und Stichwort in einem.
        fun compound(t: String): String? = aliases.firstOrNull { (a, _) ->
            a.size == 1 && a[0].length >= 3 && EXAM_SUFFIXES.any { t == a[0] + it }
        }?.second
        val isExam = tokens.any { t ->
            t == "arbeit" || t == "test" || KA.matches(t) || EXAM_ENDINGS.any { t.endsWith(it) } ||
                (t.endsWith("test") && t !in NOT_A_TEST) || compound(t) != null
        }
        if (!isExam) return null
        for (i in tokens.indices) {
            compound(tokens[i])?.let { return it }
            aliases.filter { (a, _) -> i + a.size <= tokens.size && tokens.subList(i, i + a.size) == a }
                .maxByOrNull { it.first.size }?.let { return it.second }
        }
        return null
    }

    private fun examPrefix(source: String) = "cal-${hash(source)}-"

    /** Klassenarbeit zu einem Termin (oder null). Die ID hängt fest an Quelle, Termin und Datum. */
    fun examFor(event: CalEvent, subjects: List<String>): Exam? {
        val subject = detectExam(event.title, subjects) ?: return null
        return Exam(examPrefix(event.source) + hash("${event.id}|${event.date}"), subject, event.date, event.title)
    }

    // ---- Abgleich zusammenführen ----

    /** Ergebnis für eine Adresse: entweder Termine oder eine Fehlermeldung. */
    data class SourceResult(val url: String, val events: List<CalEvent>? = null, val error: String? = null)

    data class SyncReport(
        val events: Int = 0,
        val newExams: List<Exam> = emptyList(),
        val removedExams: Int = 0,
        /** Adresse → Fehlermeldung. */
        val errors: Map<String, String> = emptyMap(),
    )

    const val DAYS_BACK = 7L
    const val DAYS_AHEAD = 120L

    fun window(today: LocalDate): ClosedRange<LocalDate> = today.minusDays(DAYS_BACK)..today.plusDays(DAYS_AHEAD)

    /**
     * Führt frisch geladene Termine in den Zustand ein:
     * - Termine einer erfolgreich geladenen Adresse werden ersetzt, bei einem Fehler bleiben die bisherigen;
     * - Termine nicht mehr hinterlegter Adressen und außerhalb von heute−7 … heute+120 Tagen entfallen;
     * - erkannte Klassenarbeiten (ab heute) werden ergänzt, wenn es für Fach + Datum noch keine gibt.
     *
     * Eine Klassenarbeit wird nur eingetragen, wenn ihr Termin beim letzten Abgleich noch nicht (so) da war –
     * löschen Eltern einen Fehlgriff, kommt er also nicht bei jedem Abgleich wieder. Verschwindet ein Termin
     * aus dem Kalender oder wird er verlegt, wird die daraus automatisch eingetragene, noch bevorstehende
     * Klassenarbeit entfernt (und am neuen Datum neu eingetragen). Von Hand eingetragene bleiben unberührt.
     * Bei einem mehrtägigen Termin wird höchstens eine Klassenarbeit eingetragen, an seinem ersten Tag.
     */
    fun merge(state: AppState, results: List<SourceResult>, today: LocalDate, now: String): Pair<AppState, SyncReport> {
        val urls = state.settings.calendarUrls
        val range = window(today).let { it.start.toString()..it.endInclusive.toString() }
        val ok = results.filter { it.events != null && it.url in urls }.associateBy { it.url }
        val kept = state.events.filter { it.source in urls && it.source !in ok && it.date in range }
        val fresh = ok.values.flatMap { r -> r.events!!.filter { it.date in range }.map { it.copy(source = r.url) } }
            .distinctBy { listOf(it.source, it.id, it.date, it.time) }
        val events = (kept + fresh).sortedWith(compareBy({ it.date }, { it.time }, { it.title }))

        val subjects = Logic.knownSubjects(state)
        // Bei mehrtägigen Terminen zählt nur der erste Tag – für „schon gesehen“ wie für die Klassenarbeit.
        val oldDays = allDayKeys(state.events)
        val known = state.events.filterNot { continues(it, oldDays) }.map { listOf(it.source, it.id, it.date, it.title) }.toSet()
        val freshDays = allDayKeys(fresh)
        var exams = state.exams
        val added = mutableListOf<Exam>()
        for (url in ok.keys) {
            val candidates = fresh.filter { it.source == url && it.date >= today.toString() && !continues(it, freshDays) }
                .mapNotNull { e -> examFor(e, subjects)?.let { e to it } }
            val wanted = candidates.map { it.second.id }.toSet()
            exams = exams.filterNot { it.id.startsWith(examPrefix(url)) && it.date >= today.toString() && it.id !in wanted }
            for ((event, exam) in candidates) {
                if (listOf(event.source, event.id, event.date, event.title) in known) continue
                if (exams.any { it.subject == exam.subject && it.date == exam.date }) continue
                exams = exams + exam
                added += exam
            }
        }
        val removed = state.exams.count { old -> exams.none { it.id == old.id } }
        val next = state.copy(
            events = events,
            exams = exams,
            settings = if (ok.isEmpty()) state.settings else state.settings.copy(calendarSyncedAt = now),
        )
        val errors = results.filter { it.events == null && it.url in urls }.associate { it.url to (it.error ?: "Unbekannter Fehler.") }
        return next to SyncReport(events.size, added, removed, errors)
    }

    /**
     * Entfernt eine Kalender-Adresse samt ihren Terminen und den daraus automatisch eingetragenen, noch
     * bevorstehenden (ab [today]) Klassenarbeiten. Von Hand eingetragene und vergangene bleiben stehen.
     */
    fun removeSource(state: AppState, url: String, today: LocalDate): AppState = state.copy(
        settings = state.settings.copy(calendarUrls = state.settings.calendarUrls - url),
        events = state.events.filterNot { it.source == url },
        exams = state.exams.filterNot { it.id.startsWith(examPrefix(url)) && it.date >= today.toString() },
    )

    // ---- Mehrtägige Termine: ein Eintrag je Tag, zusammengehalten über Quelle, ID und Titel ----

    private fun dayKey(e: CalEvent, date: String = e.date) = listOf(e.source, e.id, e.title, date)

    private fun allDayKeys(events: List<CalEvent>): Set<List<String>> = events.filter { it.time.isEmpty() }.map { dayKey(it) }.toSet()

    private fun shift(date: String, days: Long): String? = runCatching { LocalDate.parse(date).plusDays(days).toString() }.getOrNull()

    /** Ist [e] ein Folgetag, d. h. gibt es in [keys] denselben ganztägigen Termin schon am Vortag? */
    private fun continues(e: CalEvent, keys: Set<List<String>>): Boolean =
        e.time.isEmpty() && shift(e.date, -1)?.let { dayKey(e, it) in keys } == true

    /** Letzter Tag des (evtl. mehrtägigen) Termins, zu dem [event] gehört; bei eintägigen sein eigenes Datum. */
    fun lastDay(state: AppState, event: CalEvent): String {
        if (event.time.isNotEmpty()) return event.date
        val keys = allDayKeys(state.events)
        var end = event.date
        while (true) {
            val next = shift(end, 1) ?: break
            if (dayKey(event, next) !in keys) break
            end = next
        }
        return end
    }

    /** Anzahl der Termine, wobei ein mehrtägiger nur einmal zählt. */
    fun countEvents(events: List<CalEvent>): Int = allDayKeys(events).let { keys -> events.count { !continues(it, keys) } }

    // ---- Anzeige ----

    private val WEEKDAY_SHORT = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

    fun eventsOn(state: AppState, day: LocalDate): List<CalEvent> =
        state.events.filter { it.date == day.toString() }.sortedWith(compareBy({ it.time }, { it.title }))

    /**
     * Termine von heute und den nächsten [days] Tagen, nach Datum und Uhrzeit (ganztägige zuerst).
     * Ein mehrtägiger Termin steht nur einmal darin: mit seinem ersten Tag ab heute (läuft er schon, also heute).
     * Sein Ende liefert [lastDay].
     */
    fun upcoming(state: AppState, today: LocalDate, days: Long = 7, limit: Int = 5): List<CalEvent> {
        val shown = state.events.filter { it.date >= today.toString() && it.date <= today.plusDays(days).toString() }
        val keys = allDayKeys(shown)
        return shown.filterNot { continues(it, keys) }
            .sortedWith(compareBy({ it.date }, { it.time }, { it.title }))
            .take(limit)
    }

    private fun weekdayDate(date: String): String =
        runCatching { "${WEEKDAY_SHORT[LocalDate.parse(date).dayOfWeek.value - 1]} ${Logic.germanDate(date)}" }.getOrDefault(date)

    /**
     * „Heute 16:00“, „Mo 30.11. 16:00“ oder (ganztägig) „Fr 04.12.“; mit einem späteren [end] (siehe [lastDay])
     * „Heute bis Fr 11.12.“ bzw. „Mo 07.12. bis Fr 11.12.“.
     */
    fun whenLabel(event: CalEvent, today: LocalDate, end: String = event.date): String {
        val day = runCatching { LocalDate.parse(event.date) }.getOrNull() ?: return event.date
        val d = if (day == today) "Heute" else weekdayDate(event.date)
        return when {
            event.time.isNotEmpty() -> "$d ${event.time}"
            end > event.date -> "$d bis ${weekdayDate(end)}"
            else -> d
        }
    }

    fun label(event: CalEvent, today: LocalDate, end: String = event.date): String = "${whenLabel(event, today, end)}  ${event.title}"

    /**
     * Kurzer Satz für die Tages-Erinnerung, z. B. „Heute: 16:00 Fußballtraining, Zahnarzt.“ – oder null.
     * Ein laufender mehrtägiger Termin wird mit seinem Ende genannt: „Klassenfahrt (bis Fr 11.12.)“.
     */
    fun todayLine(state: AppState, today: LocalDate): String? {
        // Die Klassenarbeit von heute nennt die Erinnerung schon selbst.
        val examTitles = state.exams.filter { it.date == today.toString() }.map { it.topics }.toSet()
        val list = eventsOn(state, today).filter { it.title !in examTitles }
        if (list.isEmpty()) return null
        val shown = list.take(3).joinToString(", ") { e ->
            val end = lastDay(state, e)
            if (e.time.isNotEmpty()) "${e.time} ${e.title}" else if (end > e.date) "${e.title} (bis ${weekdayDate(end)})" else e.title
        }
        val more = list.size - 3
        return "Heute: $shown" + (if (more > 0) " und $more weitere" else "") + "."
    }
}

/** Lädt die hinterlegten iCal-Adressen und gleicht sie mit dem gespeicherten Zustand ab. */
object CalendarSync {
    const val MAX_BYTES = 2 * 1024 * 1024
    private const val CONNECT_MS = 10_000
    private const val READ_MS = 15_000
    private const val TOTAL_MS = 30_000L

    /** Abruf einer https-Adresse; in Tests austauschbar. */
    var fetch: suspend (String) -> String = { httpGet(it) }

    /** In Tests austauschbar, damit der Abgleich ohne Hintergrund-Threads läuft. */
    var io: CoroutineDispatcher = Dispatchers.IO

    /** Zeitpunkt des letzten automatischen Versuchs, damit ein Fehler nicht ständig neue Abrufe auslöst. */
    @Volatile private var lastAutoAttempt: LocalDateTime? = null

    /**
     * Prüft eine eingegebene Adresse und bringt sie in die gespeicherte Form.
     * `webcal://` wird zu `https://`, unverschlüsseltes `http://` wird abgelehnt.
     */
    fun normalizeUrl(input: String): String {
        var url = input.trim()
        if (url.isEmpty()) throw CalendarException("Bitte eine Adresse eingeben.")
        if (url.any { it.isWhitespace() }) throw CalendarException("Die Adresse darf keine Leerzeichen enthalten.")
        val scheme = url.substringBefore("://", "").lowercase()
        url = when {
            scheme == "webcal" || scheme == "webcals" -> "https://" + url.substringAfter("://")
            scheme == "https" -> "https://" + url.substringAfter("://")
            scheme == "http" -> throw CalendarException("Unverschlüsselte Adressen (http://) sind nicht erlaubt – bitte die https-Adresse verwenden.")
            scheme.isEmpty() && "://" !in url -> "https://$url"
            else -> throw CalendarException("Diese Art von Adresse kann nicht abgeglichen werden – sie muss mit https:// oder webcal:// beginnen.")
        }
        val host = runCatching { URI(url).host }.getOrNull()
        if (host.isNullOrEmpty() || '.' !in host) throw CalendarException("Das ist keine gültige Internet-Adresse.")
        return url
    }

    /** Lädt den Text einer https-Adresse mit Zeit- und Größenlimit. Wirft [CalendarException] mit deutscher Meldung. */
    suspend fun httpGet(url: String): String {
        val deadline = System.currentTimeMillis() + TOTAL_MS
        try {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = CONNECT_MS
                conn.readTimeout = READ_MS
                // Weiterleitungen folgt Java nur innerhalb von https – nie zurück auf http.
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("Accept", "text/calendar, text/plain;q=0.8, */*;q=0.5")
                conn.setRequestProperty("User-Agent", "Lernfuchs")
                when (val code = conn.responseCode) {
                    200 -> Unit
                    401, 403 -> throw CalendarException("Zugriff verweigert ($code). Ist die Adresse vollständig kopiert und noch gültig?")
                    404, 410 -> throw CalendarException("Unter dieser Adresse gibt es keinen Kalender ($code). Bitte die Adresse neu kopieren.")
                    in 300..399 -> throw CalendarException("Die Adresse leitet auf eine nicht erlaubte Adresse weiter.")
                    else -> throw CalendarException("Der Kalender-Dienst meldet einen Fehler ($code). Später noch einmal versuchen.")
                }
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { stream ->
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) throw CalendarException("Der Kalender ist zu groß (mehr als 2 MB).")
                        if (System.currentTimeMillis() > deadline) throw CalendarException("Der Kalender-Dienst antwortet zu langsam.")
                    }
                }
                return out.toString("UTF-8")
            } finally {
                conn.disconnect()
            }
        } catch (e: CalendarException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw CalendarException("Der Kalender-Dienst antwortet nicht (Zeitüberschreitung).")
        } catch (e: java.io.IOException) {
            throw CalendarException("Keine Verbindung zum Kalender. Ist das Internet an und die Adresse richtig?")
        } catch (e: Exception) {
            throw CalendarException("Der Kalender konnte nicht geladen werden.")
        }
    }

    /** Lädt und liest jede Adresse; Fehler landen als Meldung im jeweiligen Ergebnis. */
    suspend fun load(urls: List<String>, today: LocalDate, zone: ZoneId): List<Ics.SourceResult> = withContext(io) {
        urls.distinct().map { url ->
            try {
                val text = fetch(normalizeUrl(url))
                if (text.length > MAX_BYTES) throw CalendarException("Der Kalender ist zu groß (mehr als 2 MB).")
                if (!text.contains("BEGIN:VCALENDAR", ignoreCase = true)) {
                    throw CalendarException("Unter dieser Adresse liegt kein iCal-Kalender. Bitte die iCal-/Abo-Adresse kopieren, nicht die Adresse der Webseite.")
                }
                Ics.SourceResult(url, Ics.parse(text, url, zone, Ics.window(today)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: CalendarException) {
                Ics.SourceResult(url, error = e.message)
            } catch (e: Exception) {
                Ics.SourceResult(url, error = "Der Kalender konnte nicht geladen werden.")
            }
        }
    }

    /** Kompletter Abgleich: laden, zusammenführen, speichern. Wirft nicht (außer bei Abbruch). */
    suspend fun sync(store: Store, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Ics.SyncReport {
        val results = load(store.state.value.settings.calendarUrls, today, zone)
        val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()
        var report = Ics.SyncReport()
        // Im update-Block zusammenführen: gilt für den dann aktuellen Zustand (z. B. inzwischen entfernte Adressen).
        store.update { state -> Ics.merge(state, results, today, now).also { report = it.second }.first }
        return report
    }

    /** Ist ein automatischer Abgleich fällig? (Adressen hinterlegt und letzter Erfolg älter als [hours] Stunden.) */
    fun isStale(settings: Settings, now: LocalDateTime, hours: Long = 6): Boolean {
        if (settings.calendarUrls.isEmpty()) return false
        val last = runCatching { LocalDateTime.parse(settings.calendarSyncedAt) }.getOrNull() ?: return true
        return last.isAfter(now) || ChronoUnit.HOURS.between(last, now) >= hours
    }

    /** Stiller Abgleich im Hintergrund, höchstens ein Versuch pro Stunde. Fehler werden verschluckt. */
    suspend fun syncIfStale(store: Store, today: LocalDate) {
        val now = LocalDateTime.now()
        if (!isStale(store.state.value.settings, now)) return
        lastAutoAttempt?.let { if (ChronoUnit.MINUTES.between(it, now) in 0 until 60) return }
        lastAutoAttempt = now
        try {
            sync(store, today)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}
