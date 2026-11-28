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

/** Bereich „Projekte“: anlegen, Notizen, Dokumente erzeugen, löschen – mit KI-Attrappe. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectFlowTest {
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

    @Before fun freshState() {
        app.tutor = fake
        app.today = { monday }
        app.store.update { AppState(profile = Profile("Julian", "Gymnasium", 7, onboarded = true)) }
        rule.waitForIdle()
    }

    private val project get() = app.store.state.value.projects.single()

    /** Startbildschirm → Projekte → neues Projekt „Referat Vulkane“ in Erdkunde; endet auf der Projektseite. */
    private fun createProject() {
        rule.onNodeWithText("🗂️ Projekte").performScrollTo().performClick()
        rule.onNodeWithText("Noch kein Projekt").assertIsDisplayed()
        rule.onNodeWithText("➕ Neues Projekt").performClick()
        rule.onNodeWithTag("projectTitle").performTextInput("Referat Vulkane")
        rule.onNodeWithText("Erdkunde").performScrollTo().performClick()
        rule.onNodeWithText("Anlegen").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun `project is created, gets notes and a presentation that is stored and shown`() {
        createProject()
        rule.onNodeWithText("Referat Vulkane").assertIsDisplayed()
        rule.onNodeWithText("Erdkunde · angelegt am 30.11.2026").assertIsDisplayed()
        assertEquals("Referat Vulkane", project.title)
        assertEquals("Erdkunde", project.subject)
        assertEquals("2026-11-30", project.created)

        rule.onNodeWithTag("projectNotes").performTextInput("Magma steigt auf")
        // Tippen allein schreibt noch nicht in die Datei – erst „Speichern“.
        assertEquals("", project.notes)
        rule.onNodeWithText("Speichern").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("Magma steigt auf", project.notes)

        fake.canned["Folien-Gliederung"] = "Folie 1: Aufbau eines Vulkans"
        rule.onNodeWithText("🖥️ Präsentation").performScrollTo().performClick()
        rule.waitForIdle()

        val prompt = fake.prompts.single()
        assertTrue("Referat Vulkane" in prompt)
        assertTrue("Magma steigt auf" in prompt)
        assertTrue("Klasse 7" in prompt)
        val output = project.outputs.single()
        assertEquals("presentation", output.kind)
        assertEquals("Folie 1: Aufbau eines Vulkans", output.text)
        assertEquals("2026-11-30", output.date)
        rule.onNodeWithText("🖥️ Präsentation · 30.11.2026").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Folie 1: Aufbau eines Vulkans").performScrollTo().assertIsDisplayed()

        // Noch einmal erzeugen: neue Fassung, die alte bleibt; die neueste steht vorn.
        fake.canned["Folien-Gliederung"] = "Folie 1: Zweiter Anlauf"
        rule.onNodeWithText("🖥️ Präsentation").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("Folie 1: Zweiter Anlauf", "Folie 1: Aufbau eines Vulkans"), project.outputs.map { it.text })
        rule.onNodeWithText("🖥️ Präsentation · Fassung 2 · 30.11.2026").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Folie 1: Zweiter Anlauf").performScrollTo().assertIsDisplayed()

        // In der Liste steht das Projekt mit Fach, Datum und Anzahl der Dokumente.
        rule.onNodeWithText("←").performClick()
        rule.onNodeWithText("Erdkunde · 30.11.2026 · 2 Dokumente").assertIsDisplayed()
        rule.onNodeWithText("Referat Vulkane").performClick()
        rule.onNodeWithText("Meine Dokumente (2)").performScrollTo().assertIsDisplayed()
    }

    @Test fun `without notes the tutor is not asked but the coach still helps`() {
        createProject()
        rule.onNodeWithText("🖥️ Präsentation").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Erst deine Notizen").assertIsDisplayed()
        assertTrue(fake.prompts.isEmpty())
        assertTrue(project.outputs.isEmpty())
        rule.onNodeWithText("OK").performClick()

        fake.canned["Projekt-Coaching"] = "Meine Fragen an dich: Was genau willst du zeigen?"
        rule.onNodeWithText("Coach: Was fehlt noch?").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("Das Projekt ist noch leer" in fake.prompts.single())
        assertEquals("coach", project.outputs.single().kind)
        rule.onNodeWithText("Meine Fragen an dich: Was genau willst du zeigen?").performScrollTo().assertIsDisplayed()
    }

    @Test fun `unsaved notes are kept when leaving and the project can be deleted after confirmation`() {
        createProject()
        rule.onNodeWithTag("projectNotes").performTextInput("Lava")
        rule.onNodeWithText("←").performClick()
        rule.waitForIdle()
        assertEquals("Lava", project.notes)

        rule.onNodeWithText("Referat Vulkane").performClick()
        rule.onNodeWithText("🗑️ Projekt löschen").performScrollTo().performClick()
        rule.onNodeWithText("Projekt löschen?").assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(1, app.store.state.value.projects.size)

        rule.onNodeWithText("🗑️ Projekt löschen").performScrollTo().performClick()
        rule.onNodeWithText("Ja, löschen").performClick()
        rule.waitForIdle()
        assertTrue(app.store.state.value.projects.isEmpty())
        rule.onNodeWithText("Noch kein Projekt").assertIsDisplayed()
    }
}
