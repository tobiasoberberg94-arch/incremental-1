@file:OptIn(ExperimentalMaterial3Api::class)

package de.lernfuchs.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.Screen
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.DEFAULT_SUBJECTS
import de.lernfuchs.app.data.Exam
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.SCHOOL_TYPES
import de.lernfuchs.app.data.Settings
import de.lernfuchs.app.data.WEEKDAYS
import de.lernfuchs.app.notify.Reminders
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

private val MODELS = listOf(
    "claude-opus-5-5" to "Opus 5.5 (am klügsten)",
    "claude-sonnet-5-5" to "Sonnet 5.5 (günstiger)",
    "claude-haiku-5-5" to "Haiku 5.5 (am günstigsten)",
)

@Composable
fun Parent(vm: AppVm, state: AppState) {
    if (!vm.parentUnlocked) { PinGate(vm, state); return }
    val today = vm.today()
    val context = LocalContext.current

    fun setSettings(change: (Settings) -> Settings) {
        vm.store.update { it.copy(settings = change(it.settings)) }
        Reminders.schedule(context, vm.store.state.value.settings)
    }

    Page(vm, "Elternbereich") {
        // ----- Lernstand -----
        SectionTitle("Lernstand von ${state.profile.childName}")
        val week = Logic.lastWeek(state, today)
        Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🔥 ${Logic.streak(state, today)} Tage in Folge gelernt · ${state.cards.size} Karten · ${state.cards.count { it.box >= 4 }} sitzen sicher")
                Muted("Wiederholte Karten in den letzten 7 Tagen")
                val max = week.maxOf { it.second }.coerceAtLeast(1)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    week.forEach { (day, count) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$count", style = MaterialTheme.typography.labelSmall)
                            Box(Modifier.width(22.dp).height((4 + 56 * count / max).dp).background(Green, RoundedCornerShape(4.dp)))
                            Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        val stats = Logic.subjectStats(state, today)
        if (stats.isEmpty()) Muted("Noch keine Karten vorhanden.")
        stats.forEach { s ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.subject, fontWeight = FontWeight.Bold)
                    val acc = s.accuracy
                    if (acc == null) Muted("${s.cards} Karten · in den letzten 14 Tagen nicht geübt")
                    else {
                        Muted("${s.cards} Karten · ${s.mastered} sicher · ${(acc * 100).toInt()} % richtig (${s.correct} von ${s.answers}, 14 Tage)")
                        LinearProgressIndicator(progress = { acc }, color = if (acc < 0.6f) Red else Green, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        val finished = state.mockExams.filter { it.finished }.sortedByDescending { it.date }
        if (finished.isNotEmpty()) {
            SectionTitle("Probearbeiten")
            finished.forEach { e ->
                TextButton(onClick = { vm.go(Screen.ExamResult(e.id)) }) {
                    Text("${Logic.germanDate(e.date)}  ${e.subject}: Note ${e.grade} (${e.points.toInt()}/${e.maxPoints} P.)")
                }
            }
        }
        val quizTotal = state.quizAnswers.size
        if (quizTotal > 0) Muted("Quiz des Tages: ${state.quizAnswers.count { it.correct }} von $quizTotal richtig.")

        ParentExtras(vm, state)

        // ----- Schule -----
        SectionTitle("Schule")
        OutlinedButton(onClick = { vm.go(Screen.Timetable) }, modifier = Modifier.fillMaxWidth()) { Text("🗓️ Stundenplan bearbeiten") }
        OutlinedButton(onClick = { vm.go(Screen.Exams) }, modifier = Modifier.fillMaxWidth()) {
            Text("📋 Klassenarbeiten eintragen (${state.exams.count { it.date >= today.toString() }} anstehend)")
        }
        Text("Schulform")
        SubjectChips(SCHOOL_TYPES, listOf(state.profile.schoolType)) { type ->
            vm.store.update { it.copy(profile = it.profile.copy(schoolType = type)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Klasse ${state.profile.grade}", Modifier.weight(1f))
            OutlinedButton(onClick = { vm.store.update { it.copy(profile = it.profile.copy(grade = (it.profile.grade - 1).coerceAtLeast(1))) } }) { Text("−") }
            OutlinedButton(onClick = { vm.store.update { it.copy(profile = it.profile.copy(grade = (it.profile.grade + 1).coerceAtMost(13))) } }) { Text("+") }
        }

        // ----- KI -----
        SectionTitle("KI-Zugang")
        var key by remember { mutableStateOf("") }
        var hasKey by remember { mutableStateOf(vm.lern.secrets.apiKey.isNotBlank()) }
        Muted(
            if (hasKey) "✅ Ein API-Schlüssel ist hinterlegt (verschlüsselt auf diesem Gerät)."
            else "Für Foto-Auswertung, Probearbeiten und Fragen braucht die App einen Anthropic-API-Schlüssel (console.anthropic.com). Die Nutzung wird dort nach Verbrauch abgerechnet."
        )
        OutlinedTextField(
            key, { key = it }, label = { Text(if (hasKey) "Neuen Schlüssel eintragen" else "API-Schlüssel (sk-ant-…)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = key.isNotBlank(), onClick = { vm.lern.secrets.apiKey = key; key = ""; hasKey = vm.lern.secrets.apiKey.isNotBlank() }) { Text("Speichern") }
            if (hasKey) TextButton(onClick = { vm.lern.secrets.apiKey = ""; hasKey = false }) { Text("Schlüssel löschen", color = Red) }
        }
        Text("Modell")
        SubjectChips(MODELS.map { it.second }, MODELS.filter { it.first == state.settings.model }.map { it.second }) { label ->
            setSettings { it.copy(model = MODELS.first { m -> m.second == label }.first) }
        }
        Muted("Datenschutz: Fotos und Antworten gehen nur zur Auswertung an die Claude-API von Anthropic. Fotos werden nicht gespeichert; der Lernstand liegt ausschließlich auf diesem Gerät.")

        // ----- Erinnerungen -----
        SectionTitle("Erinnerungen")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tägliche Lern-Erinnerung", Modifier.weight(1f))
            Switch(state.settings.remindersOn, { on -> setSettings { it.copy(remindersOn = on) } })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Uhrzeit: ${state.settings.reminderHour}:00 Uhr", Modifier.weight(1f))
            OutlinedButton(onClick = { setSettings { it.copy(reminderHour = (it.reminderHour + 23) % 24) } }) { Text("−") }
            OutlinedButton(onClick = { setSettings { it.copy(reminderHour = (it.reminderHour + 1) % 24) } }) { Text("+") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neue Karten pro Tag: ${state.settings.newCardsPerDay}", Modifier.weight(1f))
            OutlinedButton(onClick = { setSettings { it.copy(newCardsPerDay = (it.newCardsPerDay - 5).coerceAtLeast(5)) } }) { Text("−") }
            OutlinedButton(onClick = { setSettings { it.copy(newCardsPerDay = (it.newCardsPerDay + 5).coerceAtMost(50)) } }) { Text("+") }
        }

        // ----- Daten -----
        SectionTitle("Daten")
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(vm.store.export().toByteArray()) }
            }.onFailure { vm.error = "Die Sicherung konnte nicht geschrieben werden." }
        }
        val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching {
                vm.store.import(context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
            }.onFailure { vm.error = "Das ist keine gültige Lernfuchs-Sicherung." }
        }
        var confirmWipe by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { export.launch("lernfuchs-sicherung-$today.json") }) { Text("Sicherung speichern") }
            OutlinedButton(onClick = { import.launch(arrayOf("application/json", "*/*")) }) { Text("Wiederherstellen") }
        }
        Muted("Die Sicherung enthält den kompletten Lernstand, aber nicht den API-Schlüssel.")
        TextButton(onClick = { confirmWipe = true }) { Text("Alle Lerndaten löschen", color = Red) }
        if (confirmWipe) AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Wirklich alles löschen?") },
            text = { Text("Karten, Stoff, Quiz und Probearbeiten werden unwiderruflich gelöscht. Profil, Stundenplan und Einstellungen bleiben.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.store.update { AppState(profile = it.profile, timetable = it.timetable, exams = it.exams, settings = it.settings) }
                    confirmWipe = false
                }) { Text("Löschen", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Abbrechen") } },
        )
        Gap(24)
    }
}

@Composable
private fun PinGate(vm: AppVm, state: AppState) {
    val firstTime = state.settings.parentPinHash.isEmpty()
    var pin by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Page(vm, "Elternbereich") {
        Text(if (firstTime) "Eltern-PIN festlegen" else "Eltern-PIN eingeben", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Muted(
            if (firstTime) "Mit der PIN (mindestens 4 Ziffern) schützt du Lernstand, Einstellungen und den API-Schlüssel vor neugierigen Kinderfingern."
            else "Hier geht es zu Lernstand und Einstellungen."
        )
        OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit).take(8); wrong = false },
            label = { Text("PIN") }, singleLine = true, isError = wrong,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.testTag("pin"),
        )
        if (wrong) Text("Die PIN stimmt nicht.", color = Red)
        BigButton(if (firstTime) "PIN speichern" else "Öffnen", Blue, enabled = pin.length >= 4) {
            val hash = Logic.hashPin(pin)
            when {
                firstTime -> { vm.store.update { it.copy(settings = it.settings.copy(parentPinHash = hash)) }; vm.parentUnlocked = true }
                hash == state.settings.parentPinHash -> vm.parentUnlocked = true
                else -> wrong = true
            }
        }
    }
}

@Composable
fun TimetableEditor(vm: AppVm, state: AppState) {
    Page(vm, "Stundenplan") {
        TimetablePhotoImport(vm, state)
        Muted("Tippe für jeden Tag die Fächer an, die auf dem Stundenplan stehen.")
        WEEKDAYS.forEachIndexed { i, name ->
            val day = i + 1
            val selected = state.timetable[day].orEmpty()
            SectionTitle(name)
            SubjectChips(DEFAULT_SUBJECTS, selected) { subject ->
                val next = if (subject in selected) selected - subject else selected + subject
                vm.store.update { it.copy(timetable = it.timetable + (day to next)) }
            }
        }
        Gap(24)
    }
}

@Composable
fun ExamsEditor(vm: AppVm, state: AppState) {
    val today = vm.today()
    var subject by rememberSaveable { mutableStateOf("") }
    var topics by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }

    Page(vm, "Klassenarbeiten") {
        state.exams.sortedBy { it.date }.forEach { exam ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${Logic.germanDate(exam.date)}  ${exam.subject}", fontWeight = FontWeight.Bold)
                        if (exam.topics.isNotBlank()) Muted(exam.topics)
                        if (exam.date < today.toString()) Muted("vorbei")
                    }
                    TextButton(onClick = { vm.store.update { s -> s.copy(exams = s.exams.filterNot { it.id == exam.id }) } }) { Text("Löschen", color = Red) }
                }
            }
        }
        SectionTitle("Neue Klassenarbeit")
        SubjectChips(Logic.knownSubjects(state), listOf(subject)) { subject = it }
        OutlinedButton(onClick = { picking = true }) { Text(if (date.isEmpty()) "📅 Datum wählen" else "📅 ${Logic.germanDate(date)}") }
        OutlinedTextField(topics, { topics = it }, label = { Text("Themen (optional), z. B. „Bruchrechnung, Dezimalzahlen“") }, modifier = Modifier.fillMaxWidth())
        BigButton("Eintragen", Red, enabled = subject.isNotBlank() && date.isNotEmpty()) {
            vm.store.update { it.copy(exams = it.exams + Exam(Logic.newId(), subject, date, topics.trim())) }
            subject = ""; topics = ""; date = ""
        }
    }
    if (picking) {
        val picker = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Abbrechen") } },
        ) { DatePicker(picker) }
    }
}
