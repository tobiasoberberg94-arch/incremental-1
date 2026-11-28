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
import androidx.lifecycle.ViewModelProvider
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.Profile
import de.lernfuchs.app.data.VocabResult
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

/** Mündliches Abfragen und Vokabeltest in der echten Oberfläche, mit KI-Attrappe. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceFlowTest {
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

    private fun card(id: String, front: String, back: String, subject: String = "Englisch", lapses: Int = 0) =
        Card(id, subject, front, back, box = 1, due = monday.toString(), reps = 1, lapses = lapses)

    private val vocab = listOf(
        card("v1", "house", "das Haus"),
        card("v2", "bridge", "die Brücke"),
        card("v3", "butterfly", "der Schmetterling"),
        card("v4", "dog", "der Hund"),
    )

    private fun start(cards: List<Card>) {
        app.store.update { AppState(profile = Profile(childName = "Julian", onboarded = true), cards = cards) }
        rule.waitForIdle()
    }

    private fun vm(block: (AppVm) -> Unit) {
        rule.activityRule.scenario.onActivity { activity -> block(ViewModelProvider(activity)[AppVm::class.java]) }
        rule.waitForIdle()
    }

    @Before fun freshState() {
        app.tutor = fake
        app.today = { monday }
        start(emptyList())
    }

    @Test fun `voice quiz grades one answer locally and one with the tutor`() {
        start(
            listOf(
                card("sky", "Warum ist der Himmel blau?", "Weil blaues Licht in der Luft am stärksten gestreut wird.", "Physik"),
                // Die schwächere Karte (zwei Fehler) kommt zuerst dran.
                card("statue", "statue", "die Statue", lapses = 2),
            ),
        )
        fake.canned["Himmel"] = """{"correct":true,"feedback":"Genau, das hast du gut erklärt!"}"""

        rule.onNodeWithText("🎤 Abfragen").performScrollTo().performClick()
        rule.onNodeWithText("Alle").assertIsDisplayed()
        rule.onNodeWithText("Physik").assertIsDisplayed()
        rule.onNodeWithText("Abfragen starten").performClick()

        rule.onNodeWithText("Frage 1 von 2 · Englisch").assertIsDisplayed()
        rule.onNodeWithText("statue").assertIsDisplayed()
        rule.onNodeWithTag("answer").performTextInput("Statue")
        rule.onNodeWithText("Prüfen").performClick()
        rule.onNodeWithText("✅ Richtig!").assertIsDisplayed()
        assertTrue("Lokal richtige Antworten brauchen keine KI", fake.prompts.isEmpty())
        rule.onNodeWithText("Weiter").performClick()

        rule.onNodeWithText("Warum ist der Himmel blau?").assertIsDisplayed()
        rule.onNodeWithTag("answer").performTextInput("Das blaue Licht wird mehr gestreut als das rote")
        rule.onNodeWithText("Prüfen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("✅ Richtig!").assertIsDisplayed()
        rule.onNodeWithText("🦊 Genau, das hast du gut erklärt!").assertIsDisplayed()
        val prompt = fake.prompts.single()
        assertTrue(prompt, "Frage: Warum ist der Himmel blau?" in prompt)
        assertTrue(prompt, "Musterlösung: Weil blaues Licht in der Luft am stärksten gestreut wird." in prompt)
        assertTrue(prompt, "Antwort des Kindes: Das blaue Licht wird mehr gestreut als das rote" in prompt)
        rule.onNodeWithText("Fertig").performClick()

        rule.onNodeWithText("2 von 2 gewusst").assertIsDisplayed()
        val state = app.store.state.value
        assertEquals(listOf("statue", "sky"), state.reviews.map { it.cardId })
        assertTrue(state.reviews.all { it.correct })
        assertEquals(2, state.cards.first { it.id == "statue" }.box)
        rule.onNodeWithText("Zurück zur Übersicht").performClick()
        rule.onNodeWithText("Hallo Julian! 🦊").assertIsDisplayed()
    }

    @Test fun `voice quiz falls back to self assessment when the tutor is unreachable`() {
        start(listOf(card("bridge", "bridge", "die Brücke")))
        fake.fail = true

        rule.onNodeWithText("🎤 Abfragen").performScrollTo().performClick()
        rule.onNodeWithText("Abfragen starten").performClick()
        rule.onNodeWithTag("answer").performTextInput("der Übergang")
        rule.onNodeWithText("Prüfen").performClick()
        rule.waitForIdle()

        // Kein globaler Fehlerdialog – stattdessen Musterlösung und Selbsteinschätzung.
        rule.onAllNodesWithText("Hoppla").assertCountEquals(0)
        rule.onNodeWithText("die Brücke").assertIsDisplayed()
        rule.onNodeWithText("Gewusst").assertIsDisplayed()
        assertTrue(app.store.state.value.reviews.isEmpty())
        rule.onNodeWithText("Nicht gewusst").performClick()

        val state = app.store.state.value
        assertEquals(false, state.reviews.single().correct)
        assertEquals(1, state.cards.single().lapses)
        rule.onNodeWithText("Fertig").performClick()
        rule.onNodeWithText("0 von 1 gewusst").assertIsDisplayed()
    }

    @Test fun `voice quiz shows a hint when there are no cards`() {
        rule.onNodeWithText("🎤 Abfragen").performScrollTo().performClick()
        rule.onNodeWithText("Noch keine Karten zum Abfragen – fotografiere zuerst eine Seite, dann kann der Lernfuchs dich abfragen.").assertIsDisplayed()
        rule.onAllNodesWithText("Abfragen starten").assertCountEquals(0)
    }

    /** Die Reihenfolge im Test ist zufällig: liest von der Seite ab, welche Karte an Stelle [i] steht. */
    private fun cardAt(i: Int): Card =
        vocab.first { rule.onAllNodesWithText("${i + 1}. ${it.front}").fetchSemanticsNodes().isNotEmpty() }

    @Test fun `vocab test is graded locally and stored`() {
        start(vocab + card("l1", "amicus", "der Freund", "Latein"))
        rule.onNodeWithText("📝 Vokabeltest").performScrollTo().performClick()
        // Latein hat nur eine Karte und steht deshalb nicht zur Wahl.
        rule.onNodeWithText("Englisch").assertIsDisplayed()
        rule.onAllNodesWithText("Latein").assertCountEquals(0)
        rule.onNodeWithText("Test starten").performClick()

        val answers = mapOf("v1" to "Haus", "v2" to "die brücke", "v3" to "Schmeterling", "v4" to "Katze")
        repeat(4) { i -> rule.onNodeWithTag("vocab$i").performScrollTo().performTextInput(answers.getValue(cardAt(i).id)) }
        rule.onNodeWithText("Abgeben").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Note 3").assertIsDisplayed()
        rule.onNodeWithText("3 von 4 richtig").assertIsDisplayed()
        rule.onNodeWithText("✅ house").assertIsDisplayed()
        rule.onNodeWithText("✅ butterfly").assertIsDisplayed()
        rule.onNodeWithText("Fast richtig – so schreibt man es: der Schmetterling").assertIsDisplayed()
        rule.onNodeWithText("❌ dog").assertIsDisplayed()
        rule.onNodeWithText("Deine Antwort: Katze").assertIsDisplayed()
        rule.onNodeWithText("Richtig: der Hund").assertIsDisplayed()

        val state = app.store.state.value
        assertEquals(listOf(VocabResult(monday.toString(), "Englisch", 3, 4)), state.vocabResults)
        assertEquals(4, state.reviews.size)
        assertEquals(listOf("v4"), state.reviews.filterNot { it.correct }.map { it.cardId })
        assertEquals(1, state.cards.first { it.id == "v4" }.lapses)
        assertEquals(2, state.cards.first { it.id == "v1" }.box)
        assertTrue("Der Vokabeltest braucht keine KI", fake.prompts.isEmpty())

        rule.onNodeWithText("Zurück zur Übersicht").performScrollTo().performClick()
        rule.onNodeWithText("Hallo Julian! 🦊").assertIsDisplayed()
    }

    @Test fun `trial mode stores neither reviews nor vocab results`() {
        start(vocab)
        vm { it.trialMode = true }

        rule.onNodeWithText("🎤 Abfragen").performScrollTo().performClick()
        rule.onNodeWithText("Abfragen starten").performClick()
        rule.onNodeWithText("Weiß ich nicht").performClick()
        rule.onNodeWithText("❌ Leider nicht richtig").assertIsDisplayed()
        rule.onNodeWithText("Weiter").performClick()
        rule.onNodeWithText("Frage 2 von 4 · Englisch").assertIsDisplayed()
        vm { it.home() }

        rule.onNodeWithText("📝 Vokabeltest").performScrollTo().performClick()
        rule.onNodeWithText("Test starten").performClick()
        rule.onNodeWithTag("vocab0").performTextInput(cardAt(0).back)
        rule.onNodeWithText("Abgeben").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Note 6").assertIsDisplayed()
        rule.onNodeWithText("1 von 4 richtig").assertIsDisplayed()

        val state = app.store.state.value
        assertTrue(state.reviews.isEmpty())
        assertTrue(state.vocabResults.isEmpty())
        assertEquals(vocab, state.cards)
    }
}
