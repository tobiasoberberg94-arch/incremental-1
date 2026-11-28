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
import de.lernfuchs.app.data.ReportSender
import de.lernfuchs.app.notify.Reminders
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        SectionTitle("Automatisch aufs Eltern-Handy")
        Muted("Trage eine https-Adresse ein, die Nachrichten weiterleitet – zum Beispiel einen Webhook deines Home Assistant. Der Lernfuchs schickt den Bericht dann jeden Abend als JSON mit den Feldern „title“, „message“ und „date“ dorthin.")
        var url by rememberSaveable { mutableStateOf(state.settings.reportWebhook) }
        var status by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        fun save(change: (de.lernfuchs.app.data.Settings) -> de.lernfuchs.app.data.Settings) {
            vm.store.update { it.copy(settings = change(it.settings)) }
            Reminders.schedule(context, vm.store.state.value.settings)
        }
        OutlinedTextField(
            url, { url = it; status = null }, label = { Text("Webhook-Adresse (https://…)") }, singleLine = true,
            isError = url.isNotBlank() && !ReportSender.validUrl(url),
            modifier = Modifier.fillMaxWidth().testTag("webhook"),
        )
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = url.isBlank() || ReportSender.validUrl(url), onClick = {
                save { it.copy(reportWebhook = url.trim()) }
                status = if (url.isBlank()) "Automatischer Versand ist aus." else "Gespeichert."
            }) { Text("Adresse speichern") }
            OutlinedButton(enabled = ReportSender.validUrl(state.settings.reportWebhook), onClick = {
                status = "Wird gesendet …"
                scope.launch {
                    val error = withContext(Dispatchers.IO) { ReportSender.send(vm.store.state.value, vm.today()) }
                    status = error ?: "Testbericht wurde gesendet."
                }
            }) { Text("Jetzt senden") }
        }
        status?.let { Muted(it) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Versand um ${state.settings.reportHour}:00 Uhr", Modifier.weight(1f))
            OutlinedButton(onClick = { save { it.copy(reportHour = (it.reportHour + 23) % 24) } }) { Text("−") }
            OutlinedButton(onClick = { save { it.copy(reportHour = (it.reportHour + 1) % 24) } }) { Text("+") }
        }
        Muted("Der Bericht verlässt das Gerät nur, wenn du ihn teilst oder hier eine Adresse hinterlegst. Er geht ausschließlich an diese Adresse.")
    }
}
