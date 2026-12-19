package com.senplo.plocare.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.shared.R
import org.koin.mp.KoinPlatform
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** WorkManager keeps the daily check across restarts of the phone. */
internal class AndroidReminderScheduler(private val context: Context) : ReminderScheduler {
    override fun start() {
        val now = ZonedDateTime.now()
        val todayAtCheck = now.with(CHECK_TIME)
        val next = if (todayAtCheck > now) todayAtCheck else todayAtCheck.plusDays(1)
        val request = PeriodicWorkRequestBuilder<ReplacementReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun stop() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        NotificationManagerCompat.from(context).cancelAll()
    }
}

/**
 * Reads the purifiers again, because the replacement days move with the use, and shows what is due. Offline it uses
 * the days that the app saw last.
 */
internal class ReplacementReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = KoinPlatform.getKoin()
        val reminders = koin.getOrNull<ReplacementReminders>() ?: return Result.success()
        val api = koin.getOrNull<PloCareApi>() ?: return Result.success()
        if (api.sessions.current() == null) {
            reminders.clear()
            return Result.success()
        }
        // The system can run a delayed check at night.
        if (LocalTime.now().hour !in QUIET_HOURS_END until QUIET_HOURS_START) return Result.retry()
        try {
            reminders.update(PurifierServer(api).load())
        } catch (e: ApiException) {
            // An ended session has cleared the plan, so nothing of it is shown.
            if (api.sessions.current() == null) return Result.success()
        }
        val notifications = NotificationManagerCompat.from(applicationContext)
        if (!notifications.areNotificationsEnabled()) return Result.success()
        val due = reminders.due()
        if (due.isEmpty()) return Result.success()
        createChannel()
        due.forEach { show(notifications, it) }
        reminders.markSent()
        return Result.success()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "필터 교체 알림", NotificationManager.IMPORTANCE_DEFAULT)
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun show(notifications: NotificationManagerCompat, notification: ReplacementNotification) {
        val open = applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let {
            PendingIntent.getActivity(applicationContext, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val content = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_water)
            .setContentTitle(notification.title)
            .setContentText(notification.text.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            notifications.notify(notification.purifierId, NOTIFICATION_ID, content)
        } catch (_: SecurityException) {
            // The user took the permission away after the check above.
        }
    }
}

private val CHECK_TIME: LocalTime = LocalTime.of(10, 0)
private const val QUIET_HOURS_END = 8
private const val QUIET_HOURS_START = 21
private const val WORK_NAME = "filter-replacement-reminders"
private const val CHANNEL_ID = "filter-replacement"
private const val NOTIFICATION_ID = 1
