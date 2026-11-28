package de.lernfuchs.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CalendarException
import de.lernfuchs.app.data.CalendarSync
import de.lernfuchs.app.data.Exam
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Kalender-Import durch die echte Oberfläche, mit ausgetauschtem Abruf (kein Netz). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarFlowTest {
    private val fake = FakeTutor()

    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    /** Hängt bei einem Fehlschlag den sichtbaren UI-Baum an die Fehlermeldung an. */
    @get:Rule(order = 2) val dumpOnFailure = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (e: Throwable) {
                    val tree = runCatching { rule.onAllNodes(isRoot()).printToString(maxDepth = 30) }.getOrElse { "(kein UI-Baum: $it)" }
                    throw AssertionError("${e.message}\nUI-Baum:\n$tree", e)
                }
            }
        }
    }

    private val app get() = rule.activity.application as LernApp
    private val monday = LocalDate.of(2026, 11, 30)
    private val url = "https://iserv.example/cal.ics?key=abc"
    private val originalFetch = CalendarSync.fetch
    private val originalIo = CalendarSync.io
    private val requested = mutableListOf<String>()
    private var offline = false

    // Zeiten ohne Zeitzone („lokal“), damit der Test in jeder Zeitzone dasselbe anzeigt.
    private val ics = listOf(
        "BEGIN:VCALENDAR", "VERSION:2.0",
        "BEGIN:VEVENT", "UID:training", "SUMMARY:Fußballtraining", "DTSTART:20261130T160000", "END:VEVENT",
        "BEGIN:VEVENT", "UID:ka-mathe", "SUMMARY:Mathe Klassenarbeit", "DTSTART;VALUE=DATE:20261204", "END:VEVENT",
        "BEGIN:VEVENT", "UID:spaeter", "SUMMARY:Weihnachtsfeier", "DTSTART;VALUE=DATE:20261218", "END:VEVENT",
        "END:VCALENDAR",
    ).joinToString("\r\n")

    @Before fun freshState() {
        app.tutor = fake
        app.today = { monday }
        // Ohne Hintergrund-Thread: der Abgleich ist fertig, sobald der Klick verarbeitet ist.
        CalendarSync.io = Dispatchers.Unconfined
        CalendarSync.fetch = { address ->
            requested += address
            if (offline) throw CalendarException("Keine Verbindung zum Kalender. Ist das Internet an und die Adresse richtig?")
            ics
        }
        app.store.update { AppState() }
        rule.waitForIdle()
    }

    @After fun restore() {
        CalendarSync.fetch = originalFetch
        CalendarSync.io = originalIo
    }

    private fun onboard() {
        rule.onNodeWithTag("name").performTextInput("Julian")
        rule.onNodeWithText("Los geht's").performClick()
        rule.waitForIdle()
    }

    private fun openCalendarSettings() {
        rule.activityRule.scenario.onActivity { a -> androidx.lifecycle.ViewModelProvider(a)[AppVm::class.java].go(Screen.CalendarSettings) }
        rule.waitForIdle()
    }

    @Test fun `calendar address is added, synced, shown on the home screen and the exam is entered`() {
        onboard()
        openCalendarSettings()
        rule.onNodeWithText("Noch keine Adresse eingetragen.").assertIsDisplayed()
        rule.onNodeWithTag("calurl").performTextInput("webcal://iserv.example/cal.ics?key=abc")
        rule.onNodeWithText("Hinzufügen").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf(url), app.store.state.value.settings.calendarUrls)
        rule.onNodeWithText("iserv.example/cal.ics?key=abc").assertIsDisplayed()
        rule.onNodeWithText("Noch nicht abgeglichen · 0 Termine").assertIsDisplayed()

        rule.onNodeWithText("Jetzt abgleichen").performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(listOf(url), requested)
        val state = app.store.state.value
        assertEquals(listOf("Fußballtraining", "Mathe Klassenarbeit", "Weihnachtsfeier"), state.events.map { it.title })
        assertTrue(state.events.all { it.source == url })
        val exam = state.exams.single()
        assertEquals("Mathematik", exam.subject)
        assertEquals("2026-12-04", exam.date)
        assertEquals("Mathe Klassenarbeit", exam.topics)
        assertTrue(state.settings.calendarSyncedAt.isNotEmpty())
        rule.onNodeWithText("1 Klassenarbeit neu eingetragen: Mathematik am 04.12.").assertIsDisplayed()

        // Zurück zum Startbildschirm: Termine der nächsten 7 Tage, die Weihnachtsfeier ist noch zu weit weg.
        rule.onNodeWithText("←").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("📅  Termine").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Heute 16:00  Fußballtraining").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Fr 04.12.  Mathe Klassenarbeit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Fr 18.12.  Weihnachtsfeier").assertDoesNotExist()
        rule.onNodeWithText("📋  Probe-Klassenarbeit Mathematik").performScrollTo().assertIsDisplayed()
    }

    @Test fun `unencrypted addresses are rejected`() {
        onboard()
        openCalendarSettings()
        rule.onNodeWithTag("calurl").performTextInput("http://iserv.example/cal.ics")
        rule.onNodeWithText("Hinzufügen").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Unverschlüsselte Adressen (http://) sind nicht erlaubt – bitte die https-Adresse verwenden.").assertIsDisplayed()
        assertTrue(app.store.state.value.settings.calendarUrls.isEmpty())
        assertTrue(requested.isEmpty())
    }

    @Test fun `a failing calendar shows its error and keeps the old events`() {
        onboard()
        app.store.update { it.copy(settings = it.settings.copy(calendarUrls = listOf(url))) }
        openCalendarSettings()
        rule.onNodeWithText("Jetzt abgleichen").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(3, app.store.state.value.events.size)

        offline = true
        rule.onNodeWithText("Jetzt abgleichen").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("⚠️ Keine Verbindung zum Kalender. Ist das Internet an und die Adresse richtig?").performScrollTo().assertIsDisplayed()
        assertEquals(3, app.store.state.value.events.size)
        assertEquals(1, app.store.state.value.exams.size)

        // Adresse entfernen: ihre Termine verschwinden und mit ihnen die daraus eingetragene, noch bevorstehende
        // Klassenarbeit; eine von Hand eingetragene bleibt.
        app.store.update { it.copy(exams = it.exams + Exam("hand", "Englisch", "2026-12-09")) }
        rule.waitForIdle()
        rule.onNodeWithText("Entfernen").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(app.store.state.value.settings.calendarUrls.isEmpty())
        assertTrue(app.store.state.value.events.isEmpty())
        assertEquals(listOf("hand"), app.store.state.value.exams.map { it.id })
    }

    @Test fun `a running multi-day event is shown once on the home screen`() {
        // Projektwoche von letztem Donnerstag bis Mittwoch (DTEND ist exklusiv), Klassenfahrt ab nächstem Montag.
        val multi = listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0",
            "BEGIN:VEVENT", "UID:projekt", "SUMMARY:Projektwoche", "DTSTART;VALUE=DATE:20261126", "DTEND;VALUE=DATE:20261203", "END:VEVENT",
            "BEGIN:VEVENT", "UID:fahrt", "SUMMARY:Klassenfahrt", "DTSTART;VALUE=DATE:20261207", "DTEND;VALUE=DATE:20261212", "END:VEVENT",
            "BEGIN:VEVENT", "UID:training", "SUMMARY:Fußballtraining", "DTSTART:20261201T160000", "END:VEVENT",
            "END:VCALENDAR",
        ).joinToString("\r\n")
        CalendarSync.fetch = { multi }
        onboard()
        app.store.update { it.copy(settings = it.settings.copy(calendarUrls = listOf(url))) }
        openCalendarSettings()
        rule.onNodeWithText("Jetzt abgleichen").performScrollTo().performClick()
        rule.waitForIdle()
        // Gespeichert wird ein Eintrag je Tag: 7 Tage Projektwoche, 5 Tage Klassenfahrt, 1 Training.
        assertEquals(13, app.store.state.value.events.size)
        assertTrue(app.store.state.value.exams.isEmpty())

        rule.onNodeWithText("←").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("📅  Termine").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Heute bis Mi 02.12.  Projektwoche").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Di 01.12. 16:00  Fußballtraining").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mo 07.12. bis Fr 11.12.  Klassenfahrt").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Di 01.12.  Projektwoche").assertDoesNotExist()
    }

    @Test fun `home shows no calendar card without events`() {
        onboard()
        rule.onNodeWithText("Hallo Julian! 🦊").assertIsDisplayed()
        rule.onNodeWithText("📅  Termine").assertDoesNotExist()
    }
}
