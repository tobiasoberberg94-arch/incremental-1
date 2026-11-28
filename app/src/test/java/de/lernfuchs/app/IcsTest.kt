package de.lernfuchs.app

import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CalEvent
import de.lernfuchs.app.data.CalendarException
import de.lernfuchs.app.data.CalendarSync
import de.lernfuchs.app.data.Exam
import de.lernfuchs.app.data.Ics
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.Settings
import de.lernfuchs.app.data.Store
import de.lernfuchs.app.notify.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class IcsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val berlin = ZoneId.of("Europe/Berlin")
    private val monday = LocalDate.of(2026, 11, 30)
    private val src = "https://schule.example/kalender.ics"
    private val family = "https://familie.example/cal.ics"
    private val subjects = Logic.knownSubjects(AppState())
    private val originalFetch = CalendarSync.fetch
    private val originalIo = CalendarSync.io

    @After fun restore() { CalendarSync.fetch = originalFetch; CalendarSync.io = originalIo }

    private fun cal(vararg events: String, eol: String = "\r\n") =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0") + events.flatMap { listOf("BEGIN:VEVENT") + it.trim().lines().map(String::trim) + "END:VEVENT" } + "END:VCALENDAR")
            .joinToString(eol) + eol

    private fun parse(text: String, zone: ZoneId = berlin, window: ClosedRange<LocalDate>? = null) = Ics.parse(text, src, zone, window)

    private fun CalEvent.at() = "$date $time"

    // ---- Parser ----

    @Test fun `all-day, local, utc and tzid starts are understood`() {
        val events = parse(
            cal(
                "UID:a\nSUMMARY:Mathe Klassenarbeit\nDTSTART;VALUE=DATE:20261204",
                "UID:b\nSUMMARY:Training\nDTSTART:20261204T080000",
                "UID:c\nSUMMARY:Winter UTC\nDTSTART:20261204T080000Z",
                "UID:d\nSUMMARY:Sommer UTC\nDTSTART:20260704T223000Z",
                "UID:e\nSUMMARY:New York\nDTSTART;TZID=America/New_York:20261204T200000",
                "UID:f\nSUMMARY:Berlin\nDTSTART;TZID=Europe/Berlin:20261204T074500\nDTEND;TZID=Europe/Berlin:20261204T083000",
                "UID:g\nSUMMARY:Unbekannt\nDTSTART;TZID=Mars/Olympus:20261204T101500",
                "UID:h\nSUMMARY:Outlook\nDTSTART;TZID=\"W. Europe Standard Time\":20261204T111500",
            ),
        ).associateBy { it.id }
        assertEquals(CalEvent("a", "Mathe Klassenarbeit", "2026-12-04", "", src), events["a"])
        assertEquals("2026-12-04 08:00", events["b"]!!.at())
        assertEquals("2026-12-04 09:00", events["c"]!!.at())
        // Sommerzeit und Datumswechsel: 22:30 UTC ist 00:30 am nächsten Tag.
        assertEquals("2026-07-05 00:30", events["d"]!!.at())
        assertEquals("2026-12-05 02:00", events["e"]!!.at())
        assertEquals("2026-12-04 07:45", events["f"]!!.at())
        assertEquals("2026-12-04 10:15", events["g"]!!.at())
        assertEquals("2026-12-04 11:15", events["h"]!!.at())
        assertEquals(8, events.size)
    }

    @Test fun `times are converted into the device zone`() {
        val text = cal("UID:a\nSUMMARY:x\nDTSTART;TZID=Europe/Berlin:20261204T003000", "UID:b\nSUMMARY:y\nDTSTART:20261204T160000")
        val events = parse(text, ZoneId.of("UTC"))
        assertEquals("2026-12-03 23:30", events[0].at())
        // Zeiten ohne Zone sind „lokal“ und bleiben, wie sie sind.
        assertEquals("2026-12-04 16:00", events[1].at())
    }

    @Test fun `folded lines, lf line ends and escapes`() {
        val text = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:lang-\n 1\nSUMMARY:Elternsprechtag\\, Klasse 7b\\; Raum\n  A\\\\B\\nmit Kaffee\nDTSTART;VALUE=DATE:2026\n\t1204\nEND:VEVENT\nEND:VCALENDAR\n"
        val e = parse(text).single()
        assertEquals("lang-1", e.id)
        assertEquals("Elternsprechtag, Klasse 7b; Raum A\\B mit Kaffee", e.title)
        assertEquals("2026-12-04", e.date)
        assertEquals(listOf("A:1", "B:23"), Ics.unfold("A:1\r\nB:2\r\n 3\r\n"))
        assertEquals(parse(cal("UID:a\nSUMMARY:x\nDTSTART:20261204T080000")), parse(cal("UID:a\nSUMMARY:x\nDTSTART:20261204T080000", eol = "\n")))
    }

    @Test fun `missing uid gets a stable replacement id`() {
        val text = cal("SUMMARY:Zahnarzt\nDTSTART:20261204T080000", "SUMMARY:Zahnarzt\nDTSTART:20261205T080000")
        val a = parse(text)
        assertEquals(2, a.map { it.id }.distinct().size)
        assertEquals(a.map { it.id }, parse(text).map { it.id })
        assertTrue(a.all { it.id.startsWith("gen-") })
    }

    @Test fun `broken input is skipped and never throws`() {
        assertEquals(emptyList<CalEvent>(), parse(""))
        assertEquals(emptyList<CalEvent>(), parse("<html><body>Login</body></html>"))
        assertEquals(emptyList<CalEvent>(), parse("BEGIN:VEVENT\nSUMMARY:offen ohne Ende\nDTSTART:20261204T080000"))
        val events = parse(
            cal(
                "UID:1\nSUMMARY:ohne Start",
                "UID:2\nSUMMARY:Unsinn\nDTSTART:gestern",
                "UID:3\nSUMMARY:Monat 13\nDTSTART;VALUE=DATE:20261345",
                "UID:4\nSUMMARY:Stunde 25\nDTSTART:20261204T250000",
                "UID:5\nDTSTART;VALUE=DATE:20261204",
                "UID:6\nSUMMARY:Abgesagt\nSTATUS:CANCELLED\nDTSTART;VALUE=DATE:20261204",
                "UID:7\nSUMMARY:Gut\nkaputte zeile ohne doppelpunkt\nDTSTART;VALUE=DATE:20261204\nRRULE:FREQ=QUATSCH",
            ),
        )
        assertEquals(listOf("Termin", "Gut"), events.map { it.title })
        // Zufälliger Müll darf nichts werfen.
        parse("BEGIN:VEVENT\n:::\n;;;=\nDTSTART;TZID=\":20261204T080000\nEND:VEVENT")
        parse("BEGIN:VEVENT\nDTSTART:20261204T080000\nRRULE:FREQ=DAILY;INTERVAL=0;COUNT=x;UNTIL=nie;BYDAY=XX\nEND:VEVENT", window = Ics.window(monday))
    }

    @Test fun `alarm fields do not leak into the event`() {
        val e = parse(cal("UID:a\nSUMMARY:Konzert\nDTSTART:20261204T190000\nBEGIN:VALARM\nSUMMARY:Erinnerung\nTRIGGER:-PT15M\nEND:VALARM")).single()
        assertEquals("Konzert", e.title)
    }

    @Test fun `weekly series are expanded inside the window only`() {
        val window = Ics.window(monday)
        val text = cal(
            "UID:t\nSUMMARY:Fußballtraining\nDTSTART;TZID=Europe/Berlin:20260907T160000\nRRULE:FREQ=WEEKLY;BYDAY=MO\nEXDATE;TZID=Europe/Berlin:20261207T160000",
            // Der Termin am 14.12. wurde auf Dienstag verlegt.
            "UID:t\nSUMMARY:Fußballtraining (verlegt)\nRECURRENCE-ID;TZID=Europe/Berlin:20261214T160000\nDTSTART;TZID=Europe/Berlin:20261215T170000",
        )
        val events = parse(text, window = window).sortedBy { it.date }
        val dates = events.map { it.date }
        assertEquals(listOf("2026-11-23", "2026-11-30", "2026-12-15", "2026-12-21"), dates.take(4))
        assertEquals("Fußballtraining (verlegt)", events[2].title)
        assertEquals("17:00", events[2].time)
        assertTrue(dates.toString(), dates.all { it >= "2026-11-22" && it <= "2027-03-31" })
        assertEquals(events.size, events.map { it.id }.distinct().size)
        // Ohne Zeitfenster wird nicht aufgelöst: nur der erste Termin der Serie (und der verlegte Einzeltermin).
        assertEquals(listOf("2026-09-07", "2026-12-15"), parse(text).map { it.date })
    }

    @Test fun `series respect count, until, interval and several weekdays`() {
        val window = Ics.window(monday)
        fun dates(rule: String, start: String = "DTSTART:20261123T100000") =
            parse(cal("UID:s\nSUMMARY:x\n$start\n$rule"), window = window).map { it.date }.filter { it >= "2026-11-23" && it <= "2027-03-30" }
        assertEquals(listOf("2026-11-23", "2026-11-24", "2026-11-25"), dates("RRULE:FREQ=DAILY;COUNT=3"))
        assertEquals(listOf("2026-11-23", "2026-11-25", "2026-11-27"), dates("RRULE:FREQ=DAILY;INTERVAL=2;UNTIL=20261127T225959Z"))
        assertEquals(
            listOf("2026-11-23", "2026-11-25", "2026-12-07", "2026-12-09"),
            dates("RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=4"),
        )
        // COUNT zählt ab dem ersten Termin, auch wenn der lange vor dem Zeitfenster liegt.
        assertEquals(emptyList<String>(), dates("RRULE:FREQ=WEEKLY;COUNT=5", "DTSTART:20260105T100000"))
        assertEquals(listOf("2026-12-05"), dates("RRULE:FREQ=YEARLY", "DTSTART;VALUE=DATE:20141205"))
        assertEquals(listOf("2026-12-15", "2027-01-15", "2027-02-15", "2027-03-15"), dates("RRULE:FREQ=MONTHLY", "DTSTART;VALUE=DATE:20260115"))
        // Den 31. gibt es nicht in jedem Monat.
        assertEquals(listOf("2026-12-31", "2027-01-31"), dates("RRULE:FREQ=MONTHLY", "DTSTART;VALUE=DATE:20260131"))
        // Nicht unterstützte Regel („jeder erste Montag“): nur der erste Termin.
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=MONTHLY;BYDAY=1MO"))
    }

    // ---- Klassenarbeiten erkennen ----

    @Test fun `exams are recognised from keyword plus subject`() {
        val cases = mapOf(
            "Mathe Klassenarbeit" to "Mathematik",
            "Klassenarbeit Mathematik 7b" to "Mathematik",
            "KA Englisch" to "Englisch",
            "7b: Deutsch-KA Nr. 2" to "Deutsch",
            "KA2 Bio" to "Biologie",
            "Mathearbeit" to "Mathematik",
            "Englischarbeit (Unit 3)" to "Englisch",
            "Vokabeltest Franz" to "Französisch",
            "Test Geschi" to "Geschichte",
            "Biotest Zelle" to "Biologie",
            "Klausur Physik" to "Physik",
            "Chemie: Lernkontrolle" to "Chemie",
            "Schulaufgabe Latein" to "Latein",
            "Geo Test Europa" to "Erdkunde",
            "Arbeit Erdkunde" to "Erdkunde",
            "Info-Test" to "Informatik",
            "Politik Test" to "Politik",
            "Reli Arbeit" to "Religion",
            "KA Eng" to "Englisch",
            "KLASSENARBEIT MATHE" to "Mathematik",
            "KA Ma" to "Mathematik",
            "Musik Test" to "Musik",
        )
        cases.forEach { (title, subject) -> assertEquals(title, subject, Ics.detectExam(title, subjects)) }
    }

    @Test fun `ordinary events are not mistaken for exams`() {
        listOf(
            "Arbeitsgemeinschaft Mathe", "Elternabend", "Testspiel Fußball", "Testspiel Sport", "Mathe Nachhilfe",
            "Klassenarbeit", "KA", "Vokabeltest Unit 3", "Kanu-Ausflug Sport", "Kartenverkauf Musik", "Projektarbeit Bio abgeben",
            "Gruppenarbeit Deutsch", "Rückgabe Mathearbeit", "Arbeitsblatt Englisch", "Protest Kunst", "Mathe", "Bio-Exkursion",
            "Kaffee mit Deutsch-Lehrerin", "Fußballtraining", "", "Testament Geschichte", "Arbeitsgemeinschaft", "Elternabend Klasse 7b Mathe",
        ).forEach { assertNull(it, Ics.detectExam(it, subjects)) }
    }

    @Test fun `subjects use the name from the timetable`() {
        val own = Logic.knownSubjects(AppState(timetable = mapOf(1 to listOf("Mathe", "Werte und Normen", "Geographie"))))
        assertEquals("Mathe", Ics.detectExam("Klassenarbeit Mathematik", own))
        assertEquals("Mathe", Ics.detectExam("Mathearbeit", own))
        assertEquals("Werte und Normen", Ics.detectExam("Test Werte und Normen", own))
        assertEquals("Geographie", Ics.detectExam("Geo KA", own))
        assertNull(Ics.detectExam("Test der Normen", own))
    }

    // ---- Abgleich zusammenführen ----

    private fun ev(id: String, title: String, date: String, time: String = "", source: String = src) = CalEvent(id, title, date, time, source)
    private fun withUrls(vararg urls: String) = AppState(settings = Settings(calendarUrls = urls.toList()))
    private fun ok(url: String, vararg events: CalEvent) = Ics.SourceResult(url, events.toList())

    @Test fun `merge replaces a source, keeps the window and adds exams`() {
        val state = withUrls(src, family).copy(
            events = listOf(ev("old", "Altes", "2026-12-01"), ev("f1", "Oma", "2026-12-02", source = family), ev("x", "Weg", "2026-12-02", source = "https://weg.example/a.ics")),
        )
        val (next, report) = Ics.merge(
            state,
            listOf(
                ok(
                    src,
                    ev("a", "Mathe Klassenarbeit", "2026-12-04", source = ""),
                    ev("b", "Zu alt", "2026-11-22"), ev("c", "Gerade noch", "2026-11-23"),
                    ev("d", "Letzter Tag", "2027-03-30"), ev("e", "Zu weit", "2027-03-31"),
                    ev("g", "KA Englisch", "2026-11-27"),
                ),
                Ics.SourceResult(family, error = "Keine Verbindung"),
            ),
            monday, "2026-11-30T17:00",
        )
        assertEquals(listOf("c", "g", "f1", "a", "d"), next.events.map { it.id })
        assertEquals(src, next.events.first { it.id == "a" }.source)
        assertEquals("2026-11-30T17:00", next.settings.calendarSyncedAt)
        // Nur die kommende Arbeit wird eingetragen, die vom letzten Freitag nicht mehr.
        val exam = next.exams.single()
        assertEquals(Triple("Mathematik", "2026-12-04", "Mathe Klassenarbeit"), Triple(exam.subject, exam.date, exam.topics))
        assertEquals(listOf(exam), report.newExams)
        assertEquals(5, report.events)
        assertEquals(mapOf(family to "Keine Verbindung"), report.errors)
    }

    @Test fun `merge adds no duplicates and never touches manual exams`() {
        val manual = Exam("hand", "Mathematik", "2026-12-04", "Bruchrechnung")
        val other = Exam("hand2", "Englisch", "2026-12-10")
        val state = withUrls(src).copy(exams = listOf(manual, other))
        val results = listOf(ok(src, ev("a", "Mathe Klassenarbeit", "2026-12-04"), ev("a2", "Mathearbeit", "2026-12-04"), ev("b", "KA Deutsch", "2026-12-11"), ev("b2", "Deutsch Klassenarbeit", "2026-12-11")))
        val (next, report) = Ics.merge(state, results, monday, "t")
        assertEquals(listOf("Deutsch"), report.newExams.map { it.subject })
        assertEquals(listOf(manual, other), next.exams.take(2))
        assertEquals(3, next.exams.size)
        // Zweiter Abgleich mit demselben Kalender ändert nichts mehr.
        val (again, report2) = Ics.merge(next, results, monday, "t")
        assertEquals(next, again)
        assertTrue(report2.newExams.isEmpty())
        // Kalender leer: die von Hand eingetragenen bleiben, die automatische geht.
        val (emptied, report3) = Ics.merge(again, listOf(ok(src)), monday, "t")
        assertEquals(listOf(manual, other), emptied.exams)
        assertEquals(1, report3.removedExams)
    }

    @Test fun `a failed source keeps its events, exams and the sync time`() {
        val (first, _) = Ics.merge(withUrls(src), listOf(ok(src, ev("a", "Mathe KA", "2026-12-04"), ev("b", "Zahnarzt", "2026-12-05", "15:00"))), monday, "t1")
        val (next, report) = Ics.merge(first, listOf(Ics.SourceResult(src, error = "Der Kalender-Dienst antwortet nicht.")), monday.plusDays(1), "t2")
        assertEquals(first, next)
        assertEquals("t1", next.settings.calendarSyncedAt)
        assertEquals(mapOf(src to "Der Kalender-Dienst antwortet nicht."), report.errors)
    }

    @Test fun `events of removed addresses disappear`() {
        val results = listOf(ok(src, ev("a", "Zahnarzt", "2026-12-04")), ok(family, ev("b", "Oma", "2026-12-05")))
        val (first, _) = Ics.merge(withUrls(src, family), results, monday, "t")
        assertEquals(listOf("a", "b"), first.events.map { it.id })
        val removed = first.copy(settings = first.settings.copy(calendarUrls = listOf(family)))
        // Ein Ergebnis für die inzwischen entfernte Adresse wird ignoriert.
        val (next, report) = Ics.merge(removed, results, monday, "t")
        assertEquals(listOf("b"), next.events.map { it.id })
        assertTrue(report.errors.isEmpty())
        // Auch ganz ohne neues Ergebnis verschwinden die Termine der entfernten Adresse.
        assertEquals(listOf("b"), Ics.merge(removed, emptyList(), monday, "t").first.events.map { it.id })
    }

    @Test fun `a deleted auto exam stays deleted and a moved one follows the calendar`() {
        val feed = listOf(ok(src, ev("a", "Mathe KA", "2026-12-04"), ev("p", "Test Feueralarm Physik-Raum", "2026-12-08")))
        val (first, _) = Ics.merge(withUrls(src), feed, monday, "t")
        assertEquals(listOf("Mathematik", "Physik"), first.exams.map { it.subject })
        // Eltern löschen den Fehlgriff – beim nächsten Abgleich kommt er nicht wieder.
        val cleaned = first.copy(exams = first.exams.filter { it.subject == "Mathematik" })
        val (second, _) = Ics.merge(cleaned, feed, monday, "t")
        assertEquals(listOf("Mathematik"), second.exams.map { it.subject })
        // Die Lehrkraft verlegt die Arbeit: alter Eintrag weg, neuer da.
        val (third, report) = Ics.merge(second, listOf(ok(src, ev("a", "Mathe KA", "2026-12-11"), ev("p", "Test Feueralarm Physik-Raum", "2026-12-08"))), monday, "t")
        assertEquals(listOf("Mathematik" to "2026-12-11"), third.exams.map { it.subject to it.date })
        assertEquals(1, report.removedExams)
        // Vergangene automatische Einträge bleiben stehen, auch wenn der Kalender sie nicht mehr liefert.
        val (later, _) = Ics.merge(third, listOf(ok(src)), LocalDate.of(2026, 12, 12), "t")
        assertEquals(1, later.exams.size)
    }

    // ---- Abruf ----

    @Test fun `addresses are validated and webcal becomes https`() {
        assertEquals("https://iserv.example/cal?token=abc", CalendarSync.normalizeUrl("  webcal://iserv.example/cal?token=abc "))
        assertEquals("https://iserv.example/cal", CalendarSync.normalizeUrl("HTTPS://iserv.example/cal"))
        assertEquals("https://iserv.example/cal.ics", CalendarSync.normalizeUrl("iserv.example/cal.ics"))
        listOf("", "http://iserv.example/cal", "HTTP://iserv.example/cal", "ftp://iserv.example/cal", "https://", "kalender", "https://a b.example/x", "file:///etc/hosts").forEach {
            try { CalendarSync.normalizeUrl(it); fail("angenommen: $it") } catch (e: CalendarException) { assertTrue(e.message!!.isNotBlank()) }
        }
    }

    @Test fun `sync loads every address and reports errors per address`() {
        val http = "http://unsicher.example/cal.ics"
        val web = "https://seite.example/kalender"
        val requested = mutableListOf<String>()
        CalendarSync.io = Dispatchers.Unconfined
        CalendarSync.fetch = { url ->
            requested += url
            when (url) {
                src -> cal("UID:a\nSUMMARY:Mathe Klassenarbeit\nDTSTART;VALUE=DATE:20261204", "UID:t\nSUMMARY:Training\nDTSTART:20261109T160000\nRRULE:FREQ=WEEKLY")
                family -> throw CalendarException("Keine Verbindung zum Kalender. Ist das Internet an und die Adresse richtig?")
                web -> "<html>Anmelden</html>"
                else -> throw IllegalStateException("unerwartet: $url")
            }
        }
        val file = tmp.newFile("state.json").apply { delete() }
        val store = Store(file)
        store.update { withUrls(src, family, web, http).copy(events = listOf(ev("alt", "Oma", "2026-12-02", source = family))) }
        val report = runBlocking { CalendarSync.sync(store, monday, berlin) }

        assertEquals(listOf(src, family, web), requested) // die http-Adresse wird gar nicht erst abgerufen
        assertEquals(setOf(family, web, http), report.errors.keys)
        assertTrue(report.errors[http]!!, "http" in report.errors[http]!!)
        assertTrue(report.errors[web]!!, "kein iCal-Kalender" in report.errors[web]!!)
        val state = store.state.value
        assertEquals("Mathematik", state.exams.single().subject)
        assertEquals("Mathematik", report.newExams.single().subject)
        assertTrue(state.events.any { it.id == "alt" })
        assertEquals("16:00", state.events.first { it.title == "Training" && it.date == "2026-11-30" }.time)
        assertEquals(state.events.size, report.events)
        assertTrue(state.settings.calendarSyncedAt.isNotEmpty())
        // Der Store schreibt im Hintergrund – warten, bis der neue Stand in der Datei steht.
        repeat(100) { if (!file.exists() || "calendarSyncedAt\":\"\"" in file.readText()) Thread.sleep(20) }
    }

    @Test fun `automatic sync is due after six hours`() {
        val now = LocalDateTime.of(2026, 11, 30, 17, 0)
        assertFalse(CalendarSync.isStale(Settings(), now))
        assertTrue(CalendarSync.isStale(Settings(calendarUrls = listOf(src)), now))
        assertFalse(CalendarSync.isStale(Settings(calendarUrls = listOf(src), calendarSyncedAt = "2026-11-30T11:01"), now))
        assertTrue(CalendarSync.isStale(Settings(calendarUrls = listOf(src), calendarSyncedAt = "2026-11-30T11:00"), now))
        assertTrue(CalendarSync.isStale(Settings(calendarUrls = listOf(src), calendarSyncedAt = "kaputt"), now))
    }

    // ---- Anzeige und Erinnerung ----

    @Test fun `home shows today and the next seven days, at most five, sorted`() {
        val state = AppState(
            events = listOf(
                ev("1", "Gestern", "2026-11-29"), ev("2", "Fußballtraining", "2026-11-30", "16:00"), ev("3", "Wandertag", "2026-11-30"),
                ev("4", "Zahnarzt", "2026-12-01", "08:15"), ev("5", "Mathe Klassenarbeit", "2026-12-04"), ev("6", "Oma", "2026-12-07", "15:00"),
                ev("7", "Zu spät", "2026-12-08"), ev("8", "Chor", "2026-12-07", "17:00"), ev("9", "Kino", "2026-12-07", "19:00"),
            ),
        )
        val shown = Ics.upcoming(state, monday)
        assertEquals(
            listOf("Heute  Wandertag", "Heute 16:00  Fußballtraining", "Di 01.12. 08:15  Zahnarzt", "Fr 04.12.  Mathe Klassenarbeit", "Mo 07.12. 15:00  Oma"),
            shown.map { Ics.label(it, monday) },
        )
        assertEquals("Mo 30.11. 16:00  Fußballtraining", Ics.label(state.events[1], monday.minusDays(1)))
        assertTrue(Ics.upcoming(AppState(), monday).isEmpty())
    }

    @Test fun `reminder names todays events and stays silent without any`() {
        assertNull(Reminders.message(AppState(events = listOf(ev("1", "Morgen", "2026-12-01"))), monday))
        val events = listOf(ev("1", "Fußballtraining", "2026-11-30", "16:00"), ev("2", "Wandertag", "2026-11-30"))
        assertEquals("Heute: Wandertag, 16:00 Fußballtraining.", Reminders.message(AppState(events = events), monday))
        val many = (1..5).map { ev("$it", "T$it", "2026-11-30", "1$it:00") }
        assertEquals("Heute: 11:00 T1, 12:00 T2, 13:00 T3 und 2 weitere.", Reminders.message(AppState(events = many), monday))
        // Die Arbeit von heute wird nicht doppelt genannt.
        val exam = AppState(events = listOf(ev("1", "Mathe KA", "2026-11-30")), exams = listOf(Exam("x", "Mathematik", "2026-11-30", "Mathe KA")))
        assertEquals("Heute ist Mathematik-Arbeit – viel Erfolg!", Reminders.message(exam, monday))
    }
}
