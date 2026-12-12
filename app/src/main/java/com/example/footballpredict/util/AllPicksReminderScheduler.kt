package com.example.footballpredict.util

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.footballpredict.MainActivity
import com.example.footballpredict.R
import com.example.footballpredict.data.settings.AppSettings

enum class KickoffPhase {
    UPCOMING,
    IN_WINDOW,
    CLOSED_GET_ALL_PICKS,
    ALL_PICKS_LOCKED
}

data class KickoffCountdownState(
    val phase: KickoffPhase,
    val headline: String,
    val subtitle: String,
    val timerText: String
)

object AllPicksReminderScheduler {

    const val TWO_HOURS_MS: Long = 2L * 60L * 60L * 1000L
    const val CHANNEL_ID: String = "unbeaten_all_picks_heads_up"
    const val EXTRA_MATCHWEEK: String = "extra_matchweek"

    private const val PREFS_NAME = "unbeaten_matchday_alerts"
    private const val KEY_SENT_PREFIX = "sent_all_picks_alert_mw_"
    private const val KEY_LOCKED_PREFIX = "locked_all_picks_mw_"
    private const val KEY_SCHEDULED_MW = "scheduled_matchweek"
    private const val KEY_SCHEDULED_KICKOFF = "scheduled_first_kickoff_ms"
    private const val NOTIFICATION_BASE_ID = 42000

