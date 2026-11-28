package de.lernfuchs.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CurriculumException
import de.lernfuchs.app.data.CurriculumFetch
import de.lernfuchs.app.data.CurriculumLogic
import de.lernfuchs.app.data.CurriculumResult
import kotlinx.coroutines.withContext

/** Hinweis unter den Knöpfen: Anmerkung der KI ([bad] = es wurde nichts übernommen) und/oder Kennzeichnung als Vorschlag. */
private data class ImportHint(val text: String, val bad: Boolean = false, val suggestion: Boolean = false)

/**
 * Abschnitt im Lehrplan-Editor: Themen für [subject] aus einem Lehrplan-PDF, einer Adresse oder als
 * KI-Vorschlag holen. Das Ergebnis geht an [onTopics] (es wird dort ins Textfeld übernommen, nicht direkt gespeichert).
 */
@Composable
fun CurriculumImport(vm: AppVm, state: AppState, subject: String, onTopics: (String) -> Unit) {
    val context = LocalContext.current
    var url by rememberSaveable { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var hint by remember(subject) { mutableStateOf<ImportHint?>(null) }

    /** Fragt die KI (mit dem von [document] gelieferten PDF bzw. ohne = Vorschlag) und übernimmt das Ergebnis. */
    fun importWith(document: (suspend () -> ByteArray)?) {
        hint = null
        vm.ai("Der Lernfuchs liest den Lehrplan …") {
            try {
                val pdf = document?.invoke()
                val prompt =
                    if (pdf != null) CurriculumLogic.documentPrompt(state.profile, subject)
                    else CurriculumLogic.suggestionPrompt(state.profile, subject)
                val result = vm.lern.tutor.ask(state.profile, prompt, CurriculumLogic.schema, CurriculumResult.serializer(), pdf = pdf)
                val outcome = CurriculumLogic.outcome(result, state.profile, subject)
                outcome.text?.let(onTopics)
                hint = ImportHint(outcome.hint, bad = outcome.text == null, suggestion = pdf == null && outcome.text != null)
            } catch (e: CurriculumException) {
                hint = ImportHint(e.message.orEmpty(), bad = true)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importWith {
            withContext(CurriculumFetch.io) {
                val bytes = try {
                    context.contentResolver.openInputStream(uri)?.use { CurriculumLogic.readLimited(it) }
                } catch (e: CurriculumException) {
                    throw e
                } catch (e: Exception) {
                    null
                } ?: throw CurriculumException("Die Datei konnte nicht gelesen werden.")
                CurriculumLogic.checkPdf(bytes)
            }
        }
    }

    SectionTitle("Themen aus dem Lehrplan holen")
    Muted(
        "Den Lehrplan (Kerncurriculum) für $subject gibt es meist als PDF auf dem Bildungsserver deines Bundeslandes oder " +
            "auf der Internetseite der Schule. Der Lernfuchs sucht darin die Themen für Klasse ${state.profile.grade} heraus.",
    )
    OutlinedButton(
        onClick = {
            runCatching { picker.launch(arrayOf("application/pdf")) }
                .onFailure { vm.error = "Auf diesem Gerät gibt es keine App zum Auswählen von Dateien." }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("📄 Lehrplan-PDF auswählen") }

    OutlinedTextField(
        url, { url = it; urlError = null },
        label = { Text("Adresse des Lehrplan-PDFs (https://…)") },
        singleLine = true,
        isError = urlError != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().testTag("curriculumurl"),
    )
    urlError?.let { Text(it, color = Red) }
    OutlinedButton(
        onClick = {
            // Die Adresse wird geprüft, bevor irgendetwas abgerufen wird.
            try {
                val address = CurriculumLogic.normalizeUrl(url)
                importWith { CurriculumFetch.load(address) }
            } catch (e: CurriculumException) {
                urlError = e.message
            }
        },
        enabled = url.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("🔗 Von Adresse laden") }

    OutlinedButton(onClick = { importWith(null) }, modifier = Modifier.fillMaxWidth()) { Text("✨ Vorschlag vom Lernfuchs") }

    hint?.let { h ->
        if (h.suggestion) Text("⚠️ ${CurriculumLogic.SUGGESTION_HINT}.", color = Orange)
        if (h.text.isNotEmpty()) {
            if (h.bad) Text("⚠️ ${h.text}", color = Red) else Muted("ℹ️ ${h.text}")
        }
        if (!h.bad) Muted("Die Themen stehen jetzt oben im Feld – ansehen, bei Bedarf ändern und dann speichern.")
    }
    Muted(
        "Ein ausgewähltes oder geladenes PDF wird nur zur Auswertung an die KI geschickt und nicht gespeichert. " +
            "Der Vorschlag ohne Dokument stammt aus dem Wissen der KI, nicht aus dem amtlichen Lehrplan.",
    )
}
