package de.lernfuchs.app.ui

import androidx.compose.runtime.Composable
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState

/** Elternbereich: iCal-Adressen (IServ, Familienkalender) verwalten und abgleichen. */
@Composable
fun CalendarSettings(vm: AppVm, state: AppState) {
    Page(vm, "Kalender") { Muted("Kommt gleich.") }
}

/** Karte auf dem Startbildschirm mit den nächsten Terminen. Zeigt nichts, wenn es keine gibt. */
@Composable
fun HomeEvents(vm: AppVm, state: AppState) {
}
