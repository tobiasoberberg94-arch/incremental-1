package de.lernfuchs.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import de.lernfuchs.app.ai.Tutor
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CurriculumFetch
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.DeserializationStrategy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/** Lehrplan-Import durch die echte Oberfläche, mit KI-Attrappe und ausgetauschtem Abruf (kein Netz). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CurriculumFlowTest {
    private val fake = FakeTutor()

    /** Die bei [Tutor.ask] mitgeschickten PDFs (null = Anfrage ohne Dokument). */
    private val sentPdfs = mutableListOf<ByteArray?>()

    /** Attrappe, die zusätzlich festhält, welches PDF an die KI ging. */
    private val tutor = object : Tutor by fake {
        override suspend fun <T> ask(
            profile: Profile,
            prompt: String,
            schema: Map<String, Any>,
            serializer: DeserializationStrategy<T>,
            images: List<ByteArray>,
            pdf: ByteArray?,
        ): T {
            sentPdfs += pdf
            return fake.ask(profile, prompt, schema, serializer, images, pdf)
        }
    }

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
    private val pdfUrl = "https://bildung.example/kc/mathematik.pdf"
    private val pdfBytes = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n".toByteArray()
    private val originalFetch = CurriculumFetch.fetch
    private val originalIo = CurriculumFetch.io
    private val requested = mutableListOf<String>()

    // Schlüssel der Attrappe: Wörter, die nur im jeweiligen Prompt vorkommen.
    private val documentKey = "angehängten PDF"
    private val suggestionKey = "typische Lehrplanthemen"

    @Before fun freshState() {
        app.tutor = tutor
        app.today = { monday }
        // Ohne Hintergrund-Thread: der Import ist fertig, sobald der Klick verarbeitet ist.
        CurriculumFetch.io = Dispatchers.Unconfined
        CurriculumFetch.fetch = { address ->
            requested += address
            pdfBytes
        }
        app.store.update { AppState() }
        rule.waitForIdle()
    }

    @After fun restore() {
        CurriculumFetch.fetch = originalFetch
        CurriculumFetch.io = originalIo
    }

    /** Einrichtung, dann über die Eltern-PIN in den Lehrplan-Editor (wie in AppFlowTest). */
    private fun openCurriculum() {
        rule.onNodeWithTag("name").performTextInput("Julian")
        rule.onNodeWithText("Los geht's").performClick()
        rule.waitForIdle()
        app.store.update { it.copy(settings = it.settings.copy(parentPinHash = Logic.hashPin("2468"))) }
        rule.onNodeWithText("👪 Eltern").performScrollTo().performClick()
        rule.onNodeWithTag("pin").performTextInput("2468")
        rule.onNodeWithText("Öffnen").performClick()
        rule.onNodeWithText("📖 Lehrplan hinterlegen (0 Fächer)").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun `suggestion lands in the field, is marked as a suggestion and is stored only after saving`() {
        fake.canned[suggestionKey] = """{"found":true,"topics":["Bruchrechnung","- Zuordnungen","bruchrechnung",""],"note":"In manchen Bundesländern kommt Prozentrechnung dazu."}"""
        openCurriculum()
        rule.onNodeWithText("✨ Vorschlag vom Lernfuchs").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("curriculum").assertTextContains("• Bruchrechnung\n• Zuordnungen")
        rule.onNodeWithText("Vorschlag der KI – bitte mit dem Lehrplan der Schule abgleichen", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("In manchen Bundesländern kommt Prozentrechnung dazu.", substring = true).performScrollTo().assertIsDisplayed()
        // Ohne Dokument gefragt, mit Fach, Klasse und Schulform; ohne gewähltes Bundesland allgemein.
        assertEquals(listOf<ByteArray?>(null), sentPdfs)
        val prompt = fake.prompts.single()
        listOf("Fach Mathematik", "Klasse 7", "Schulform Gymnasium", "Deutschland allgemein").forEach { assertTrue("fehlt: $it", it in prompt) }
        // Noch nichts gespeichert – erst der Knopf „Speichern“ übernimmt den Text (ohne den Vorschlags-Hinweis).
        assertNull(app.store.state.value.curriculum["Mathematik"])
        rule.onNodeWithText("Speichern").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("• Bruchrechnung\n• Zuordnungen", app.store.state.value.curriculum["Mathematik"])
    }

    @Test fun `pdf from an address is fetched, sent to the tutor and fills the field`() {
        fake.canned[documentKey] = """{"found":true,"topics":["Rationale Zahlen","Terme und Gleichungen"],"note":"Abschnitt für den Doppeljahrgang 7/8 verwendet."}"""
        openCurriculum()
        rule.onNodeWithTag("curriculumurl").performScrollTo().performTextInput(pdfUrl)
        rule.onNodeWithText("🔗 Von Adresse laden").performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(listOf(pdfUrl), requested)
        assertEquals(1, sentPdfs.size)
        assertTrue(pdfBytes.contentEquals(sentPdfs.single()))
        assertTrue("Fach Mathematik in Klasse 7 der Schulform Gymnasium" in fake.prompts.single())
        rule.onNodeWithTag("curriculum").assertTextContains("• Rationale Zahlen\n• Terme und Gleichungen")
        rule.onNodeWithText("Abschnitt für den Doppeljahrgang 7/8 verwendet.", substring = true).performScrollTo().assertIsDisplayed()
        // Ein Dokument ist kein „Vorschlag der KI“.
        assertEquals(0, rule.onAllNodesWithText("Vorschlag der KI", substring = true).fetchSemanticsNodes().size)
        assertTrue(app.store.state.value.curriculum.isEmpty())
    }

    @Test fun `document that does not fit shows the note and leaves the field alone`() {
        fake.canned[documentKey] = """{"found":false,"topics":[],"note":"Das Dokument ist der Lehrplan für Englisch, nicht für Mathematik."}"""
        openCurriculum()
        rule.onNodeWithTag("curriculum").performTextInput("Eigene Notiz")
        rule.onNodeWithTag("curriculumurl").performScrollTo().performTextInput(pdfUrl)
        rule.onNodeWithText("🔗 Von Adresse laden").performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(listOf(pdfUrl), requested)
        rule.onNodeWithText("Das Dokument ist der Lehrplan für Englisch, nicht für Mathematik.", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("curriculum").assertTextContains("Eigene Notiz")
        assertTrue(app.store.state.value.curriculum.isEmpty())
    }

    @Test fun `http address is rejected without fetching anything`() {
        fake.canned[documentKey] = """{"found":true,"topics":["Sollte nie ankommen"],"note":""}"""
        openCurriculum()
        rule.onNodeWithTag("curriculumurl").performScrollTo().performTextInput("http://bildung.example/kc/mathematik.pdf")
        rule.onNodeWithText("🔗 Von Adresse laden").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Unverschlüsselte Adressen (http://) sind nicht erlaubt – bitte die https-Adresse verwenden.").performScrollTo().assertIsDisplayed()
        assertTrue(requested.isEmpty())
        assertTrue(fake.prompts.isEmpty() && sentPdfs.isEmpty())
    }
}
