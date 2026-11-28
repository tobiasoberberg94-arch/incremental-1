package de.lernfuchs.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import de.lernfuchs.app.LernApp
import de.lernfuchs.app.MainActivity
import de.lernfuchs.app.R
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.CalendarSync
import de.lernfuchs.app.data.Ics
import de.lernfuchs.app.data.Logic
import de.lernfuchs.app.data.ReportSender
import de.lernfuchs.app.data.Settings
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object Reminders {
    private const val WORK = "daily-reminder"
    private const val CHANNEL = "lernen"
    private const val REPORT_WORK = "daily-report"

    fun schedule(context: Context, settings: Settings) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        scheduleReport(wm, settings)
        if (!settings.remindersOn) { wm.cancelUniqueWork(WORK); return }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(settings.reminderHour, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Abendlicher Versand des Tagesberichts an die hinterlegte Adresse – nur mit Netz, nur wenn eine Adresse gesetzt ist. */
    private fun scheduleReport(wm: WorkManager, settings: Settings) {
        if (!ReportSender.validUrl(settings.reportWebhook)) { wm.cancelUniqueWork(REPORT_WORK); return }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(settings.reportHour, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<ReportWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(REPORT_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Text der Tages-Erinnerung, oder null, wenn es heute nichts zu sagen gibt. */
    fun message(state: AppState, today: LocalDate): String? {
        val parts = mutableListOf<String>()
        val open = Logic.sessionQueue(state, today).size
        if (open > 0) parts += "$open Karten warten heute auf dich."
        if (state.quiz.isNotEmpty() && Logic.todaysAnswer(state, today) == null) parts += "Das Quiz des Tages ist noch offen."
        Logic.nextExam(state, today)?.let { exam ->
            val days = Logic.daysUntil(exam.date, today)
            if (days in 0..7) parts += when (days) {
                0L -> "Heute ist ${exam.subject}-Arbeit – viel Erfolg!"
                1L -> "Morgen ist ${exam.subject}-Arbeit."
                else -> "In $days Tagen ist ${exam.subject}-Arbeit – Zeit für eine Probearbeit."
            }
        }
        // Termine von heute aus den importierten Kalendern kurz mit nennen.
        Ics.todayLine(state, today)?.let { parts += it }
        return parts.joinToString(" ").ifEmpty { null }
    }

    fun notify(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = NotificationManagerCompat.from(context)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lern-Erinnerungen", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        nm.notify(
            1,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Lernfuchs")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as LernApp
        // Erst die Kalender auffrischen (doWork läuft schon im Hintergrund); ohne Netz bleibt es beim alten Stand.
        if (app.store.state.value.settings.calendarUrls.isNotEmpty()) {
            runCatching { runBlocking { CalendarSync.sync(app.store, LocalDate.now()) } }
        }
        Reminders.message(app.store.state.value, LocalDate.now())?.let { Reminders.notify(app, it) }
        return Result.success()
    }
}

class ReportWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as LernApp
        // Ein fehlgeschlagener Versand wird nicht nachgeholt – morgen kommt der nächste Bericht.
        ReportSender.send(app.store.state.value, LocalDate.now())
        return Result.success()
    }
}
