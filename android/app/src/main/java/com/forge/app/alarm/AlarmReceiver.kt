package com.forge.app.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.forge.app.R
import com.forge.app.SplashActivity

/**
 * Rings an alarm (and its snoozes), runs the "are you awake?" check and the bedtime reminder,
 * and books every alarm again after a reboot, an update or a clock change.
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_RING = "com.forge.app.alarm.RING"
        const val ACTION_AWAKE_CHECK = "com.forge.app.alarm.AWAKE_CHECK"
        const val ACTION_AWAKE_OK = "com.forge.app.alarm.AWAKE_OK"
        const val ACTION_BEDTIME = "com.forge.app.alarm.BEDTIME"
        private const val CHANNEL_AWAKE = "forge_awake_check"
        private const val CHANNEL_BEDTIME = "forge_bedtime"
        const val NOTIF_AWAKE = 7420
        const val NOTIF_BEDTIME = 7421
        const val NOTIF_SNOOZED = 7422

        fun channels(c: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_AWAKE) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_AWAKE, "Are you awake?", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Checks you're still up after an alarm; the alarm rings again if you don't answer"
                })
            }
            if (nm.getNotificationChannel(CHANNEL_BEDTIME) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_BEDTIME, "Bedtime", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When to go to bed for the sleep you're aiming for"
                })
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_RING -> {
                val id = intent.getIntExtra(AlarmStore.EXTRA_ID, -1)
                if (id < 0) return
                val again = intent.getBooleanExtra(AlarmStore.EXTRA_AGAIN, false)
                if (!again) AlarmStore.afterRing(context, id)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIF_SNOOZED)
                nm.cancel(NOTIF_AWAKE)
                val ring = Intent(context, AlarmService::class.java)
                    .putExtra(AlarmStore.EXTRA_ID, id)
                    .putExtra(AlarmStore.EXTRA_SNOOZES, intent.getIntExtra(AlarmStore.EXTRA_SNOOZES, 0))
                try {
                    ContextCompat.startForegroundService(context, ring)
                } catch (_: Exception) {
                    // Couldn't start the ringer: at least show the mission.
                    context.startActivity(
                        Intent(context, AlarmActivity::class.java).putExtra(AlarmStore.EXTRA_ID, id)
                            .putExtra(AlarmStore.EXTRA_SNOOZES, intent.getIntExtra(AlarmStore.EXTRA_SNOOZES, 0))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            ACTION_AWAKE_CHECK -> {
                val id = intent.getIntExtra(AlarmStore.EXTRA_ID, -1)
                if (id < 0) return
                channels(context)
                val ok = PendingIntent.getBroadcast(
                    context, 7430 + id, Intent(context, AlarmReceiver::class.java).setAction(ACTION_AWAKE_OK).putExtra(AlarmStore.EXTRA_ID, id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val n = NotificationCompat.Builder(context, CHANNEL_AWAKE)
                    .setSmallIcon(R.drawable.ic_alarm)
                    .setContentTitle("Still up?")
                    .setContentText("Tap \"I'm up\" in the next 2 minutes, or the alarm rings again.")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setTimeoutAfter(2 * 60_000L)
                    .setContentIntent(ok)
                    .addAction(0, "I'm up", ok)
                    .setAutoCancel(true)
                    .build()
                try {
                    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_AWAKE, n)
                } catch (_: Exception) {}
                AlarmStore.scheduleReRing(context, id)
            }
            ACTION_AWAKE_OK -> {
                val id = intent.getIntExtra(AlarmStore.EXTRA_ID, -1)
                AlarmStore.cancelReRing(context, id)
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_AWAKE)
            }
            ACTION_BEDTIME -> {
                channels(context)
                val (a, bed) = AlarmStore.bedtimeFor(context) ?: return
                val open = PendingIntent.getActivity(
                    context, 7440, Intent(context, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val hours = AlarmStore.span(AlarmStore.sleepMinutes(context) * 60_000L)
                val n = NotificationCompat.Builder(context, CHANNEL_BEDTIME)
                    .setSmallIcon(R.drawable.ic_alarm)
                    .setContentTitle("Bed at ${AlarmUi.time(context, bed)}")
                    .setContentText("That's $hours before your ${AlarmUi.time(context, a.hour, a.minute)} alarm. Start winding down.")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                try {
                    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_BEDTIME, n)
                } catch (_: Exception) {}
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" -> AlarmStore.rescheduleAll(context)
        }
    }
}
