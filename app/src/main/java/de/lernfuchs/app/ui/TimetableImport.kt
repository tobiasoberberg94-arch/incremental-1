package de.lernfuchs.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.ai.Schema
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.TimetableDraft
import de.lernfuchs.app.data.TimetableLogic
import de.lernfuchs.app.data.TimetableScan
import de.lernfuchs.app.data.WEEKDAYS
import java.io.File

private val TimetableSchema = Schema.obj(
    "days" to Schema.arr(Schema.obj("day" to Schema.str, "subjects" to Schema.arr(Schema.str))),
    "note" to Schema.str,
)

/**
 * Aufgenommene Stundenplan-Fotos (JPEG). Sie bleiben nur bis zum Auswerten im Arbeitsspeicher und werden nie
 * gespeichert. Als eigenes Objekt, damit Tests ohne Kamera ein Foto einlegen können.
 */
internal object TimetablePhotos {
    val pages = mutableStateListOf<ByteArray>()
}

/** Abschnitt im Stundenplan-Editor: Stundenplan fotografieren und von der KI einlesen lassen. */
@Composable
fun TimetablePhotoImport(vm: AppVm, state: AppState) {
    val context = LocalContext.current
    val photos = TimetablePhotos.pages
    var draft by remember { mutableStateOf<TimetableDraft?>(null) }
    var notice by remember { mutableStateOf("") }

    val photoFile = remember { File(context.cacheDir, "camera").apply { mkdirs() }.resolve("stundenplan.jpg") }
    val photoUri = remember {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile) }.getOrNull()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && photoUri != null) loadDownscaledJpeg(context, photoUri)?.let(photos::add)
        photoFile.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        uris.forEach { uri -> loadDownscaledJpeg(context, uri)?.let(photos::add) }
    }
    // Seite verlassen → Fotos weg.
    DisposableEffect(Unit) { onDispose { photos.clear() } }

    AccentCard(Blue, "Stundenplan fotografieren", "📷") {
        Muted("Fotografiere den Stundenplan (oder nimm einen Screenshot, z. B. aus IServ oder Untis). Der Lernfuchs liest die Fächer ab – du prüfst das Ergebnis, bevor es übernommen wird.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { runCatching { camera.launch(photoUri!!) }.onFailure { vm.error = "Keine Kamera-App gefunden." } },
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
        if (photos.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${photos.size} ${if (photos.size == 1) "Foto" else "Fotos"} bereit", Modifier.weight(1f))
                TextButton(onClick = { photos.clear() }) { Text("Fotos entfernen") }
            }
            BigButton("Stundenplan einlesen", Blue) {
                vm.ai("Der Lernfuchs liest den Stundenplan …") {
                    val scan = vm.lern.tutor.ask(state.profile, TimetableLogic.prompt(), TimetableSchema, TimetableScan.serializer(), photos.toList())
                    photos.clear()
                    notice = ""
                    draft = TimetableLogic.interpret(scan)
                }
            }
        }
        Muted("Das Foto wird nur zum Auswerten an die KI geschickt und nicht in der App gespeichert.")
        if (notice.isNotBlank()) Muted(notice)
    }

    draft?.let { d ->
        AccentCard(if (d.isEmpty) Orange else Green, "Erkannter Stundenplan", "🗓️") {
            if (d.isEmpty) {
                Text("Daraus konnte ich keinen Stundenplan lesen. Versuch es mit einem schärferen Foto bei gutem Licht.")
            } else {
                TimetableLogic.previewLines(d).forEach { Text(it) }
                val missing = WEEKDAYS.filterIndexed { i, _ -> i + 1 !in d.days }
                if (missing.isNotEmpty()) Muted("Nichts erkannt für: ${missing.joinToString(", ")} – diese Tage bleiben, wie sie sind.")
            }
            if (d.unknown.isNotEmpty()) Muted("Nicht zugeordnet: ${d.unknown.joinToString(", ")}")
            if (d.note.isNotBlank()) Muted("Hinweis: ${d.note}")
            if (!d.isEmpty) {
                BigButton("Übernehmen", Green) {
                    vm.store.update { it.copy(timetable = TimetableLogic.merge(it.timetable, d)) }
                    notice = "✅ Stundenplan übernommen (${d.days.size} ${if (d.days.size == 1) "Tag" else "Tage"}). Unten kannst du nachbessern."
                    draft = null
                }
            }
            TextButton(onClick = { draft = null }) { Text("Verwerfen") }
        }
    }
}
