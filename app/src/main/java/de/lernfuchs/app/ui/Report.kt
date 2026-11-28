package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/** Zusätzliche Einträge im Elternbereich. */
@Composable
fun ParentExtras(vm: AppVm, state: AppState) {
}

@Composable
fun CurriculumEditor(vm: AppVm, state: AppState) {
    Page(vm, "Lehrplan") { Muted("Kommt gleich.") }
}

@Composable
fun DailyReport(vm: AppVm, state: AppState) {
    Page(vm, "Tagesbericht") { Muted("Kommt gleich.") }
}
