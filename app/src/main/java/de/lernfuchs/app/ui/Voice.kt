package de.lernfuchs.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.ai.Schema
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.Match
import de.lernfuchs.app.data.Vocab
import de.lernfuchs.app.data.VocabResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.random.Random

private const val ALL = "Alle"

/** Urteil der KI über eine mündliche Antwort. */
@Serializable
data class AnswerVerdict(val correct: Boolean, val feedback: String = "")

private val VerdictSchema = Schema.obj("correct" to Schema.bool, "feedback" to Schema.str)

private fun verdictPrompt(card: Card, answer: String) = """
    Ein Schulkind wird mündlich abgefragt (Fach: ${card.subject}). Bewerte seine Antwort fair.
    Frage: ${card.front}
    Musterlösung: ${card.back}
    Antwort des Kindes: $answer
    Die Antwort gilt als richtig, wenn sie inhaltlich stimmt – auch wenn sie anders formuliert ist als die Musterlösung
    oder kleine Sprach- und Hörfehler der Spracheingabe enthält. Setze "correct" entsprechend und schreibe in "feedback"
    genau einen kurzen, ermutigenden Satz auf Deutsch, direkt an das Kind gerichtet.
""".trimIndent()

/** Wo das Abfragen einer Karte gerade steht. */
private sealed interface Ask {
    data object Open : Ask
    data object Checking : Ask
    /** KI nicht erreichbar: Das Kind vergleicht selbst mit der Musterlösung. */
    data object SelfJudge : Ask
    data class Done(val correct: Boolean, val feedback: String, val showSolution: Boolean) : Ask
}

private fun speakSafely(speak: (String) -> Unit, text: String) { runCatching { speak(text) } }

/** Mündliches Abfragen: Der Lernfuchs liest Fragen vor, das Kind antwortet per Stimme oder Tastatur. */
@Composable
fun VoiceQuiz(vm: AppVm, state: AppState, speak: (String) -> Unit) {
    val today = vm.today()
    val scope = rememberCoroutineScope()
    var subject by remember { mutableStateOf(ALL) }
    var round by remember { mutableStateOf<List<Card>?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf<Ask>(Ask.Open) }

    Page(vm, "Abfragen") {
        val cards = round
        if (cards == null) {
            if (state.cards.isEmpty()) {
                Muted("Noch keine Karten zum Abfragen – fotografiere zuerst eine Seite, dann kann der Lernfuchs dich abfragen.")
                return@Page
            }
            Text("Was soll der Lernfuchs abfragen?")
            SubjectChips(listOf(ALL) + Vocab.subjects(state.cards), listOf(subject)) { subject = it }
            Muted("Der Lernfuchs liest dir bis zu 10 Fragen vor – die schwierigsten zuerst. Du antwortest mit dem Mikrofon oder der Tastatur.")
            BigButton("Abfragen starten", Blue) {
                round = Vocab.quizCards(state.cards, subject.takeIf { it != ALL }, today, Random.Default)
                index = 0; right = 0; answer = ""; phase = Ask.Open
            }
            return@Page
        }

        val card = cards.getOrNull(index)
        if (card == null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🎉", style = MaterialTheme.typography.displayLarge)
                Text("$right von ${cards.size} gewusst", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Muted(Vocab.cheer(right, cards.size))
                Gap(8)
                BigButton("Zurück zur Übersicht", Green) { vm.home() }
            }
            return@Page
        }

        /** Hält das Ergebnis der Karte fest; gespeichert wird nur außerhalb des Ausprobier-Modus. */
        fun finish(correct: Boolean, feedback: String, showSolution: Boolean) {
            if (!vm.trialMode) vm.store.update { Logic.applyReview(it, card.id, correct, today) }
            if (correct) right++
            phase = Ask.Done(correct, feedback, showSolution)
            if (feedback.isNotBlank()) speakSafely(speak, feedback)
        }

        fun check() {
            val given = answer.trim()
            when (Vocab.check(card.back, given)) {
                Match.RICHTIG -> finish(true, "Richtig!", showSolution = false)
                Match.FAST -> finish(true, "Fast perfekt – achte noch auf die Schreibweise.", showSolution = true)
                Match.FALSCH -> {
                    // Eigener Lade- und Fehlerzustand statt vm.ai: Ohne KI geht es mit Selbsteinschätzung weiter.
                    phase = Ask.Checking
                    scope.launch {
                        try {
                            val verdict = vm.lern.tutor.ask(state.profile, verdictPrompt(card, given), VerdictSchema, AnswerVerdict.serializer())
                            finish(verdict.correct, verdict.feedback.ifBlank { if (verdict.correct) "Richtig!" else "Das war noch nicht ganz richtig." }, showSolution = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            phase = Ask.SelfJudge
                        }
                    }
                }
            }
        }

        LaunchedEffect(index) { speakSafely(speak, card.front) }

        Muted("Frage ${index + 1} von ${cards.size} · ${card.subject}")
        Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(card.front, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                TextButton(onClick = { speakSafely(speak, card.front) }) { Text("🔊 Nochmal vorlesen") }
            }
        }

        when (val p = phase) {
            Ask.Open -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        answer, { answer = it }, label = { Text("Deine Antwort") },
                        modifier = Modifier.weight(1f).testTag("answer"),
                    )
                    MicButton(vm) { answer = it }
                }
                BigButton("Prüfen", Blue, enabled = answer.isNotBlank()) { check() }
                TextButton(onClick = { finish(false, "", showSolution = true) }) { Text("Weiß ich nicht") }
            }
            Ask.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 16.dp))
                Text("Der Lernfuchs denkt über deine Antwort nach …")
            }
            Ask.SelfJudge -> {
                Muted("Deine Antwort: ${answer.trim()}")
                Muted("Der Lernfuchs kann deine Antwort gerade nicht selbst prüfen. Vergleiche mit der Lösung:")
                Solution(card.back)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { BigButton("Nicht gewusst", Red) { finish(false, "", showSolution = false) } }
                    Box(Modifier.weight(1f)) { BigButton("Gewusst", Green) { finish(true, "", showSolution = false) } }
                }
            }
            is Ask.Done -> {
                Text(if (p.correct) "✅ Richtig!" else "❌ Leider nicht richtig", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (answer.isNotBlank()) Muted("Deine Antwort: ${answer.trim()}")
                if (p.feedback.isNotBlank() && p.feedback != "Richtig!") Text("🦊 ${p.feedback}")
                if (p.showSolution) Solution(card.back)
                BigButton(if (index + 1 < cards.size) "Weiter" else "Fertig", Blue) {
                    answer = ""; phase = Ask.Open; index++
                }
            }
        }
    }
}

