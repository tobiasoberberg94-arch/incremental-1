package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/** Mündliches Abfragen: Der Lernfuchs liest Fragen vor, das Kind antwortet per Stimme oder Tastatur. */
@Composable
fun VoiceQuiz(vm: AppVm, state: AppState, speak: (String) -> Unit) {
    Page(vm, "Abfragen") { Muted("Kommt gleich.") }
}

/** Schriftlicher Vokabeltest aus den Karteikarten eines Fachs. */
@Composable
fun VocabTest(vm: AppVm, state: AppState) {
    Page(vm, "Vokabeltest") { Muted("Kommt gleich.") }
}
