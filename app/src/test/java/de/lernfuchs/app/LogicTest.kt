package de.lernfuchs.app

import de.lernfuchs.app.data.AppJson
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.Exam
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.QuizAnswer
import de.lernfuchs.app.data.QuizQuestion
import de.lernfuchs.app.data.ReportLogic
import de.lernfuchs.app.data.ReportSender
import de.lernfuchs.app.data.Review
import de.lernfuchs.app.data.Settings
import de.lernfuchs.app.data.Store
import de.lernfuchs.app.notify.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class LogicTest {
    @get:Rule val tmp = TemporaryFolder()

    private val saturday = LocalDate.of(2026, 11, 28)
    private val monday = LocalDate.of(2026, 11, 30)

    private fun card(id: String, subject: String = "Englisch", box: Int = 0, due: LocalDate = monday, reps: Int = 0) =
        Card(id, subject, "front $id", "back $id", box = box, due = due.toString(), reps = reps)

    private fun question(id: String, subject: String) = QuizQuestion(id, subject, "Frage $id", listOf("a", "b", "c", "d"), 1)

    @Test fun `school year starts in August`() {
        assertEquals("2026/27", Logic.schoolYear(saturday))
        assertEquals("2025/26", Logic.schoolYear(LocalDate.of(2026, 7, 31)))
        assertEquals("2026/27", Logic.schoolYear(LocalDate.of(2026, 8, 1)))
    }

    @Test fun `timetable gives todays subjects and nothing on weekends`() {
        val state = AppState(timetable = mapOf(1 to listOf("Biologie", "Mathematik")))
        assertEquals(listOf("Biologie", "Mathematik"), Logic.todaySubjects(state, monday))
        assertTrue(Logic.todaySubjects(state, saturday).isEmpty())
    }

    @Test fun `correct answers move a card up with growing intervals`() {
        var c = card("a")
        val gaps = (1..7).map {
            c = Logic.rate(c, true, monday)
            Logic.daysUntil(c.due, monday)
        }
        assertEquals(listOf(1L, 2L, 4L, 8L, 16L, 32L, 32L), gaps)
        assertEquals(6, c.box)
        assertEquals(monday.toString(), c.firstSeen)
    }

    @Test fun `wrong answer sends a card back to box one and it returns tomorrow`() {
        val c = Logic.rate(card("a", box = 5, reps = 5), false, monday)
        assertEquals(1, c.box)
        assertEquals(1, c.lapses)
        assertEquals(monday.plusDays(1).toString(), c.due)
    }

    @Test fun `session has due cards plus a capped number of new ones`() {
        val due = (1..3).map { card("due$it", box = 2, due = monday.minusDays(1), reps = 2) }
        val notYet = card("later", box = 2, due = monday.plusDays(3), reps = 2)
        val fresh = (1..30).map { card("new$it") }
        val state = AppState(cards = due + notYet + fresh, settings = Settings(newCardsPerDay = 20))
        assertEquals(3, Logic.dueCards(state, monday).size)
        assertEquals(20, Logic.newCards(state, monday).size)
        assertEquals(23, Logic.sessionQueue(state, monday).size)
    }

    @Test fun `new cards already introduced today count against the daily limit`() {
        var state = AppState(cards = (1..10).map { card("n$it") }, settings = Settings(newCardsPerDay = 5))
        repeat(3) { state = Logic.applyReview(state, "n${it + 1}", true, monday) }
        assertEquals(2, Logic.newCards(state, monday).size)
        assertEquals(3, Logic.doneToday(state, monday))
        assertEquals(5, Logic.newCards(state, monday.plusDays(1)).size)
    }

    @Test fun `new cards from todays subjects come first`() {
        val state = AppState(
            timetable = mapOf(1 to listOf("Biologie")),
            cards = listOf(card("e", "Englisch"), card("b", "Biologie")),
        )
        assertEquals("b", Logic.newCards(state, monday).first().id)
    }

    @Test fun `daily question prefers todays subjects and stays fixed once answered`() {
        val state = AppState(
            timetable = mapOf(1 to listOf("Englisch")),
            quiz = listOf(question("m", "Mathematik"), question("e", "Englisch")),
        )
        assertEquals("e", Logic.dailyQuestion(state, monday)!!.id)
        val answered = state.copy(quizAnswers = listOf(QuizAnswer(monday.toString(), "m", 0, false)))
        assertEquals("m", Logic.dailyQuestion(answered, monday)!!.id)
        assertNull(Logic.dailyQuestion(AppState(), monday))
    }

    @Test fun `correctly solved questions are not asked again while others remain`() {
        val state = AppState(
            quiz = listOf(question("a", "Englisch"), question("b", "Englisch")),
            quizAnswers = listOf(QuizAnswer(saturday.toString(), "a", 1, true)),
        )
        (0L..5L).forEach { assertEquals("b", Logic.dailyQuestion(state, monday.plusDays(it))!!.id) }
    }

    @Test fun `next exam ignores past ones`() {
        val state = AppState(
            exams = listOf(
                Exam("1", "Deutsch", "2026-11-20"), Exam("2", "Mathematik", "2026-12-04"), Exam("3", "Englisch", "2026-12-10"),
            )
        )
        assertEquals("Mathematik", Logic.nextExam(state, saturday)!!.subject)
        assertEquals("04.12.", Logic.germanDate("2026-12-04"))
        assertEquals(6, Logic.daysUntil("2026-12-04", saturday))
    }

    @Test fun `grades follow the percentage key`() {
        assertEquals(1, Logic.gradeFor(23.0, 25))
        assertEquals(2, Logic.gradeFor(21.0, 25))
        assertEquals(3, Logic.gradeFor(17.0, 25))
        assertEquals(4, Logic.gradeFor(12.5, 25))
        assertEquals(5, Logic.gradeFor(8.0, 25))
        assertEquals(6, Logic.gradeFor(7.0, 25))
        assertEquals(6, Logic.gradeFor(0.0, 0))
    }

    @Test fun `streak counts consecutive days and survives until tomorrow`() {
        val days = listOf(monday.minusDays(2), monday.minusDays(1), monday)
        val state = AppState(reviews = days.map { Review(it.toString(), "c", "Englisch", true) })
        assertEquals(3, Logic.streak(state, monday))
        assertEquals(3, Logic.streak(state, monday.plusDays(1)))
        assertEquals(0, Logic.streak(state, monday.plusDays(2)))
    }

    @Test fun `subject stats list the weakest subject first`() {
        val state = AppState(
            cards = listOf(card("e"), card("m", "Mathematik")),
            reviews = listOf(
                Review(monday.toString(), "e", "Englisch", true), Review(monday.toString(), "e", "Englisch", true),
                Review(monday.toString(), "m", "Mathematik", false), Review(monday.toString(), "m", "Mathematik", true),
            ),
        )
        val stats = Logic.subjectStats(state, monday)
        assertEquals(listOf("Mathematik", "Englisch"), stats.map { it.subject })
        assertEquals(0.5f, stats.first().accuracy)
    }

    @Test fun `reminder mentions open cards, the quiz and a close exam`() {
        assertNull(Reminders.message(AppState(), monday))
        val state = AppState(
            cards = listOf(card("a")), quiz = listOf(question("q", "Englisch")),
            exams = listOf(Exam("1", "Mathematik", "2026-12-04")),
        )
        val text = Reminders.message(state, monday)!!
        assertTrue(text, "1 Karten" in text && "Quiz" in text && "In 4 Tagen ist Mathematik-Arbeit" in text)
    }

    @Test fun `store persists changes and restores them`() {
        val file = tmp.newFile("state.json").apply { delete() }
        val store = Store(file)
        store.update { it.copy(cards = listOf(card("a"))) }
        val backup = store.export()
        // Schreiben läuft im Hintergrund – kurz warten, bis die Datei da ist.
        repeat(50) { if (!file.exists()) Thread.sleep(20) }
        assertEquals(1, Store(file).state.value.cards.size)
        store.update { AppState() }
        store.import(backup)
        assertEquals("a", store.state.value.cards.single().id)
    }

    @Test fun `old backups without newer fields still load`() {
        val state = AppJson.decodeFromString<AppState>("""{"profile":{"childName":"Julian"},"unknown":1}""")
        assertEquals("Julian", state.profile.childName)
        assertEquals(20, state.settings.newCardsPerDay)
    }

    @Test fun `corrupt state file falls back to an empty state and is kept aside`() {
        val file = tmp.newFile("state.json").apply { writeText("{kaputt") }
        assertEquals(AppState(), Store(file).state.value)
        assertTrue(tmp.root.resolve("state.corrupt.json").exists())
    }

    @Test fun `daily report lists practice, stumbling blocks and the next exam`() {
        assertTrue("noch nicht gelernt" in ReportLogic.daily(AppState(), monday))
        val state = AppState(
            profile = de.lernfuchs.app.data.Profile("Julian", onboarded = true),
            cards = listOf(card("a"), card("b", "Mathematik")),
            reviews = listOf(
                Review(monday.toString(), "a", "Englisch", false), Review(monday.toString(), "a", "Englisch", true),
                Review(monday.toString(), "b", "Mathematik", true), Review(saturday.toString(), "b", "Mathematik", false),
            ),
            quizAnswers = listOf(QuizAnswer(monday.toString(), "q", 0, false)),
            exams = listOf(Exam("1", "Mathematik", "2026-12-04")),
        )
        val text = ReportLogic.daily(state, monday)
        assertTrue(text, text.startsWith("Tagesbericht für Julian – Montag, 30.11."))
        assertTrue(text, "2 Karten geübt, 66 % der Antworten gewusst." in text)
        assertTrue(text, "Noch unsicher: front a (Englisch)" in text && "front b" !in text)
        assertTrue(text, "Quiz des Tages: falsch" in text)
        assertTrue(text, "Mathematik am 04.12. (in 4 Tagen)" in text)
    }

    @Test fun `report webhook only accepts https and sends title, message and date as json`() {
        assertTrue(ReportSender.validUrl("https://ha.example.org/api/webhook/abc"))
        listOf("http://ha.example.org/x", "ha.example.org", "", "ftp://x.de/y").forEach { assertTrue(it, !ReportSender.validUrl(it)) }

        val sent = mutableListOf<Pair<String, String>>()
        val original = ReportSender.post
        try {
            ReportSender.post = { url, json -> sent += url to json }
            val state = AppState(
                profile = de.lernfuchs.app.data.Profile("Julian", onboarded = true),
                settings = Settings(reportWebhook = " https://ha.example.org/api/webhook/abc "),
            )
            assertNull(ReportSender.send(state, monday))
            assertEquals("https://ha.example.org/api/webhook/abc", sent.single().first)
            val json = AppJson.parseToJsonElement(sent.single().second) as kotlinx.serialization.json.JsonObject
            assertEquals("\"Lernfuchs – Tagesbericht Julian\"", json["title"].toString())
            assertTrue(json["message"].toString(), "Heute wurde noch nicht gelernt." in json["message"].toString())
            assertEquals("\"2026-11-30\"", json["date"].toString())

            // Unsichere Adresse: nichts wird gesendet. Fehler beim Senden: verständliche Meldung statt Absturz.
            assertTrue(ReportSender.send(state.copy(settings = Settings(reportWebhook = "http://x.de")), monday)!!.contains("https"))
            assertEquals(1, sent.size)
            ReportSender.post = { _, _ -> throw IllegalStateException("Antwort 404") }
            assertTrue(ReportSender.send(state, monday)!!.contains("Antwort 404"))
        } finally {
            ReportSender.post = original
        }
    }

    @Test fun `pin hash is stable and differs per pin`() {
        assertEquals(Logic.hashPin("1234"), Logic.hashPin("1234"))
        assertTrue(Logic.hashPin("1234") != Logic.hashPin("1235"))
    }
}