    fun computeCountdownState(
        firstKickoffMillis: Long,
        nowMillis: Long,
        isAdminLocked: Boolean,
        matchweek: Int
    ): KickoffCountdownState {
        if (isAdminLocked) {
            return KickoffCountdownState(
                phase = KickoffPhase.ALL_PICKS_LOCKED,
                headline = "All Picks Received • Game #$matchweek Locked",
                subtitle = "Predictions are locked in. Follow live results in Standings!",
                timerText = "LOCKED"
            )
        }
        val closeMillis = firstKickoffMillis + TWO_HOURS_MS
        return when {
            nowMillis < firstKickoffMillis -> {
                val remaining = (firstKickoffMillis - nowMillis).coerceAtLeast(0L)
                KickoffCountdownState(
                    phase = KickoffPhase.UPCOMING,
                    headline = "Kickoff Countdown • Game #$matchweek",
                    subtitle = "First match starts soon — lock & send your picks before kickoff!",
                    timerText = formatDuration(remaining)
                )
            }
            nowMillis < closeMillis -> {
                val remainingUntilAlert = (closeMillis - nowMillis).coerceAtLeast(0L)
                KickoffCountdownState(
                    phase = KickoffPhase.IN_WINDOW,
                    headline = "First Match Underway • All Picks Alert Soon",
                    subtitle = "You'll get a notification in ${formatDuration(remainingUntilAlert)} to grab All Picks from Admin.",
                    timerText = formatDuration(remainingUntilAlert)
                )
            }
            else -> {
                KickoffCountdownState(
                    phase = KickoffPhase.CLOSED_GET_ALL_PICKS,
                    headline = "Predictions Closed! Go Get All Picks",
                    subtitle = "2 hours past first kickoff — visit the Admin to receive All Picks for Game #$matchweek.",
                    timerText = "CLOSED"
                )
            }
        }
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L)) / 1000L
        val days = totalSeconds / 86_400L
        val hours = (totalSeconds % 86_400L) / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (days > 0L) {
            String.format(java.util.Locale.US, "%dd %02dh %02dm", days, hours, minutes)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        }
    }

    fun hasNotificationBeenSent(context: Context, matchweek: Int): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("$KEY_SENT_PREFIX$matchweek", false)
    }

    fun markNotificationSent(context: Context, matchweek: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("$KEY_SENT_PREFIX$matchweek", true).apply()
    }

    fun markMatchweekLocked(context: Context, matchweek: Int, locked: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("$KEY_LOCKED_PREFIX$matchweek", locked).apply()
        if (locked) {
            cancel(context, matchweek)
        }
    }

    fun isMatchweekMarkedLocked(context: Context, matchweek: Int): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val persistedLocked = prefs.getBoolean("$KEY_LOCKED_PREFIX$matchweek", false)
        val liveLocked = AppSettings.isAdminLocked.value && AppSettings.activeMatchweek.value == matchweek
        return persistedLocked || liveLocked
    }

    fun resetForTesting(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    /**
     * Persists the active game's first kickoff timestamp and schedules a real background Android
     * system notification for 2 hours after the first match starts (or fires it immediately if
     * 2 hours have already elapsed). Survives app closure and device reboots.
     */
    fun scheduleOrTrigger(
        context: Context,
        matchweek: Int,
        firstKickoffMillis: Long,
        isAllPicksLocked: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (isAllPicksLocked || firstKickoffMillis <= 0L || matchweek <= 0) {
            if (isAllPicksLocked && matchweek > 0) {
                prefs.edit().putBoolean("$KEY_LOCKED_PREFIX$matchweek", true).apply()
            }
            cancel(appCtx, matchweek)
            return
        }

        // Persist schedule so BOOT_COMPLETED / cold start can always restore or trigger it
        prefs.edit()
            .putInt(KEY_SCHEDULED_MW, matchweek)
            .putLong(KEY_SCHEDULED_KICKOFF, firstKickoffMillis)
            .putBoolean("$KEY_LOCKED_PREFIX$matchweek", false)
            .apply()

        if (hasNotificationBeenSent(appCtx, matchweek)) {
            return
        }

        val triggerAt = firstKickoffMillis + TWO_HOURS_MS
        if (nowMillis >= triggerAt) {
            showNotificationIfNeeded(appCtx, matchweek)
            return
        }

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(appCtx, matchweek)
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms() -> {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
                else -> {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
            }
        }
    }

    /**
     * Re-checks persisted kickoff schedule on app launch, resume, or device boot so the system
     * notification fires reliably even after the app was closed or the phone restarted.
     */
    fun restoreOrTriggerPersistedSchedule(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val mw = prefs.getInt(KEY_SCHEDULED_MW, -1)
        val kickoff = prefs.getLong(KEY_SCHEDULED_KICKOFF, 0L)
        if (mw <= 0 || kickoff <= 0L) return
        val locked = isMatchweekMarkedLocked(appCtx, mw)
        scheduleOrTrigger(
            context = appCtx,
            matchweek = mw,
            firstKickoffMillis = kickoff,
            isAllPicksLocked = locked,
            nowMillis = nowMillis
        )
    }

    fun cancel(context: Context, matchweek: Int) {
        val appCtx = context.applicationContext
        if (matchweek > 0) {
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val pendingIntent = buildAlarmPendingIntent(appCtx, matchweek)
            runCatching { alarmManager?.cancel(pendingIntent) }
            runCatching { NotificationManagerCompat.from(appCtx).cancel(NOTIFICATION_BASE_ID + matchweek) }
        }
    }

    fun showNotificationIfNeeded(context: Context, matchweek: Int): Boolean {
        val appCtx = context.applicationContext
        if (matchweek <= 0) return false
        if (isMatchweekMarkedLocked(appCtx, matchweek)) {
            return false
        }
        if (hasNotificationBeenSent(appCtx, matchweek)) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appCtx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                return false
            }
        }

        ensureChannel(appCtx)

        val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            appCtx,
            NOTIFICATION_BASE_ID + matchweek,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val title = "⚽🔥 Whistle's Blown! Time for All Picks!"
        val shortBody = "Game #$matchweek predictions are closed — go receive All Picks from Admin!"
        val expandedBody = "2 hours have passed since Game #$matchweek kicked off and predictions are officially closed! " +
            "Head over to the Admin now to receive the All Picks sheet and follow every rival live! 🏆⚽"

        val notification = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_kickoff)
            .setColor(0xFF2B6CB0.toInt())
            .setContentTitle(title)
            .setContentText(shortBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 250L, 150L, 250L))
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(appCtx).notify(NOTIFICATION_BASE_ID + matchweek, notification)
            markNotificationSent(appCtx, matchweek)
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Matchday All Picks Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts you once when 2 hours have passed since the first match kickoff so you can collect All Picks from the Admin."
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 150L, 250L)
                enableLights(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(soundUri, audioAttrs)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildAlarmPendingIntent(context: Context, matchweek: Int): PendingIntent {
        val intent = Intent(context, AllPicksReminderReceiver::class.java).apply {
            action = "com.example.footballpredict.ACTION_ALL_PICKS_REMINDER_$matchweek"
            putExtra(EXTRA_MATCHWEEK, matchweek)
        }
        return PendingIntent.getBroadcast(
            context,
            NOTIFICATION_BASE_ID + matchweek,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class AllPicksReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val matchweek = intent.getIntExtra(AllPicksReminderScheduler.EXTRA_MATCHWEEK, AppSettings.activeMatchweek.value)
        AllPicksReminderScheduler.showNotificationIfNeeded(context, matchweek)
    }
}

class AllPicksReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                AllPicksReminderScheduler.restoreOrTriggerPersistedSchedule(context)
            }
        }
    }
}
