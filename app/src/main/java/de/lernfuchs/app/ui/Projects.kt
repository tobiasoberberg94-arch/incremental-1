package de.lernfuchs.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.Screen
import de.lernfuchs.app.ai.Schema
import de.lernfuchs.app.ai.TutorException
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.DocKind
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.PhotoText
import de.lernfuchs.app.data.Project
import de.lernfuchs.app.data.ProjectLogic
import de.lernfuchs.app.data.ProjectOutput
import java.io.File

/** Eigene Projekte (Referate, Präsentationen, AGs) als Dokumente ablegen. */
@Composable
fun Projects(vm: AppVm, state: AppState) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var subject by rememberSaveable { mutableStateOf("") }

    Page(vm, "Projekte") {
        if (state.projects.isEmpty() && !adding) {
            Text("🗂️", style = MaterialTheme.typography.displayMedium)
            Text("Noch kein Projekt", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Muted(
                "Hier legst du deine eigenen Projekte ab – ein Referat, eine Präsentation oder etwas aus deiner AG. " +
                    "Du sammelst alles, was du schon hast, und der Lernfuchs macht daraus Folien, ein Handout oder eine " +
                    "Anleitung und sagt dir, was noch fehlt."
            )
        }
        state.projects.forEach { p ->
            Surface(
                shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clickable { vm.go(Screen.ProjectDetail(p.id)) },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Muted(ProjectLogic.listLine(p))
                }
            }
        }

        if (!adding) {
            if (vm.trialMode) Muted("Im Probemodus kannst du dich umsehen; neue Projekte werden nicht angelegt, damit die Liste deines Kindes sauber bleibt.")
            BigButton("➕ Neues Projekt", Purple, enabled = !vm.trialMode) { adding = true }
        } else {
            AccentCard(Purple, "Neues Projekt", "🗂️") {
                OutlinedTextField(
                    title, { title = it },
                    label = { Text("Titel, z. B. „Referat Vulkane“") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("projectTitle"),
                )
                Muted("Fach (wenn es zu einem gehört)")
                // Nochmal antippen wählt das Fach wieder ab – ein AG-Projekt braucht keins.
                SubjectChips(Logic.knownSubjects(state), listOf(subject)) { subject = if (subject == it) "" else it }
                BigButton("Anlegen", Purple, enabled = title.isNotBlank()) {
                    ProjectLogic.newProject(Logic.newId(), title, subject, vm.today())?.let { project ->
                        vm.store.update { ProjectLogic.addProject(it, project) }
                        adding = false; title = ""; subject = ""
                        vm.go(Screen.ProjectDetail(project.id))
                    }
                }
                TextButton(onClick = { adding = false }) { Text("Abbrechen") }
            }
        }
    }
}

