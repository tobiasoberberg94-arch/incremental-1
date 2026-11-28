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
        // Nicht unterstützte Regeln: nur der erste Termin.
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=YEARLY;BYDAY=1MO"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=MONTHLY;BYDAY=1MO,TU"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=WEEKLY;BYDAY=1MO"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=MONTHLY;BYDAY=0MO"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=MONTHLY;BYDAY=1MO;BYMONTHDAY=23"))
        assertEquals(listOf("2026-11-23"), dates("RRULE:FREQ=YEARLY;BYWEEKNO=48"))
    }

    @Test fun `monthly series on the nth weekday are expanded`() {
        val window = Ics.window(monday)
        fun dates(rule: String, start: String = "DTSTART:20261123T100000") =
            parse(cal("UID:s\nSUMMARY:x\n$start\n$rule"), window = window).map { it.date }.filter { it >= "2026-11-23" && it <= "2027-03-30" }
        val firstMondays = listOf("2026-12-07", "2027-01-04", "2027-02-01", "2027-03-01")
        // Der Starttag (23.11., vierter Montag) passt nicht zur Regel und zählt dann nicht mit.
        assertEquals(firstMondays, dates("RRULE:FREQ=MONTHLY;BYDAY=1MO"))
        assertEquals(firstMondays, dates("RRULE:FREQ=MONTHLY;BYDAY=+1MO", "DTSTART;VALUE=DATE:20260105"))
        // Outlook schreibt dieselbe Regel mit BYSETPOS.
        assertEquals(firstMondays, dates("RRULE:FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1"))
        val lastFriday = "DTSTART;TZID=Europe/Berlin:20261127T140000"
        assertEquals(listOf("2026-11-27", "2026-12-25", "2027-01-29", "2027-02-26", "2027-03-26"), dates("RRULE:FREQ=MONTHLY;BYDAY=-1FR", lastFriday))
        assertEquals(listOf("2026-11-27", "2026-12-25", "2027-01-29", "2027-02-26", "2027-03-26"), dates("RRULE:FREQ=MONTHLY;BYDAY=FR;BYSETPOS=-1", lastFriday))
        assertEquals(listOf("2026-11-27", "2026-12-25"), dates("RRULE:FREQ=MONTHLY;BYDAY=-1FR;COUNT=2", lastFriday))
        assertEquals(listOf("2026-11-27", "2027-01-29", "2027-03-26"), dates("RRULE:FREQ=MONTHLY;INTERVAL=2;BYDAY=-1FR", lastFriday))
        assertEquals(listOf("2026-11-27", "2026-12-25", "2027-01-29"), dates("RRULE:FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270129T130000Z", lastFriday))
        assertEquals(listOf("2026-11-27", "2026-12-25"), dates("RRULE:FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270129T125959Z", lastFriday))
        assertEquals(
            listOf("2026-11-27", "2027-01-29", "2027-02-26", "2027-03-26"),
            dates("RRULE:FREQ=MONTHLY;BYDAY=-1FR\nEXDATE;TZID=Europe/Berlin:20261225T140000", lastFriday),
        )
        // COUNT zählt ab dem ersten Termin, auch lange vor dem Zeitfenster (Jan–Dez 2026 = 12 Termine).
        assertEquals(listOf("2026-12-07"), dates("RRULE:FREQ=MONTHLY;BYDAY=1MO;COUNT=12", "DTSTART;VALUE=DATE:20260105"))
        // Mehrere Positionen; den fünften Montag gibt es nur in manchen Monaten.
        assertEquals(listOf("2026-12-07", "2026-12-21", "2027-01-04", "2027-01-18"), dates("RRULE:FREQ=MONTHLY;BYDAY=1MO,3MO").take(4))
        assertEquals(listOf("2026-11-30", "2027-03-29"), dates("RRULE:FREQ=MONTHLY;BYDAY=5MO", "DTSTART;VALUE=DATE:20261130"))
        // IDs bleiben je Termin eindeutig.
        val events = parse(cal("UID:s\nSUMMARY:x\nDTSTART;VALUE=DATE:20261207\nRRULE:FREQ=MONTHLY;BYDAY=1MO"), window = window)
        assertEquals(listOf("s#2026-12-07", "s#2027-01-04", "s#2027-02-01", "s#2027-03-01"), events.map { it.id })
    }

    // ---- Mehrtägige Termine ----

    @Test fun `all-day events span every day up to the exclusive end`() {
        val events = parse(
            cal(
                "UID:k\nSUMMARY:Klassenfahrt\nDTSTART;VALUE=DATE:20261207\nDTEND;VALUE=DATE:20261212",
                // Ein eintägiger Termin hat laut Standard sein DTEND am Folgetag.
                "UID:e\nSUMMARY:Wandertag\nDTSTART;VALUE=DATE:20261204\nDTEND;VALUE=DATE:20261205",
                "UID:d\nSUMMARY:Projekttage\nDTSTART;VALUE=DATE:20261214\nDURATION:P3D",
                "UID:w\nSUMMARY:Praktikum\nDTSTART;VALUE=DATE:20270111\nDURATION:P1W",
                "UID:d1\nSUMMARY:Ein Tag\nDTSTART;VALUE=DATE:20261218\nDURATION:P1D",
                // Mit Uhrzeit bleibt der Termin am Starttag – über Mitternacht und über mehrere Tage.
                "UID:n\nSUMMARY:Lesenacht\nDTSTART:20261204T200000\nDTEND:20261205T080000",
                "UID:f\nSUMMARY:Freizeit\nDTSTART:20261207T080000\nDTEND:20261211T160000",
                "UID:p\nSUMMARY:Party\nDTSTART:20261212T200000\nDURATION:PT6H",
                // Unsinnige Enden: eintägig.
                "UID:x1\nSUMMARY:Ende gleich Start\nDTSTART;VALUE=DATE:20261220\nDTEND;VALUE=DATE:20261220",
                "UID:x2\nSUMMARY:Ende vor Start\nDTSTART;VALUE=DATE:20261221\nDTEND;VALUE=DATE:20261201",
                "UID:x3\nSUMMARY:Ende kaputt\nDTSTART;VALUE=DATE:20261222\nDTEND:irgendwann\nDURATION:Pxx",
                "SUMMARY:Ohne UID\nDTSTART;VALUE=DATE:20261228\nDTEND;VALUE=DATE:20261230",
            ),
        ).groupBy { it.title }
        fun days(title: String) = events[title]!!.map { it.at().trim() }
        assertEquals(listOf("2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11"), days("Klassenfahrt"))
        assertEquals(setOf(CalEvent("k", "Klassenfahrt", "2026-12-09", "", src)), events["Klassenfahrt"]!!.filter { it.date == "2026-12-09" }.toSet())
        assertEquals(listOf("k"), events["Klassenfahrt"]!!.map { it.id }.distinct())
        assertEquals(listOf("2026-12-04"), days("Wandertag"))
        assertEquals(listOf("2026-12-14", "2026-12-15", "2026-12-16"), days("Projekttage"))
        assertEquals(7, days("Praktikum").size)
        assertEquals("2027-01-17", days("Praktikum").last())
        assertEquals(listOf("2026-12-18"), days("Ein Tag"))
        assertEquals(listOf("2026-12-04 20:00"), days("Lesenacht"))
        assertEquals(listOf("2026-12-07 08:00"), days("Freizeit"))
        assertEquals(listOf("2026-12-12 20:00"), days("Party"))
        assertEquals(listOf("2026-12-20"), days("Ende gleich Start"))
        assertEquals(listOf("2026-12-21"), days("Ende vor Start"))
        assertEquals(listOf("2026-12-22"), days("Ende kaputt"))
        assertEquals(listOf("2026-12-28", "2026-12-29"), days("Ohne UID"))
        assertEquals(1, events["Ohne UID"]!!.map { it.id }.distinct().size)
        // Eine absurde Länge wird begrenzt und wirft nicht.
        assertEquals(400, parse(cal("UID:z\nSUMMARY:Ewig\nDTSTART;VALUE=DATE:20200101\nDTEND;VALUE=DATE:20991231")).size)
    }

    @Test fun `a span that began before the window still runs today`() {
        val text = cal(
            "UID:h\nSUMMARY:Herbstferien\nDTSTART;VALUE=DATE:20261110\nDTEND;VALUE=DATE:20261205",
            "UID:lang\nSUMMARY:Schuljahr\nDTSTART;VALUE=DATE:20260901\nDTEND;VALUE=DATE:20270720",
        )
        val parsed = parse(text, window = Ics.window(monday))
        val (state, report) = Ics.merge(withUrls(src), listOf(ok(src, *parsed.toTypedArray())), monday, "t")
        val ferien = state.events.filter { it.title == "Herbstferien" }.map { it.date }
        // Im Zustand stehen nur die Tage im Zeitfenster (heute−7 … heute+120).
        assertEquals("2026-11-23", ferien.first())
        assertEquals("2026-12-04", ferien.last())
        assertEquals(12, ferien.size)
        assertEquals("2027-03-30", state.events.last { it.title == "Schuljahr" }.date)
        assertEquals(2, Ics.countEvents(state.events))
        assertTrue(report.newExams.isEmpty())
        assertEquals(listOf("Heute bis Fr 04.12.  Herbstferien", "Heute bis Di 30.03.  Schuljahr"), Ics.upcoming(state, monday).map { Ics.label(it, monday, Ics.lastDay(state, it)) })
        assertEquals("Heute: Herbstferien (bis Fr 04.12.), Schuljahr (bis Di 30.03.).", Reminders.message(state, monday))
        // Ein zweiter Abgleich ändert nichts.
        assertEquals(state, Ics.merge(state, listOf(ok(src, *parsed.toTypedArray())), monday, "t").first)
    }

    @Test fun `multi-day series are expanded per occurrence`() {
        // Jedes Wochenende (Sa + So) Turnier; der 21./22.11. beginnt vor dem Zeitfenster.
        val text = cal("UID:w\nSUMMARY:Turnier\nDTSTART;VALUE=DATE:20261107\nDTEND;VALUE=DATE:20261109\nRRULE:FREQ=WEEKLY\nEXDATE;VALUE=DATE:20261205")
        val events = parse(text, window = Ics.window(monday)).filter { it.date >= "2026-11-23" && it.date <= "2026-12-14" }
        assertEquals(
            listOf("2026-11-28 w#2026-11-28", "2026-11-29 w#2026-11-28", "2026-12-12 w#2026-12-12", "2026-12-13 w#2026-12-12"),
            events.map { "${it.date} ${it.id}" },
        )
        val state = AppState(events = events)
        assertEquals(listOf("Sa 12.12. bis So 13.12.  Turnier"), Ics.upcoming(state, LocalDate.of(2026, 12, 7)).map { Ics.label(it, LocalDate.of(2026, 12, 7), Ics.lastDay(state, it)) })
    }

    @Test fun `home and reminder show a running multi-day event once`() {
        val trip = (7..11).map { ev("k", "Klassenfahrt", "2026-12-%02d".format(it)) }
        val state = AppState(
            events = trip + listOf(
                ev("t", "Fußballtraining", "2026-12-10", "16:00"),
                // Tägliche Serie und fremde Termine an Nachbartagen werden nicht zusammengezogen.
                ev("a#2026-12-10", "Adventskalender", "2026-12-10"), ev("a#2026-12-11", "Adventskalender", "2026-12-11"),
                ev("k", "Klassenfahrt", "2026-12-12", source = family),
            ),
        )
        fun shown(today: LocalDate) = Ics.upcoming(state, today, limit = 10).map { Ics.label(it, today, Ics.lastDay(state, it)) }
        // Vorher: einmal mit Anfang und Ende.
        assertEquals(listOf("Mo 07.12. bis Fr 11.12.  Klassenfahrt"), shown(monday))
        // Währenddessen: heute, nicht an jedem Tag einzeln.
        val thursday = LocalDate.of(2026, 12, 10)
        assertEquals(
            listOf("Heute  Adventskalender", "Heute bis Fr 11.12.  Klassenfahrt", "Heute 16:00  Fußballtraining", "Fr 11.12.  Adventskalender", "Sa 12.12.  Klassenfahrt"),
            shown(thursday),
        )
        assertEquals("Heute: Adventskalender, Klassenfahrt (bis Fr 11.12.), 16:00 Fußballtraining.", Reminders.message(state, thursday))
        // Am letzten Tag ohne „bis“.
        val friday = LocalDate.of(2026, 12, 11)
        assertEquals(listOf("Heute  Adventskalender", "Heute  Klassenfahrt", "Sa 12.12.  Klassenfahrt"), shown(friday))
        assertEquals("Heute: Adventskalender, Klassenfahrt.", Reminders.message(state, friday))
        assertEquals("2026-12-11", Ics.lastDay(state, trip[0]))
        assertEquals("2026-12-10", Ics.lastDay(state, state.events.first { it.id == "t" }))
        assertEquals(5, Ics.countEvents(state.events))
        // Die Standard-Liste bleibt bei höchstens fünf Zeilen.
        assertEquals(5, Ics.upcoming(state, thursday).size)
    }

    @Test fun `a multi-day exam is entered once, on its first day`() {
        fun feed(from: Int) = listOf(ok(src, *(from..from + 1).map { ev("v", "Mathe Vergleichsarbeit", "2026-12-%02d".format(it)) }.toTypedArray(), ev("z", "Zahnarzt", "2026-12-03", "15:00")))
        val (first, report) = Ics.merge(withUrls(src), feed(3), monday, "t")
        assertEquals(listOf("Mathematik" to "2026-12-03"), first.exams.map { it.subject to it.date })
        assertEquals(1, report.newExams.size)
        assertEquals(3, first.events.size)
        // Auch am zweiten Tag (der erste ist dann schon vorbei) kommt keine zweite Arbeit dazu.
        val (second, report2) = Ics.merge(first, feed(3), LocalDate.of(2026, 12, 4), "t")
        assertEquals(first.exams, second.exams)
        assertTrue(report2.newExams.isEmpty())
        assertEquals(0, report2.removedExams)
        // Um einen Tag verlegt: der neue erste Tag war bisher nur Folgetag – trotzdem zieht die Arbeit um.
        val (moved, report3) = Ics.merge(first, feed(4), monday, "t")
        assertEquals(listOf("Mathematik" to "2026-12-04"), moved.exams.map { it.subject to it.date })
        assertEquals(1, report3.removedExams)
        // Von den Eltern gelöscht: bleibt gelöscht, auch der zweite Tag bringt sie nicht zurück.
        val cleaned = first.copy(exams = emptyList())
        assertTrue(Ics.merge(cleaned, feed(3), monday, "t").first.exams.isEmpty())
        assertTrue(Ics.merge(cleaned, feed(3), LocalDate.of(2026, 12, 4), "t").first.exams.isEmpty())
        // Erster Abgleich mitten im Termin: der erste Tag ist vorbei, es wird nichts eingetragen.
        assertTrue(Ics.merge(withUrls(src), feed(3), LocalDate.of(2026, 12, 4), "t").first.exams.isEmpty())
        // Stand von vor der Umstellung (nur der erste Tag gespeichert): nichts doppelt.
        val legacy = first.copy(events = first.events.filterNot { it.date == "2026-12-04" })
        assertEquals(first.exams, Ics.merge(legacy, feed(3), monday, "t").first.exams)
    }

    @Test fun `removing an address also removes its upcoming automatic exams only`() {
        val manual = Exam("hand", "Biologie", "2026-12-09", "Zelle")
        val results = listOf(
            ok(src, ev("a", "Mathe KA", "2026-12-04"), ev("b", "KA Englisch", "2026-11-30"), ev("c", "KA Physik", "2026-12-01"), ev("z", "Zahnarzt", "2026-12-05")),
            ok(family, ev("d", "KA Deutsch", "2026-12-08"), ev("o", "Oma", "2026-12-06")),
        )
        val (state, _) = Ics.merge(withUrls(src, family).copy(exams = listOf(manual)), results, monday, "t")
        assertEquals(listOf("Biologie", "Mathematik", "Englisch", "Physik", "Deutsch"), state.exams.map { it.subject })
        // Dienstag: Englisch (gestern) ist vorbei und bleibt; Physik (heute) und Mathe stehen noch bevor.
        val next = Ics.removeSource(state, src, monday.plusDays(1))
        assertEquals(listOf(family), next.settings.calendarUrls)
        assertEquals(listOf("Oma", "KA Deutsch"), next.events.map { it.title })
        assertEquals(listOf("Biologie", "Englisch", "Deutsch"), next.exams.map { it.subject })
        assertEquals(manual, next.exams[0])
        // Ein späterer Abgleich bringt nichts zurück.
        assertEquals(next.exams, Ics.merge(next, results, monday.plusDays(1), "t").first.exams)
        // Unbekannte Adresse: nichts ändert sich.
        assertEquals(state, Ics.removeSource(state, "https://fremd.example/x.ics", monday))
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
