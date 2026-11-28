@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.lernfuchs.app.ui

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.Screen
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.Material
import de.lernfuchs.app.data.Profile
import de.lernfuchs.app.data.QuizAnswer
import de.lernfuchs.app.data.QuizQuestion
import de.lernfuchs.app.data.SCHOOL_TYPES
import java.io.ByteArrayOutputStream
import java.io.File

// ---------- Erster Start ----------

@Composable
fun Onboarding(vm: AppVm) {
    var name by rememberSaveable { mutableStateOf("") }
    var school by rememberSaveable { mutableStateOf("Gymnasium") }
    var grade by rememberSaveable { mutableStateOf("7") }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("🦊", style = MaterialTheme.typography.displayLarge)
        Text("Hallo, ich bin der Lernfuchs!", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Muted("Ich helfe dir jeden Tag beim Lernen: Du fotografierst, was in der Schule dran war – ich mache daraus Karteikarten, ein Quiz und Probearbeiten.")
        OutlinedTextField(name, { name = it }, label = { Text("Wie heißt du?") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("name"))
        Text("Welche Schule?")
        SubjectChips(SCHOOL_TYPES, listOf(school)) { school = it }
        OutlinedTextField(
            grade, { grade = it.filter(Char::isDigit).take(2) },
            label = { Text("Klasse") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        BigButton("Los geht's", Green, enabled = name.isNotBlank() && grade.toIntOrNull() in 1..13) {
            vm.store.update { it.copy(profile = Profile(name.trim(), school, grade.toInt(), onboarded = true)) }
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

// ---------- Startbildschirm ----------

@Composable
fun Home(vm: AppVm, state: AppState) {
    val today = vm.today()
    val p = state.profile
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Hallo ${p.childName}! 🦊", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Muted("${p.schoolType} · Klasse ${p.grade} · ${Logic.schoolYear(today)}")
        if (vm.trialMode) Muted("Als Elternteil kannst du den Lernfuchs ausprobieren – das zählt nicht zu ${p.childName}s Lernstand.")

        AccentCard(Blue, "Heute gelernt", "📷") {
            val subjects = Logic.todaySubjects(state, today)
            if (subjects.isEmpty()) {
                Muted("Heute steht nichts im Stundenplan. Du kannst trotzdem Seiten fotografieren.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Muted("Heute hattest du:")
                    subjects.forEach { Pill(it) }
                }
            }
            BigButton("Seiten fotografieren und Lernfuchs geben", Blue) { vm.go(Screen.Capture) }
        }

        Logic.nextExam(state, today)?.let { exam ->
            AccentCard(Red, "Probe-Klassenarbeit ${exam.subject}", "📋") {
                val days = Logic.daysUntil(exam.date, today)
                val whenText = when (days) { 0L -> "heute"; 1L -> "morgen"; else -> "in $days Tagen" }
                Muted("Echte Arbeit: ${Logic.germanDate(exam.date)} ($whenText) – jetzt ist der beste Zeitpunkt für die Generalprobe.")
                BigButton("Probearbeit schreiben (45 Min.)", Red) { vm.go(Screen.ExamStart(exam.subject)) }
            }
        }

        val question = Logic.dailyQuestion(state, today)
        AccentCard(Orange, "Quiz des Tages" + (question?.let { " · ${it.subject}" } ?: ""), "🧠") {
            if (question == null) Muted("Sobald du Seiten fotografiert hast, gibt es hier jeden Tag eine Frage.")
            else DailyQuiz(question, if (vm.trialMode) vm.trialQuizAnswer else Logic.todaysAnswer(state, today)) { chosen ->
                val answer = QuizAnswer(today.toString(), question.id, chosen, chosen == question.correctIndex)
                if (vm.trialMode) vm.trialQuizAnswer = answer
                else vm.store.update { it.copy(quizAnswers = it.quizAnswers + answer) }
            }
        }

        AccentCard(Green, "Heute üben", "🗂️") {
            val due = Logic.dueCards(state, today).size
            val fresh = Logic.newCards(state, today).size
            val done = Logic.doneToday(state, today)
            Muted("$due Karten zum Wiederholen · $fresh neue · heute schon $done geschafft")
            if (due + fresh > 0) BigButton("Los geht's (${due + fresh})", Green) { vm.go(Screen.Practice) }
            else Muted(if (state.cards.isEmpty()) "Noch keine Karten – fotografiere zuerst eine Seite." else "Für heute ist alles geschafft. Stark! 🎉")
        }

        HomeEvents(vm, state)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                "🎤 Abfragen" to Screen.VoiceQuiz, "📝 Vokabeltest" to Screen.VocabTest, "💬 Fragen" to Screen.Chat,
                "📚 Mein Stoff" to Screen.Library, "🗂️ Projekte" to Screen.Projects, "🥁 Schlagzeug" to Screen.Drums,
                "👪 Eltern" to Screen.Parent,
            ).forEach { (label, target) -> OutlinedButton(onClick = { vm.go(target) }) { Text(label) } }
        }
    }
}

@Composable
private fun Pill(text: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DailyQuiz(q: QuizQuestion, answer: QuizAnswer?, onAnswer: (Int) -> Unit) {
    Text(q.question)
    if (answer == null) {
        q.options.forEachIndexed { i, option ->
            OutlinedButton(onClick = { onAnswer(i) }, modifier = Modifier.fillMaxWidth()) { Text(option) }
        }
    } else {
        val right = q.options.getOrElse(q.correctIndex) { "" }
        if (answer.correct) Text("✅ Richtig: $right", fontWeight = FontWeight.Bold)
        else Text("❌ Richtig war: $right", fontWeight = FontWeight.Bold)
        if (q.explanation.isNotBlank()) Muted(q.explanation)
    }
}

// ---------- Seiten fotografieren ----------

/** Verkleinert ein Foto auf höchstens 1568 px Kantenlänge und liefert JPEG-Bytes. Das Original wird nicht behalten. */
fun loadDownscaledJpeg(context: Context, uri: Uri, maxEdge: Int = 1568): ByteArray? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val scale = maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height)
    // Handyfotos liegen oft gedreht vor und tragen die Ausrichtung nur in den EXIF-Daten – hier wird sie eingerechnet.
    val degrees = context.contentResolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    val matrix = Matrix().apply { if (scale < 1f) postScale(scale, scale); postRotate(degrees) }
    val scaled = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}.getOrNull()

@Composable
fun Capture(vm: AppVm, state: AppState) {
    val context = LocalContext.current
    val today = vm.today()
    val todays = Logic.todaySubjects(state, today)
    var subject by rememberSaveable { mutableStateOf(todays.firstOrNull() ?: "") }
    var note by rememberSaveable { mutableStateOf("") }
    val photoFile = remember { File(context.cacheDir, "camera").apply { mkdirs() }.resolve("seite.jpg") }
    val photoUri = remember {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile) }.getOrNull()
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && photoUri != null) loadDownscaledJpeg(context, photoUri)?.let(vm.pendingPages::add)
        photoFile.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        uris.forEach { uri -> loadDownscaledJpeg(context, uri)?.let(vm.pendingPages::add) }
    }

    Page(vm, "Heute gelernt") {
        Text("Welches Fach?")
        SubjectChips((todays + Logic.knownSubjects(state)).distinct(), listOf(subject)) { subject = it }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    runCatching { camera.launch(photoUri!!) }.onFailure { vm.error = "Keine Kamera-App gefunden." }
                },
                modifier = Modifier.weight(1f),
            ) { Text("📷 Foto machen") }
            OutlinedButton(
                onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f),
            ) { Text("🖼️ Aus Galerie") }
        }

        if (vm.pendingPages.isEmpty()) {
            Muted("Fotografiere die Buch- oder Heftseiten von heute (bis zu 6). Achte auf gutes Licht und dass der Text scharf ist.")
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.pendingPages.forEachIndexed { i, bytes ->
                    val thumb = remember(bytes) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 8 })
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (thumb != null) Image(thumb.asImageBitmap(), "Seite ${i + 1}", Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)))
                        TextButton(onClick = { vm.pendingPages.removeAt(i) }) { Text("Entfernen") }
                    }
                }
            }
        }

        OutlinedTextField(note, { note = it }, label = { Text("Hinweis (optional), z. B. „nur die Vokabeln“") }, modifier = Modifier.fillMaxWidth())
        Muted("Die Fotos werden nur zum Auswerten an die KI geschickt und nicht in der App gespeichert.")

        BigButton(
            "Lernfuchs füttern (${vm.pendingPages.size} ${if (vm.pendingPages.size == 1) "Seite" else "Seiten"})",
            Blue,
            enabled = subject.isNotBlank() && vm.pendingPages.isNotEmpty(),
        ) {
            vm.ai("Der Lernfuchs liest deine Seiten …") {
                val result = vm.lern.tutor.analyzePages(state.profile, subject, vm.pendingPages.toList(), note)
                val material = Material(Logic.newId(), subject, result.title, result.summary, result.keyPoints, today.toString())
                val cards = result.cards.filter { it.front.isNotBlank() && it.back.isNotBlank() }
                    .map { Card(Logic.newId(), subject, it.front, it.back, material.id, due = today.toString()) }
                val quiz = result.quiz.filter { it.options.size >= 2 && it.correctIndex in it.options.indices }
                    .map { QuizQuestion(Logic.newId(), subject, it.question, it.options, it.correctIndex, it.explanation, material.id) }
                vm.store.update { it.copy(materials = it.materials + material, cards = it.cards + cards, quiz = it.quiz + quiz) }
                vm.pendingPages.clear()
                vm.replace(Screen.MaterialDetail(material.id))
            }
        }
    }
}

