package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/**
 * Abschnitt im Lehrplan-Editor: Themen für [subject] aus einem Lehrplan-PDF, einer Adresse oder als
 * KI-Vorschlag holen. Das Ergebnis geht an [onTopics] (es wird dort ins Textfeld übernommen, nicht direkt gespeichert).
 */
@Composable
fun CurriculumImport(vm: AppVm, state: AppState, subject: String, onTopics: (String) -> Unit) {
}