@Composable
fun ProjectDetail(vm: AppVm, state: AppState, id: String) {
    val project = ProjectLogic.find(state, id)
    if (project == null) {
        Page(vm, "Projekt") { Muted("Dieses Projekt wurde gelöscht.") }
        return
    }
    val context = LocalContext.current
    // Getippt wird in eine Arbeitskopie; in die Datei kommt sie erst beim Verlassen des Feldes,
    // per „Speichern“ oder vor einer KI-Anfrage – nicht bei jedem Tastendruck.
    var notes by rememberSaveable(id) { mutableStateOf(project.notes) }
    var openOutput by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var notesHint by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun save(text: String = notes) = vm.store.update { ProjectLogic.setNotes(it, id, text) }
    fun append(extra: String) { notes = ProjectLogic.appendNote(notes, extra); save() }

    // Auch der Zurück-Pfeil verlässt das Feld: Ungespeichertes dann noch sichern.
    val latestNotes by rememberUpdatedState(notes)
    DisposableEffect(id) { onDispose { save(latestNotes) } }

    fun readPhoto(jpeg: ByteArray) = vm.ai("Der Lernfuchs liest dein Foto …") {
        val result = vm.lern.tutor.ask(
            state.profile, ProjectLogic.photoPrompt(project, state.profile),
            Schema.obj("text" to Schema.str), PhotoText.serializer(), listOf(jpeg),
        )
        val text = ProjectLogic.cleanText(result.text)
        if (text.isBlank()) throw TutorException("Auf dem Foto konnte ich nichts lesen. Versuch es mit mehr Licht und näher dran.")
        append(text)
    }

    fun generate(kind: DocKind) {
        if (kind.needsNotes && notes.isBlank()) { notesHint = true; return }
        save()
        val prompt = ProjectLogic.prompt(kind, project.copy(notes = notes), state.profile)
        vm.ai(kind.wait) {
            val text = ProjectLogic.cleanText(vm.lern.tutor.askText(state.profile, prompt))
            if (text.isBlank()) throw TutorException("Der Lernfuchs hat nichts geantwortet. Versuch es bitte noch einmal.")
            val output = ProjectOutput(Logic.newId(), kind.key, text, vm.today().toString())
            vm.store.update { ProjectLogic.addOutput(it, id, output) }
            openOutput = output.id
        }
    }

    // Das Foto liegt nur kurz im Cache und wird nach dem Verkleinern sofort gelöscht.
    val photoFile = remember { File(context.cacheDir, "camera").apply { mkdirs() }.resolve("projekt.jpg") }
    val photoUri = remember {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile) }.getOrNull()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val jpeg = if (ok && photoUri != null) loadDownscaledJpeg(context, photoUri) else null
        photoFile.delete()
        if (jpeg != null) readPhoto(jpeg) else if (ok) vm.error = "Das Foto konnte nicht gelesen werden."
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val jpeg = loadDownscaledJpeg(context, uri)
            if (jpeg != null) readPhoto(jpeg) else vm.error = "Das Foto konnte nicht gelesen werden."
        }
    }

    Page(vm, "Projekt") {
        Text(project.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Muted(listOf(project.subject, "angelegt am ${ProjectLogic.shortDate(project.created)}").filter { it.isNotBlank() }.joinToString(" · "))

        AccentCard(Blue, "Das habe ich schon", "✏️") {
            OutlinedTextField(
                notes, { notes = it },
                label = { Text("Stichpunkte, Texte, Gliederung …") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp).testTag("projectNotes")
                    .onFocusChanged { if (!it.isFocused) save() },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MicButton(vm) { append(it) }
                OutlinedButton(onClick = { save() }, enabled = notes != project.notes) { Text("Speichern") }
                Muted(if (notes == project.notes) "Gespeichert ✓" else "Noch nicht gespeichert")
            }
            SectionTitle("📷 Foto hinzufügen")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        runCatching { camera.launch(photoUri!!) }.onFailure { vm.error = "Keine Kamera-App gefunden." }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("📷 Foto machen") }
                OutlinedButton(
                    onClick = {
                        runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            .onFailure { vm.error = "Die Galerie lässt sich nicht öffnen." }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("🖼️ Aus Galerie") }
            }
            Muted("Fotografiere handschriftliche Notizen oder ein Arbeitsblatt – der Lernfuchs schreibt den Text ab und hängt ihn an deine Notizen. Das Foto wird nicht gespeichert.")
        }

        AccentCard(Orange, "Coach", "🧭") {
            Muted("Der Lernfuchs sagt dir ehrlich, was noch fehlt, stellt dir Fragen und nennt deine nächsten drei Schritte. Die Arbeit machst du selbst.")
            BigButton(DocKind.COACH.label, Orange) { generate(DocKind.COACH) }
        }

        AccentCard(Purple, "Dokument erzeugen", "✨") {
            Muted("Aus deinen Notizen. Jedes Mal entsteht eine neue Fassung, die alten bleiben erhalten.")
            DocKind.documents.forEach { kind ->
                OutlinedButton(onClick = { generate(kind) }, modifier = Modifier.fillMaxWidth()) { Text(kind.button) }
            }
        }

        SectionTitle("Meine Dokumente (${project.outputs.size})")
        if (project.outputs.isEmpty()) Muted("Noch keine – erzeuge oben dein erstes Dokument.")
        project.outputs.forEach { o ->
            OutputCard(vm, project, o, open = openOutput == o.id) { openOutput = if (openOutput == o.id) null else o.id }
        }

        TextButton(onClick = { confirmDelete = true }) { Text("🗑️ Projekt löschen", color = Red) }
    }

    if (notesHint) AlertDialog(
        onDismissRequest = { notesHint = false },
        confirmButton = { TextButton(onClick = { notesHint = false }) { Text("OK") } },
        title = { Text("Erst deine Notizen") },
        text = { Text("Schreib zuerst auf, was du schon hast – daraus macht der Lernfuchs das Dokument. Wenn du nicht weißt, wie du anfangen sollst, frag den Coach.") },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                vm.store.update { ProjectLogic.removeProject(it, id) }
                vm.back()
            }) { Text("Ja, löschen", color = Red) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        title = { Text("Projekt löschen?") },
        text = { Text("„${project.title}“ wird mit allen Notizen und Dokumenten gelöscht. Das lässt sich nicht rückgängig machen.") },
    )
}

/** Ein erzeugtes Dokument: Kopfzeile zum Auf- und Zuklappen, darunter Text, Teilen und Löschen. */
@Composable
private fun OutputCard(vm: AppVm, project: Project, o: ProjectOutput, open: Boolean, toggle: () -> Unit) {
    val context = LocalContext.current
    Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ProjectLogic.outputTitle(project, o), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (open) "▲" else "▼")
            }
            if (open) {
                SelectionContainer { Text(o.text) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        runCatching {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, ProjectLogic.shareSubject(project, o))
                                .putExtra(Intent.EXTRA_TEXT, ProjectLogic.shareText(project, o))
                            context.startActivity(Intent.createChooser(send, "Dokument teilen"))
                        }.onFailure { vm.error = "Teilen ist auf diesem Gerät nicht möglich." }
                    }) { Text("📤 Teilen") }
                    TextButton(onClick = { vm.store.update { ProjectLogic.removeOutput(it, project.id, o.id) } }) {
                        Text("Löschen", color = Red)
                    }
                }
            }
        }
    }
}
