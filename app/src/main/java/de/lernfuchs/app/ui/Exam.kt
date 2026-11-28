@file:OptIn(ExperimentalMaterial3Api::class)

package de.lernfuchs.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.Screen
import de.lernfuchs.app.ai.ChatMsg
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.ExamTask
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.MockExam
import kotlinx.coroutines.delay

private fun points(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString().replace('.', ',')

/** Stoff, den der Tutor für eine Probearbeit kennt: Themen der echten Arbeit plus alles Fotografierte. */
fun examTopics(state: AppState, subject: String, today: java.time.LocalDate): String = buildString {
    Logic.nextExam(state.copy(exams = state.exams.filter { it.subject == subject }), today)
        ?.topics?.takeIf { it.isNotBlank() }?.let { appendLine("Themen laut Lehrkraft: $it") }
    state.curriculum[subject]?.takeIf { it.isNotBlank() }?.let { appendLine("Lehrplan dieses Schuljahres: $it") }
    state.materials.filter { it.subject == subject }.sortedByDescending { it.date }.take(12).forEach { m ->
        appendLine("- ${m.title}: ${m.summary} ${m.keyPoints.joinToString(" ")}")
    }
}.trim()

@Composable
fun ExamStart(vm: AppVm, state: AppState, subject: String) {
    val topics = examTopics(state, subject, vm.today())
    Page(vm, "Probearbeit $subject") {
        Text("Generalprobe", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Der Lernfuchs stellt dir eine Arbeit wie in der Schule: 45 Minuten, mehrere Aufgaben, am Ende gibt es Punkte, eine Note und Tipps.")
        SectionTitle("Darum geht es")
        Muted(topics.ifBlank { "Zu $subject hast du noch nichts fotografiert. Die Arbeit orientiert sich dann am üblichen Stoff deiner Klasse." })
        Muted("Tipp: Handy auf „Nicht stören“, Zettel und Stift für Nebenrechnungen bereitlegen.")
        BigButton("Probearbeit starten", Red) {
            vm.ai("Der Lernfuchs stellt deine Probearbeit zusammen …") {
                val draft = vm.lern.tutor.createExam(state.profile, subject, topics, 45)
                val exam = MockExam(
                    id = Logic.newId(), subject = subject, title = draft.title, date = vm.today().toString(),
                    tasks = draft.tasks.sortedBy { it.number }.mapIndexed { i, t -> ExamTask(i + 1, t.text, t.points.coerceAtLeast(1)) },
                )
                vm.store.update { it.copy(mockExams = it.mockExams + exam) }
                vm.replace(Screen.ExamRun(exam.id))
            }
        }
        state.mockExams.filter { it.subject == subject && it.finished }.sortedByDescending { it.date }.forEach { old ->
            TextButton(onClick = { vm.go(Screen.ExamResult(old.id)) }) {
                Text("${Logic.germanDate(old.date)}  ${old.title} – Note ${old.grade}")
            }
        }
    }
}

@Composable
fun ExamRun(vm: AppVm, state: AppState, id: String) {
    val exam = state.mockExams.firstOrNull { it.id == id }
    if (exam == null) { Page(vm, "Probearbeit") { Muted("Diese Probearbeit gibt es nicht mehr.") }; return }
    val answers = remember(id) { exam.tasks.map { it.answer }.toMutableStateList() }
    val startedAt = rememberSaveable(id) { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(id) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val left = exam.minutes * 60 - (now - startedAt.longValue) / 1000

    fun withAnswers(): MockExam = exam.copy(tasks = exam.tasks.mapIndexed { i, t -> t.copy(answer = answers[i].trim()) })

    Page(vm, exam.title) {
        Text(
            if (left > 0) "⏱️ Noch %d:%02d Minuten".format(left / 60, left % 60) else "⏱️ Die Zeit ist um – gib jetzt ab.",
            fontWeight = FontWeight.Bold, color = if (left < 300) Red else MaterialTheme.colorScheme.onBackground,
        )
        exam.tasks.forEachIndexed { i, task ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Aufgabe ${task.number}  (${task.points} P.)", fontWeight = FontWeight.Bold)
                    Text(task.text)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            answers[i], { answers[i] = it },
                            label = { Text("Deine Antwort") }, minLines = 2, modifier = Modifier.weight(1f),
                        )
                        MicButton(vm) { spoken -> answers[i] = (answers[i] + " " + spoken).trim() }
                    }
                }
            }
        }
        BigButton("Abgeben", Red) {
            val filled = withAnswers()
            // Antworten sofort sichern, falls die Korrektur (z. B. ohne Netz) scheitert.
            vm.store.update { s -> s.copy(mockExams = s.mockExams.map { if (it.id == id) filled else it }) }
            vm.ai("Der Lernfuchs korrigiert deine Arbeit …") {
                val grading = vm.lern.tutor.gradeExam(state.profile, filled)
                val graded = filled.copy(
                    tasks = filled.tasks.map { t ->
                        val g = grading.results.firstOrNull { it.number == t.number }
                        t.copy(awarded = (g?.points ?: 0.0).coerceIn(0.0, t.points.toDouble()), feedback = g?.feedback.orEmpty())
                    },
                    overallFeedback = grading.overallFeedback,
                    finished = true,
                ).let { it.copy(grade = Logic.gradeFor(it.points, it.maxPoints)) }
                vm.store.update { s -> s.copy(mockExams = s.mockExams.map { if (it.id == id) graded else it }) }
                vm.replace(Screen.ExamResult(id))
            }
        }
    }
}

