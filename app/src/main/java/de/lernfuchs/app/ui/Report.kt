package de.lernfuchs.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.Screen
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.GERMAN_STATES
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.ReportLogic

/** Zusätzliche Einträge im Elternbereich. */
@Composable
fun ParentExtras(vm: AppVm, state: AppState) {
    OutlinedButton(onClick = { vm.go(Screen.Report) }, modifier = Modifier.fillMaxWidth()) { Text("📨 Tagesbericht ansehen und teilen") }
    OutlinedButton(onClick = { vm.go(Screen.Curriculum) }, modifier = Modifier.fillMaxWidth()) {
        Text("📖 Lehrplan hinterlegen (${state.curriculum.count { it.value.isNotBlank() }} Fächer)")
    }
    OutlinedButton(onClick = { vm.go(Screen.CalendarSettings) }, modifier = Modifier.fillMaxWidth()) {
        Text("📅 Kalender abgleichen (${state.settings.calendarUrls.size} Adressen)")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Selbst ausprobieren (zählt nicht zum Lernstand)", Modifier.weight(1f))
        Switch(vm.trialMode, { vm.trialMode = it; vm.trialQuizAnswer = null }, Modifier.testTag("trial"))
    }
}

@Composable
fun CurriculumEditor(vm: AppVm, state: AppState) {
    val subjects = Logic.knownSubjects(state)
    var subject by rememberSaveable { mutableStateOf(subjects.first()) }
    var text by remember(subject) { mutableStateOf(state.curriculum[subject].orEmpty()) }
    Page(vm, "Lehrplan") {
        Muted("Trage je Fach die Themen des Schuljahres ein – zum Beispiel aus dem Kerncurriculum deines Bundeslandes oder dem schulinternen Lehrplan. Der Lernfuchs nutzt sie für Probearbeiten.")
        Text("Bundesland")
        SubjectChips(GERMAN_STATES, listOf(state.profile.state)) { land ->
            vm.store.update { it.copy(profile = it.profile.copy(state = land)) }
        }
        Text("Fach")
        SubjectChips(subjects, listOf(subject)) { subject = it }
        OutlinedTextField(
            text, { text = it }, label = { Text("Themen in $subject") }, minLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("curriculum"),
        )
        CurriculumImport(vm, state, subject) { topics -> text = topics }
        BigButton("Speichern", Blue, enabled = text.trim() != state.curriculum[subject].orEmpty()) {
            vm.store.update { it.copy(curriculum = it.curriculum + (subject to text.trim())) }
        }
        state.curriculum.filter { it.value.isNotBlank() }.forEach { (s, topics) ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text("$s: $topics".let { if (it.length > 160) it.take(160) + " …" else it }, Modifier.padding(12.dp))
            }
        }
    }
}

@Composable
fun DailyReport(vm: AppVm, state: AppState) {
    val context = LocalContext.current
    val report = ReportLogic.daily(state, vm.today())
    Page(vm, "Tagesbericht") {
        Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text(report, Modifier.padding(16.dp))
        }
        BigButton("Teilen (z. B. per Messenger an dich selbst)", Blue) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            runCatching { context.startActivity(Intent.createChooser(send, "Tagesbericht teilen")) }
                .onFailure { vm.error = "Auf diesem Gerät gibt es keine App zum Teilen." }
        }
        Muted("Der Bericht verlässt das Gerät nur, wenn du ihn hier teilst.")
    }
}