@Composable
private fun Solution(text: String) {
    Muted("Lösung:")
    Text(text, style = MaterialTheme.typography.titleLarge, color = Green, fontWeight = FontWeight.Bold)
}

/** Schriftlicher Vokabeltest aus den Karteikarten eines Fachs. */
@Composable
fun VocabTest(vm: AppVm, state: AppState) {
    val today = vm.today()
    val subjects = Vocab.subjects(state.cards, min = 4)
    var subject by remember { mutableStateOf(subjects.firstOrNull() ?: "") }
    var cards by remember { mutableStateOf<List<Card>?>(null) }
    val answers = remember { mutableListOf<String>().toMutableStateList() }
    var results by remember { mutableStateOf<List<Match>?>(null) }

    Page(vm, "Vokabeltest") {
        val test = cards
        if (test == null) {
            if (subjects.isEmpty()) {
                Muted("Für einen Vokabeltest brauchst du mindestens 4 Karten in einem Fach – fotografiere zuerst eine Seite mit Vokabeln.")
                return@Page
            }
            Text("In welchem Fach?")
            SubjectChips(subjects, listOf(subject)) { subject = it }
            Muted("Du bekommst bis zu 10 zufällige Karten und schreibst die Antworten auf – wie in der Schule, mit Note.")
            BigButton("Test starten", Blue, enabled = subject in subjects) {
                val picked = Vocab.testCards(state.cards, subject, Random.Default)
                answers.clear(); answers.addAll(picked.map { "" })
                results = null
                cards = picked
            }
            return@Page
        }

        val marks = results
        if (marks == null) {
            Muted("$subject · ${test.size} Fragen · Schreibe zu jeder Frage die Antwort auf.")
            test.forEachIndexed { i, card ->
                Text("${i + 1}. ${card.front}", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    answers[i], { answers[i] = it }, label = { Text("Antwort ${i + 1}") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vocab$i"),
                )
            }
            BigButton("Abgeben", Green) {
                val checked = test.mapIndexed { i, card -> Vocab.check(card.back, answers[i]) }
                if (!vm.trialMode) vm.store.update { s ->
                    test.indices.fold(s) { acc, i -> Logic.applyReview(acc, test[i].id, checked[i] != Match.FALSCH, today) }
                        .let { it.copy(vocabResults = it.vocabResults + VocabResult(today.toString(), subject, checked.count { m -> m != Match.FALSCH }, test.size)) }
                }
                results = checked
            }
            return@Page
        }

        val right = marks.count { it != Match.FALSCH }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Note ${Logic.gradeFor(right.toDouble(), test.size)}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text("$right von ${test.size} richtig")
            Muted(Vocab.cheer(right, test.size))
        }
        test.forEachIndexed { i, card ->
            Surface(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text((if (marks[i] == Match.FALSCH) "❌ " else "✅ ") + card.front, fontWeight = FontWeight.Bold)
                    Muted("Deine Antwort: " + answers[i].trim().ifEmpty { "–" })
                    when (marks[i]) {
                        Match.RICHTIG -> Muted("Lösung: ${card.back}")
                        Match.FAST -> Text("Fast richtig – so schreibt man es: ${card.back}", color = Orange)
                        Match.FALSCH -> Text("Richtig: ${card.back}", color = Green)
                    }
                }
            }
        }
        BigButton("Zurück zur Übersicht", Green) { vm.home() }
    }
}
