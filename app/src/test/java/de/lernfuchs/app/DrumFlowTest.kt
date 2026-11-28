package de.lernfuchs.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.DrumLogic
import de.lernfuchs.app.data.Profile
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

/** Schlagzeug-Bereich mit KI-Attrappe: Starter-Übungen, neue Übungen (KI und offline), Tempo, Löschen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrumFlowTest {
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
    private val rock = DrumLogic.starters.first { it.id == "starter-achtel" }
    private val patterns get() = app.store.state.value.drumPatterns

    @Before fun freshState() {
        app.tutor = fake
        app.today = { LocalDate.of(2026, 11, 30) }
        app.store.update { AppState(profile = Profile(childName = "Julian", onboarded = true)) }
        rule.waitForIdle()
    }

    private fun openDrums() {
        rule.onNodeWithText("🥁 Schlagzeug").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun `starter patterns are added without the tutor`() {
        fake.fail = true // Starter-Übungen brauchen keine KI
        openDrums()
        rule.onNodeWithText("Noch keine Übungen – fotografiere Noten oder hol dir die Starter-Übungen.").assertIsDisplayed()
        rule.onNodeWithText("Starter-Übungen hinzufügen").performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(DrumLogic.starters, patterns)
        DrumLogic.starters.forEach { rule.onNodeWithText(it.name).performScrollTo().assertIsDisplayed() }
        rule.onNodeWithText("💡 ${rock.tip}").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("▶ Anhören").assertCountEquals(4)
        // Alle da → der Knopf verschwindet, nichts wird doppelt angelegt.
        rule.onAllNodesWithText("Starter-Übungen hinzufügen").assertCountEquals(0)
        rule.onAllNodesWithText("Hoppla").assertCountEquals(0)
    }

    @Test fun `new patterns from the tutor are normalized and stored`() {
        app.store.update { it.copy(drumPatterns = listOf(rock)) }
        fake.canned["3 neue Schlagzeug-Übungen"] = """
            {"explanation": "Neu ist die Bassdrum.", "patterns": [
              {"name": " Doppel-Bass ", "bpm": 300, "hihat": "X.X.|X.X.|X.X.|X.X.", "snare": "----o-------o---", "bass": "xx", "tip": "Langsam anfangen."},
              {"name": "Nur Pausen", "bpm": 80, "hihat": "----------------", "snare": "", "bass": "", "tip": ""},
              {"name": "", "bpm": 10, "hihat": "x---x---x---x---x---x---x---x---", "snare": "----x-------x-------x-------x-x-", "bass": "x-------x-------x-------x-------", "tip": ""}
            ]}
        """.trimIndent()
        openDrums()
        rule.onNodeWithText("✨ Neue Übungen dazu").performScrollTo().performClick()
        rule.waitForIdle()

        assertTrue(fake.prompts.single().contains(rock.hihat))
        assertEquals(listOf("Achtel-Rockbeat", "Doppel-Bass", "Schlagzeug-Übung"), patterns.map { it.name })
        val double = patterns[1]
        assertEquals(200, double.bpm)
        assertEquals("x-x-x-x-x-x-x-x-", double.hihat)
        assertEquals("----x-------x---", double.snare)
        assertEquals("xx--------------", double.bass)
        assertEquals("Langsam anfangen.", double.tip)
        val twoBars = patterns[2]
        assertEquals(40, twoBars.bpm)
        assertEquals(listOf(32, 32, 32), listOf(twoBars.hihat.length, twoBars.snare.length, twoBars.bass.length))

        rule.onNodeWithText("Doppel-Bass").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Tempo 200").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Schlagzeug-Übung").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("✨ 2 neue Übungen zu „Achtel-Rockbeat“.").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Hoppla").assertCountEquals(0)
    }

    @Test fun `offline variations replace the tutor when it is unreachable`() {
        app.store.update { it.copy(drumPatterns = listOf(rock)) }
        fake.fail = true
        openDrums()
        rule.onNodeWithText("✨ Neue Übungen dazu").performScrollTo().performClick()
        rule.waitForIdle()

        // Kein Fehlerdialog, stattdessen die eingebauten Varianten direkt hinter der Vorlage.
        rule.onAllNodesWithText("Hoppla").assertCountEquals(0)
        rule.onAllNodesWithText("Einen Moment …").assertCountEquals(0)
        assertEquals(
            listOf(
                "Achtel-Rockbeat", "Achtel-Rockbeat – Bassdrum-Variante",
                "Achtel-Rockbeat – Hi-Hat in Vierteln", "Achtel-Rockbeat – Snare-Zusatzschlag",
            ),
            patterns.map { it.name },
        )
        assertEquals(DrumLogic.variations(rock).map(DrumLogic::voices), patterns.drop(1).map(DrumLogic::voices))
        rule.onNodeWithText("Der Lernfuchs ist gerade nicht erreichbar – hier sind 3 Offline-Varianten zu „Achtel-Rockbeat“.")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Achtel-Rockbeat – Hi-Hat in Vierteln").performScrollTo().assertIsDisplayed()

        // Noch einmal dieselbe Vorlage: nichts wird doppelt gespeichert.
        rule.onAllNodesWithText("✨ Neue Übungen dazu")[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(4, patterns.size)
        rule.onNodeWithText("Der Lernfuchs ist gerade nicht erreichbar, und die Offline-Varianten zu „Achtel-Rockbeat“ hast du schon.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun `tempo is changed in steps of five and patterns can be deleted`() {
        app.store.update { it.copy(drumPatterns = DrumLogic.starters.take(2)) }
        openDrums()
        rule.onNodeWithText("Tempo 70").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("+5")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("+5")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("−5")[1].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf(80, 75), patterns.map { it.bpm })
        rule.onNodeWithText("Tempo 75").performScrollTo().assertIsDisplayed()

        rule.onAllNodesWithText("Löschen")[0].performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("Achtel-Rockbeat"), patterns.map { it.name })
        rule.onAllNodesWithText("Viertel-Grundbeat").assertCountEquals(0)
        rule.onNodeWithText("Achtel-Rockbeat").performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("Löschen").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(patterns.isEmpty())
        rule.onNodeWithText("Noch keine Übungen – fotografiere Noten oder hol dir die Starter-Übungen.").performScrollTo().assertIsDisplayed()
    }
}
