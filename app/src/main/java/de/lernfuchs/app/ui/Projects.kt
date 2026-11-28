package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/** Eigene Projekte (Referate, Präsentationen, AGs) als Dokumente ablegen. */
@Composable
fun Projects(vm: AppVm, state: AppState) {
    Page(vm, "Projekte") { Muted("Kommt gleich.") }
}

@Composable
fun ProjectDetail(vm: AppVm, state: AppState, id: String) {
    Page(vm, "Projekt") { Muted("Kommt gleich.") }
}
