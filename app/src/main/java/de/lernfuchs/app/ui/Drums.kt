package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/** Schlagzeug-Noten verstehen und neue Übungen erzeugen (Musik-AG). */
@Composable
fun Drums(vm: AppVm, state: AppState) {
    Page(vm, "Schlagzeug") { Muted("Kommt gleich.") }
}