@Composable
fun ExamResult(vm: AppVm, state: AppState, id: String) {
    val exam = state.mockExams.firstOrNull { it.id == id }
    Page(vm, "Ergebnis") {
        if (exam == null) { Muted("Diese Probearbeit gibt es nicht mehr."); return@Page }
        Text(exam.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Note ${exam.grade ?: "–"}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                color = if ((exam.grade ?: 6) <= 3) Green else Red)
            Text("${points(exam.points)} von ${exam.maxPoints} Punkten")
        }
        if (exam.overallFeedback.isNotBlank()) Text(exam.overallFeedback)
        exam.tasks.forEach { t ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Aufgabe ${t.number}: ${points(t.awarded ?: 0.0)} / ${t.points} P.", fontWeight = FontWeight.Bold)
                    Muted(t.text)
                    Text("Deine Antwort: ${t.answer.ifBlank { "–" }}")
                    if (t.feedback.isNotBlank()) Text("🦊 ${t.feedback}")
                }
            }
        }
        BigButton("Zurück zur Übersicht", Blue) { vm.home() }
    }
}

// ---------- Fragen an den Lernfuchs ----------

@Composable
fun Chat(vm: AppVm, state: AppState, speak: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    fun send() {
        val question = input.trim()
        if (question.isEmpty()) return
        input = ""
        vm.chat.add(ChatMsg(true, question))
        vm.ai("Der Lernfuchs denkt nach …") {
            try {
                val reply = vm.lern.tutor.chat(state.profile, vm.chat.toList())
                vm.chat.add(ChatMsg(false, reply))
                speak(reply)
            } catch (e: Exception) {
                // Unbeantwortete Frage zurück ins Eingabefeld, damit der Verlauf stimmig bleibt.
                vm.chat.removeAt(vm.chat.lastIndex)
                input = question
                throw e
            }
        }
    }
    Page(vm, "Frag den Lernfuchs") {
        if (vm.chat.isEmpty()) {
            Muted("Stell mir eine Frage zu deinem Schulstoff – zum Beispiel „Erklär mir das Simple Past“ oder „Wie rechne ich mit Brüchen?“. Du kannst auch das Mikrofon benutzen.")
        }
        vm.chat.forEach { msg ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.fromChild) Arrangement.End else Arrangement.Start) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (msg.fromChild) Blue.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.widthIn(max = 320.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(msg.text)
                        if (!msg.fromChild) TextButton(onClick = { speak(msg.text) }) { Text("🔊 Vorlesen") }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, label = { Text("Deine Frage") }, modifier = Modifier.weight(1f))
            MicButton(vm) { input = (input + " " + it).trim() }
        }
        BigButton("Fragen", Blue, enabled = input.isNotBlank()) { send() }
    }
}
