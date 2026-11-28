@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.lernfuchs.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import android.speech.RecognizerIntent
import androidx.compose.ui.platform.LocalContext
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.LernApp
import de.lernfuchs.app.MainActivity
import de.lernfuchs.app.Screen

val Blue = Color(0xFF0096C7)
val Red = Color(0xFFE53935)
val Orange = Color(0xFFF59E0B)
val Green = Color(0xFF43A047)
val Purple = Color(0xFF7E57C2)

private val Colors = lightColorScheme(
    primary = Blue,
    background = Color(0xFFF6F6F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9E9EC),
)

@Composable
fun AppRoot(speak: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as LernApp
    val vm: AppVm = viewModel { AppVm(app) }
    val state by vm.store.state.collectAsState()
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }

    MaterialTheme(colorScheme = Colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (!state.profile.onboarded) {
                Onboarding(vm)
            } else when (val screen = vm.stack.last()) {
                Screen.Home -> Home(vm, state)
                Screen.Capture -> Capture(vm, state)
                Screen.Practice -> Practice(vm, state, speak)
                Screen.Chat -> Chat(vm, state, speak)
                Screen.Library -> Library(vm, state)
                is Screen.MaterialDetail -> MaterialDetail(vm, state, screen.id)
                is Screen.ExamStart -> ExamStart(vm, state, screen.subject)
                is Screen.ExamRun -> ExamRun(vm, state, screen.id)
                is Screen.ExamResult -> ExamResult(vm, state, screen.id)
                Screen.Parent -> Parent(vm, state)
                Screen.Timetable -> TimetableEditor(vm, state)
                Screen.Exams -> ExamsEditor(vm, state)
                Screen.VoiceQuiz -> VoiceQuiz(vm, state, speak)
                Screen.VocabTest -> VocabTest(vm, state)
                Screen.Projects -> Projects(vm, state)
                is Screen.ProjectDetail -> ProjectDetail(vm, state, screen.id)
                Screen.Drums -> Drums(vm, state)
                Screen.CalendarSettings -> CalendarSettings(vm, state)
                Screen.Curriculum -> CurriculumEditor(vm, state)
                Screen.Report -> DailyReport(vm, state)
            }
        }
        vm.busy?.let { label ->
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                title = { Text("Einen Moment …") },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 16.dp))
                        Text(label)
                    }
                },
            )
        }
        vm.error?.let { message ->
            AlertDialog(
                onDismissRequest = { vm.error = null },
                confirmButton = { TextButton(onClick = { vm.error = null }) { Text("OK") } },
                title = { Text("Hoppla") },
                text = { Text(message) },
            )
        }
    }
}

/** Seite mit Titelzeile, Zurück-Pfeil und scrollbarem Inhalt. */
@Composable
fun Page(vm: AppVm, title: String, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { TextButton(onClick = { vm.back() }) { Text("←", style = MaterialTheme.typography.titleLarge) } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).imePadding().fillMaxSize()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Karte mit farbigem Streifen links, wie auf dem Startbildschirm. */
@Composable
fun AccentCard(color: Color, title: String, emoji: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("$emoji  $title", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                content()
            }
        }
    }
}

@Composable
fun BigButton(text: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(text) }
}

@Composable
fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF606068))

@Composable
fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))

@Composable
fun SubjectChips(subjects: List<String>, selected: Collection<String>, onToggle: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        subjects.forEach { s ->
            FilterChip(selected = s in selected, onClick = { onToggle(s) }, label = { Text(s) })
        }
    }
}

/** Mikrofon-Knopf: startet die Spracheingabe des Geräts und liefert den erkannten Text. */
@Composable
fun MicButton(vm: AppVm, onText: (String) -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
        }
    }
    TextButton(onClick = {
        runCatching { launcher.launch(MainActivity.dictationIntent()) }
            .onFailure { vm.error = "Auf diesem Gerät ist keine Spracheingabe installiert." }
    }) { Text("🎤", style = MaterialTheme.typography.titleLarge) }
}

@Composable
fun Gap(height: Int = 8) = Spacer(Modifier.height(height.dp))
