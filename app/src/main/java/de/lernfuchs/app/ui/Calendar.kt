package de.lernfuchs.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CalendarException
import de.lernfuchs.app.data.CalendarSync
import de.lernfuchs.app.data.Ics
import de.lernfuchs.app.data.Logic
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Elternbereich: iCal-Adressen (IServ, Familienkalender) verwalten und abgleichen. */
@Composable
fun CalendarSettings(vm: AppVm, state: AppState) {
    var input by rememberSaveable { mutableStateOf("") }
    var inputError by rememberSaveable { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<Ics.SyncReport?>(null) }
    val urls = state.settings.calendarUrls

    Page(vm, "Kalender") {
        Muted(
            "Hier kannst du Kalender einbinden, z. B. den Schulkalender aus IServ mit den Klassenarbeitsterminen und euren " +
                "Familienkalender. Kopiere dazu in IServ bzw. in eurem Kalender-Dienst die iCal- oder Abo-Adresse des Kalenders " +
                "und füge sie hier ein. Die nächsten Termine stehen dann auf dem Startbildschirm, erkannte Klassenarbeiten " +
                "werden automatisch eingetragen.",
        )

        SectionTitle("Hinterlegte Kalender")
        if (urls.isEmpty()) Muted("Noch keine Adresse eingetragen.")
        urls.forEach { url ->
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(url.removePrefix("https://"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val error = report?.errors?.get(url)
                        if (error != null) Text("⚠️ $error", color = Red)
                        else Muted(termine(Ics.countEvents(state.events.filter { it.source == url })))
                    }
                    TextButton(onClick = {
                        // Mit der Adresse verschwinden ihre Termine und die daraus eingetragenen, noch bevorstehenden Klassenarbeiten.
                        vm.store.update { s -> Ics.removeSource(s, url, vm.today()) }
                    }) { Text("Entfernen", color = Red) }
                }
            }
        }

        if (urls.isNotEmpty()) Muted("Beim Entfernen verschwinden auch die Termine dieses Kalenders und die daraus automatisch eingetragenen, noch bevorstehenden Klassenarbeiten.")

        SectionTitle("Kalender hinzufügen")
        OutlinedTextField(
            input, { input = it; inputError = null },
            label = { Text("iCal-Adresse (https://…)") },
            singleLine = true,
            isError = inputError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().testTag("calurl"),
        )
        inputError?.let { Text(it, color = Red) }
        BigButton("Hinzufügen", Purple, enabled = input.isNotBlank()) {
            try {
                val url = CalendarSync.normalizeUrl(input)
                if (url in urls) throw CalendarException("Diese Adresse ist schon eingetragen.")
                vm.store.update { it.copy(settings = it.settings.copy(calendarUrls = it.settings.calendarUrls + url)) }
                input = ""
            } catch (e: CalendarException) {
                inputError = e.message
            }
        }

        SectionTitle("Abgleich")
        Muted(
            (if (state.settings.calendarSyncedAt.isEmpty()) "Noch nicht abgeglichen" else "Letzter Abgleich: ${syncedLabel(state.settings.calendarSyncedAt)}") +
                " · ${termine(Ics.countEvents(state.events))}",
        )
        report?.let { r ->
            if (r.newExams.isNotEmpty()) {
                val list = r.newExams.sortedBy { it.date }.joinToString(", ") { "${it.subject} am ${Logic.germanDate(it.date)}" }
                Text((if (r.newExams.size == 1) "1 Klassenarbeit" else "${r.newExams.size} Klassenarbeiten") + " neu eingetragen: $list")
            } else if (r.errors.size < urls.size) {
                Muted("Keine neuen Klassenarbeiten gefunden.")
            }
            if (r.removedExams > 0) {
                Muted(
                    if (r.removedExams == 1) "1 Klassenarbeit wurde entfernt, weil ihr Termin im Kalender verlegt oder gelöscht wurde."
                    else "${r.removedExams} Klassenarbeiten wurden entfernt, weil ihre Termine im Kalender verlegt oder gelöscht wurden.",
                )
            }
            if (r.errors.isNotEmpty()) {
                Text(
                    if (r.errors.size == 1) "Ein Kalender konnte nicht abgeglichen werden – seine bisherigen Termine bleiben erhalten."
                    else "${r.errors.size} Kalender konnten nicht abgeglichen werden – ihre bisherigen Termine bleiben erhalten.",
                    color = Red,
                )
            }
        }
        BigButton("Jetzt abgleichen", Purple, enabled = urls.isNotEmpty()) {
            vm.ai("Kalender wird abgeglichen …") { report = CalendarSync.sync(vm.store, vm.today()) }
        }

        Muted(
            "Die Adressen werden nur auf diesem Gerät gespeichert (und stehen in einem Backup, das du selbst exportierst). " +
                "Wer eine solche Adresse kennt, kann den Kalender lesen – gib sie also nicht weiter. " +
                "Abgeglichen wird hier von Hand, außerdem ab und zu beim Öffnen der App und vor der täglichen Erinnerung.",
        )
    }
}

private fun termine(n: Int) = if (n == 1) "1 Termin" else "$n Termine"

private fun syncedLabel(iso: String): String =
    runCatching { LocalDateTime.parse(iso).format(DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")) + " Uhr" }.getOrDefault(iso)

/** Karte auf dem Startbildschirm mit den nächsten Terminen. Zeigt nichts, wenn es keine gibt. */
@Composable
fun HomeEvents(vm: AppVm, state: AppState) {
    // Kalender im Hintergrund auffrischen, wenn der letzte Abgleich schon länger her ist (still, ohne Dialog).
    LaunchedEffect(Unit) { CalendarSync.syncIfStale(vm.store, vm.today()) }

    val today = vm.today()
    val events = Ics.upcoming(state, today)
    if (events.isEmpty()) return
    AccentCard(Purple, "Termine", "📅") {
        // Mehrtägige Termine stehen einmal da, mit ihrem Ende („Heute bis Fr 11.12.“).
        events.forEach { Text(Ics.label(it, today, Ics.lastDay(state, it))) }
    }
}
