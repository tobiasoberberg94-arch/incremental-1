package de.lernfuchs.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import de.lernfuchs.app.ai.CardDraft
import de.lernfuchs.app.ai.ChatMsg
import de.lernfuchs.app.ai.ExamDraft
import de.lernfuchs.app.ai.Grading
import de.lernfuchs.app.ai.PageResult
import de.lernfuchs.app.ai.QuizDraft
import de.lernfuchs.app.ai.TaskDraft
import de.lernfuchs.app.ai.TaskGrade
import de.lernfuchs.app.ai.Tutor
import de.lernfuchs.app.ai.TutorException
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.QuizQuestion
import de.lernfuchs.app.data.Exam
import de.lernfuchs.app.data.MockExam
import de.lernfuchs.app.data.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Klickt sich mit einer KI-Attrappe durch die echte Oberfläche. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppFlowTest {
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

    /** Die App-Instanz, an der die laufende Oberfläche hängt. */
    private val app get() = rule.activity.application as LernApp
    private val monday = LocalDate.of(2026, 11, 30)
    @Before fun freshState() {
        app.tutor = fake
        app.today = { monday }
        app.store.update { AppState() }
        rule.waitForIdle()
    }

    private fun onboard() {
        rule.onNodeWithTag("name").performTextInput("Julian")
        rule.onNodeWithText("Los geht's").performClick()
    }

    @Test fun `onboarding leads to the dashboard with todays subjects and exam`() {
        rule.onNodeWithText("Hallo, ich bin der Lernfuchs!").assertIsDisplayed()
        onboard()
        app.store.update {
            it.copy(
                timetable = mapOf(1 to listOf("Biologie", "Mathematik", "Englisch")),
                exams = listOf(Exam("x", "Mathematik", "2026-12-04")),
            )
        }
        rule.onNodeWithText("Hallo Julian! 🦊").assertIsDisplayed()
        rule.onNodeWithText("Gymnasium · Klasse 7 · 2026/27").assertIsDisplayed()
        rule.onNodeWithText("Biologie").assertIsDisplayed()
        rule.onNodeWithText("📋  Probe-Klassenarbeit Mathematik").assertIsDisplayed()
        rule.onNodeWithText("Echte Arbeit: 04.12. (in 4 Tagen) – jetzt ist der beste Zeitpunkt für die Generalprobe.").assertIsDisplayed()
    }

    @Test fun `photographed pages become cards and a quiz that can be practised`() {
        onboard()
        app.store.update { it.copy(timetable = mapOf(1 to listOf("Englisch"))) }
        rule.onNodeWithText("Seiten fotografieren und Lernfuchs geben").performClick()
        // Die Kamera gibt es im Test nicht – eine „fotografierte“ Seite direkt einlegen.
        rule.activityRule.scenario.onActivity { activity ->
            androidx.lifecycle.ViewModelProvider(activity)[AppVm::class.java].pendingPages.add(ByteArray(8))
        }
        rule.onNodeWithText("Lernfuchs füttern (1 Seite)").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Sights of London").assertIsDisplayed()
        val state = app.store.state.value
        assertEquals(2, state.cards.size)
        assertEquals(1, state.quiz.size)
        assertEquals("Englisch", state.materials.single().subject)

        rule.onNodeWithText("Gleich üben").performScrollTo().performClick()
        rule.onNodeWithText("statue").assertIsDisplayed()
        rule.onNodeWithText("Antwort zeigen").performClick()
        rule.onNodeWithText("die Statue").assertIsDisplayed()
        rule.onNodeWithText("Nicht gewusst").performClick()
        rule.onNodeWithText("bridge").assertIsDisplayed()
        rule.onNodeWithText("Antwort zeigen").performClick()
        rule.onNodeWithText("Gewusst").performClick()
        // Die falsch beantwortete Karte kommt in derselben Runde noch einmal.
        rule.onNodeWithText("statue").assertIsDisplayed()
        rule.onNodeWithText("Antwort zeigen").performClick()
        rule.onNodeWithText("Gewusst").performClick()
        rule.onNodeWithText("Geschafft!").assertIsDisplayed()

        val after = app.store.state.value
        assertEquals(3, after.reviews.size)
        assertEquals(1, after.cards.first { it.front == "statue" }.lapses)
        rule.onNodeWithText("Zurück zur Übersicht").performClick()
        rule.onNodeWithText("0 Karten zum Wiederholen · 0 neue · heute schon 2 geschafft").assertIsDisplayed()

        // Quiz des Tages falsch beantworten → richtige Lösung und Erklärung erscheinen.
        rule.onNodeWithText("Statur").performScrollTo().performClick()
        rule.onNodeWithText("❌ Richtig war: Statue").assertIsDisplayed()
        rule.onNodeWithText("„statue“ heißt „Statue“.").assertIsDisplayed()
        assertEquals(false, app.store.state.value.quizAnswers.single().correct)
    }

    @Test fun `mock exam is created, answered, graded and capped at max points`() {
        onboard()
        app.store.update { it.copy(exams = listOf(Exam("x", "Mathematik", "2026-12-04", "Bruchrechnung"))) }
        rule.onNodeWithText("Probearbeit schreiben (45 Min.)").performClick()
        rule.onNodeWithText("Themen laut Lehrkraft: Bruchrechnung").assertIsDisplayed()

        fake.fail = true
        rule.onNodeWithText("Probearbeit starten").performClick()
        rule.onNodeWithText("Keine Verbindung zur KI. Ist das Internet an?").assertIsDisplayed()
        rule.onNodeWithText("OK").performClick()
        assertTrue(app.store.state.value.mockExams.isEmpty())

        fake.fail = false
        rule.onNodeWithText("Probearbeit starten").performClick()
        rule.onNodeWithText("Berechne 1/2 + 1/4.").assertIsDisplayed()
        rule.onAllNodesWithText("Deine Antwort")[0].performTextInput("3/4")
        rule.onNodeWithText("Abgeben").performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(listOf("3/4", ""), fake.gradedAnswers)
        val exam = app.store.state.value.mockExams.single()
        assertTrue(exam.finished)
        assertEquals(10.0, exam.points, 0.0) // 99 Punkte der KI werden auf die 6 möglichen begrenzt
        assertEquals(1, exam.grade)
        rule.onNodeWithText("Note 1").assertIsDisplayed()
        rule.onNodeWithText("10 von 10 Punkten").assertIsDisplayed()
        rule.onNodeWithText("🦊 Stimmt!").assertIsDisplayed()
    }

    @Test fun `parent area is locked behind a pin and shows progress`() {
        onboard()
        rule.onNodeWithText("👪 Eltern").performScrollTo().performClick()
        rule.onNodeWithText("Eltern-PIN festlegen").assertIsDisplayed()
        rule.onNodeWithTag("pin").performTextInput("2468")
        rule.onNodeWithText("PIN speichern").performClick()
        rule.onNodeWithText("Lernstand von Julian").assertIsDisplayed()
        assertTrue(app.store.state.value.settings.parentPinHash.isNotEmpty())

        // Neu gestartete App: falsche PIN wird abgewiesen, richtige öffnet.
        rule.activityRule.scenario.onActivity { activity ->
            androidx.lifecycle.ViewModelProvider(activity)[AppVm::class.java].parentUnlocked = false
        }
        rule.onNodeWithText("Eltern-PIN eingeben").assertIsDisplayed()
        rule.onNodeWithTag("pin").performTextInput("1111")
        rule.onNodeWithText("Öffnen").performClick()
        rule.onNodeWithText("Die PIN stimmt nicht.").assertIsDisplayed()
    }

    @Test fun `trial mode keeps practice and quiz out of the childs progress`() {
        onboard()
        app.store.update {
            it.copy(
                cards = listOf(Card("c", "Englisch", "bridge", "die Brücke", due = monday.toString())),
                quiz = listOf(QuizQuestion("q", "Englisch", "Was heißt „bridge“?", listOf("Brücke", "Braut"), 0, "bridge = Brücke")),
            )
        }
        rule.activityRule.scenario.onActivity { activity ->
            androidx.lifecycle.ViewModelProvider(activity)[AppVm::class.java].trialMode = true
        }
        rule.onNodeWithText("Als Elternteil kannst du den Lernfuchs ausprobieren – das zählt nicht zu Julians Lernstand.").assertIsDisplayed()
        rule.onNodeWithText("Braut").performScrollTo().performClick()
        rule.onNodeWithText("❌ Richtig war: Brücke").assertIsDisplayed()
        rule.onNodeWithText("Los geht's (1)").performScrollTo().performClick()
        rule.onNodeWithText("Antwort zeigen").performClick()
        rule.onNodeWithText("Gewusst").performClick()
        rule.onNodeWithText("Geschafft!").assertIsDisplayed()
        val state = app.store.state.value
        assertTrue(state.reviews.isEmpty() && state.quizAnswers.isEmpty())
        assertEquals(0, state.cards.single().reps)
    }

    @Test fun `parents can store curriculum topics that feed mock exams and read the daily report`() {
        onboard()
        app.store.update { it.copy(settings = it.settings.copy(parentPinHash = de.lernfuchs.app.data.Logic.hashPin("2468"))) }
        rule.onNodeWithText("👪 Eltern").performScrollTo().performClick()
        rule.onNodeWithTag("pin").performTextInput("2468")
        rule.onNodeWithText("Öffnen").performClick()
        rule.onNodeWithText("📖 Lehrplan hinterlegen (0 Fächer)").performScrollTo().performClick()
        rule.onNodeWithTag("curriculum").performTextInput("Bruchrechnung, Zuordnungen")
        rule.onNodeWithText("Speichern").performClick()
        assertEquals("Bruchrechnung, Zuordnungen", app.store.state.value.curriculum["Mathematik"])
        assertTrue("Lehrplan dieses Schuljahres: Bruchrechnung, Zuordnungen" in de.lernfuchs.app.ui.examTopics(app.store.state.value, "Mathematik", monday))

        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("📨 Tagesbericht ansehen und teilen").performScrollTo().performClick()
        rule.onNodeWithText("Tagesbericht für Julian – Montag, 30.11.\nHeute wurde noch nicht gelernt.").assertIsDisplayed()
    }

    @Test fun `chat shows the tutors reply`() {
        onboard()
        rule.onNodeWithText("💬 Fragen").performScrollTo().performClick()
        rule.onNodeWithText("Deine Frage").performTextInput("Erklär mir das Simple Past")
        rule.onNodeWithText("Fragen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Erklär mir das Simple Past").assertIsDisplayed()
        rule.onNodeWithText("Das Simple Past bildest du mit -ed.").assertIsDisplayed()
    }
}