// ---------- Karteikarten üben ----------

@Composable
fun Practice(vm: AppVm, state: AppState, speak: (String) -> Unit) {
    val today = vm.today()
    // Die Runde wird beim Öffnen festgelegt; falsch Beantwortetes wandert einmal ans Ende.
    val queue = remember { Logic.sessionQueue(state, today).toMutableStateList() }
    val repeated = remember { mutableSetOf<String>() }
    var index by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var right by remember { mutableIntStateOf(0) }

    Page(vm, "Heute üben", scroll = false) {
        val card = queue.getOrNull(index)
        if (card == null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🎉", style = MaterialTheme.typography.displayLarge)
                Text("Geschafft!", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Gap()
                Muted(if (queue.isEmpty()) "Heute gibt es nichts zu üben." else "$right von ${queue.size} Antworten gewusst.")
                Gap(16)
                BigButton("Zurück zur Übersicht", Green) { vm.home() }
            }
            return@Page
        }
        Muted("Karte ${index + 1} von ${queue.size} · ${card.subject}" + if (card.reps == 0) " · neu" else "")
        Surface(
            shape = RoundedCornerShape(16.dp), shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(card.front, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                TextButton(onClick = { speak(if (revealed) card.back else card.front) }) { Text("🔊 Vorlesen") }
                if (revealed) {
                    Gap(12)
                    Text(
                        card.back, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                        color = Green, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (!revealed) {
            BigButton("Antwort zeigen", Blue) { revealed = true }
        } else {
            fun answer(correct: Boolean) {
                if (!vm.trialMode) vm.store.update { Logic.applyReview(it, card.id, correct, today) }
                if (correct) right++ else if (repeated.add(card.id)) queue.add(card)
                revealed = false
                index++
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { BigButton("Nicht gewusst", Red) { answer(false) } }
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { BigButton("Gewusst", Green) { answer(true) } }
            }
        }
    }
}

// ---------- Mein Stoff ----------

@Composable
fun Library(vm: AppVm, state: AppState) {
    var adding by remember { mutableStateOf(false) }
    Page(vm, "Mein Stoff") {
        if (state.cards.isEmpty() && state.materials.isEmpty()) {
            Muted("Hier sammelt sich alles, was der Lernfuchs aus deinen Fotos gelernt hat.")
        }
        (state.materials.map { it.subject } + state.cards.map { it.subject }).distinct().forEach { subject ->
            val cards = state.cards.filter { it.subject == subject }
            AccentCard(Purple, subject, "📘") {
                Muted("${cards.size} Karten · ${cards.count { it.box >= 4 }} sitzen sicher · ${state.quiz.count { it.subject == subject }} Quizfragen")
                state.materials.filter { it.subject == subject }.sortedByDescending { it.date }.forEach { m ->
                    TextButton(onClick = { vm.go(Screen.MaterialDetail(m.id)) }) { Text("${Logic.germanDate(m.date)}  ${m.title}") }
                }
                OutlinedButton(onClick = { vm.go(Screen.ExamStart(subject)) }) { Text("📋 Probearbeit schreiben") }
            }
        }
        OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("✏️ Karte selbst anlegen") }
    }
    if (adding) AddCardDialog(vm, state) { adding = false }
}

@Composable
private fun AddCardDialog(vm: AppVm, state: AppState, close: () -> Unit) {
    var subject by remember { mutableStateOf(Logic.knownSubjects(state).first()) }
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        title = { Text("Neue Karte") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubjectChips(Logic.knownSubjects(state).take(8), listOf(subject)) { subject = it }
                OutlinedTextField(front, { front = it }, label = { Text("Frage / Vokabel") })
                OutlinedTextField(back, { back = it }, label = { Text("Antwort") })
            }
        },
        confirmButton = {
            TextButton(enabled = front.isNotBlank() && back.isNotBlank(), onClick = {
                val card = Card(Logic.newId(), subject, front.trim(), back.trim(), due = vm.today().toString())
                vm.store.update { it.copy(cards = it.cards + card) }
                close()
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Abbrechen") } },
    )
}

@Composable
fun MaterialDetail(vm: AppVm, state: AppState, id: String) {
    val m = state.materials.firstOrNull { it.id == id }
    Page(vm, m?.subject ?: "Stoff") {
        if (m == null) { Muted("Dieser Stoff wurde gelöscht."); return@Page }
        Text(m.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(m.summary)
        if (m.keyPoints.isNotEmpty()) {
            SectionTitle("Das Wichtigste")
            m.keyPoints.forEach { Text("•  $it") }
        }
        val cards = state.cards.filter { it.materialId == id }
        SectionTitle("${cards.size} Karteikarten · ${state.quiz.count { it.materialId == id }} Quizfragen")
        cards.forEach { c ->
            Surface(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(c.front, fontWeight = FontWeight.Bold)
                    Muted(c.back)
                }
            }
        }
        if (cards.isNotEmpty()) BigButton("Gleich üben", Green) { vm.replace(Screen.Practice) }
        TextButton(onClick = {
            vm.store.update { s ->
                s.copy(
                    materials = s.materials.filterNot { it.id == id },
                    cards = s.cards.filterNot { it.materialId == id },
                    quiz = s.quiz.filterNot { it.materialId == id },
                )
            }
            vm.back()
        }) { Text("Diesen Stoff samt Karten löschen", color = Red) }
    }
}
