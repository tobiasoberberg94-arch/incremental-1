package de.lernfuchs.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.Profile
import de.lernfuchs.app.data.TimetableLogic
import de.lernfuchs.app.ui.TimetablePhotos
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

/** Stundenplan per Foto mit KI-Attrappe: Vorschau, Übernehmen, Verwerfen, Fehlerfall. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimetableFlowTest {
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
    private val timetable get() = app.store.state.value.timetable
    private val before = mapOf(1 to listOf("Sport"), 3 to listOf("Kunst", "Musik"))

    private val answer = """
        {"days": [
          {"day": "Montag", "subjects": ["Mathe", "Deutsch", "Mathematik", "Klassenrat", "Pause"]},
          {"day": "Di", "subjects": ["E", "Bio"]},
          {"day": "Mittwoch", "subjects": []},
          {"day": "Samstag", "subjects": ["Sport"]}
        ], "note": "Der Freitag ist abgeschnitten."}
    """.trimIndent()

    @Before fun freshState() {
        TimetablePhotos.pages.clear()
        app.tutor = fake
        app.today = { LocalDate.of(2026, 11, 30) }
        app.store.update { AppState(profile = Profile(childName = "Julian", onboarded = true), timetable = before) }
        app.store.update { it.copy(settings = it.settings.copy(parentPinHash = Logic.hashPin("2468"))) }
        rule.waitForIdle()
    }

    @After fun cleanUp() {
        TimetablePhotos.pages.clear()
    }

    private fun openTimetable() {
        rule.onNodeWithText("👪 Eltern").performScrollTo().performClick()
        rule.onNodeWithTag("pin").performTextInput("2468")
        rule.onNodeWithText("Öffnen").performClick()
        rule.onNodeWithText("🗓️ Stundenplan bearbeiten").performScrollTo().performClick()
        rule.waitForIdle()
    }

    /** Legt ohne Kamera ein „fotografiertes“ Blatt ein und lässt es einlesen. */
    private fun scanPhoto() {
        rule.onNodeWithText("📷 Foto machen").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("🖼️ Aus Galerie").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Stundenplan einlesen").assertCountEquals(0)
        rule.runOnUiThread { TimetablePhotos.pages.add(byteArrayOf(1, 2, 3)) }
        rule.waitForIdle()
        rule.onNodeWithText("1 Foto bereit").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Stundenplan einlesen").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun `scanned timetable is previewed and stored only after confirming`() {
        fake.canned[TimetableLogic.PROMPT_KEY] = answer
        openTimetable()
        scanPhoto()

        assertTrue(TimetableLogic.PROMPT_KEY in fake.prompts.single())
        assertTrue(TimetablePhotos.pages.isEmpty())
        rule.onAllNodesWithText("Hoppla").assertCountEquals(0)
        rule.onNodeWithText("Montag: Mathematik, Deutsch").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Dienstag: Englisch, Biologie").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Nichts erkannt für: Mittwoch, Donnerstag, Freitag – diese Tage bleiben, wie sie sind.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Nicht zugeordnet: Klassenrat").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Hinweis: Der Freitag ist abgeschnitten.").performScrollTo().assertIsDisplayed()
        // Die Vorschau allein ändert nichts.
        assertEquals(before, timetable)

        rule.onNodeWithText("Übernehmen").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(
            mapOf(1 to listOf("Mathematik", "Deutsch"), 2 to listOf("Englisch", "Biologie"), 3 to listOf("Kunst", "Musik")),
            timetable,
        )
        rule.onAllNodesWithText("Übernehmen").assertCountEquals(0)
        rule.onAllNodesWithText("Montag: Mathematik, Deutsch").assertCountEquals(0)
        rule.onNodeWithText("✅ Stundenplan übernommen (2 Tage). Unten kannst du nachbessern.").performScrollTo().assertIsDisplayed()
    }

    @Test fun `discarding the preview leaves the timetable untouched`() {
        fake.canned[TimetableLogic.PROMPT_KEY] = answer
        openTimetable()
        scanPhoto()
        rule.onNodeWithText("Montag: Mathematik, Deutsch").performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("Verwerfen").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(before, timetable)
        rule.onAllNodesWithText("Übernehmen").assertCountEquals(0)
        rule.onAllNodesWithText("Montag: Mathematik, Deutsch").assertCountEquals(0)
        rule.onAllNodesWithText("Stundenplan einlesen").assertCountEquals(0)
    }

    @Test fun `unreadable photo offers nothing to take over`() {
        fake.canned[TimetableLogic.PROMPT_KEY] = """{"days": [{"day": "Montag", "subjects": []}], "note": "Das Foto ist zu unscharf."}"""
        openTimetable()
        scanPhoto()

        rule.onNodeWithText("Daraus konnte ich keinen Stundenplan lesen. Versuch es mit einem schärferen Foto bei gutem Licht.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Hinweis: Das Foto ist zu unscharf.").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Übernehmen").assertCountEquals(0)
        assertEquals(before, timetable)
    }

    @Test fun `tutor failure shows the error and keeps photo and timetable`() {
        fake.fail = true
        openTimetable()
        scanPhoto()

        rule.onNodeWithText("Keine Verbindung zur KI. Ist das Internet an?").assertIsDisplayed()
        rule.onAllNodesWithText("Übernehmen").assertCountEquals(0)
        assertEquals(1, TimetablePhotos.pages.size)
        assertEquals(before, timetable)
    }
}
