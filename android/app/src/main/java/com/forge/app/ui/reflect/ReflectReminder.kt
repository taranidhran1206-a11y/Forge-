package com.forge.app.ui.reflect

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.forge.app.R
import com.forge.app.SplashActivity
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/** Today's reflection prompt, the same on every device (and on the website, reflect.js). */
object ReflectPrompts {
    val ALL = listOf(
        "What battle did you win today?",
        "Where did you waste ammo?",
        "What's your mission tomorrow?",
        "What fear did you face?",
        "What would your future self thank you for?",
        "What pattern are you stuck in?",
        "What distraction did you eliminate?",
        "Who did you help level up today?",
        "What skill did you sharpen?",
        "Where did you show discipline?",
        "What system broke down today?",
        "What did you learn the hard way?",
        "What's the one thing you must do tomorrow?",
        "Rate your focus today. Why?",
        "What's holding you back right now?"
    )

    fun today(): String = ALL[Calendar.getInstance().get(Calendar.DAY_OF_YEAR) % ALL.size]
}

/**
 * The daily reflection reminder: a notification at a time you choose (21:30 unless you change it), with
 * today's prompt. It stays quiet on days you've already reflected. Booked again after a reboot, an update
 * or a clock change, and each time it fires.
 */
object ReflectReminder {

    private const val PREFS = "forge_prefs"
    private const val KEY_ON = "reflect_reminder_on"
    private const val KEY_MIN = "reflect_reminder_min"
    private const val DEFAULT_MIN = 21 * 60 + 30
    private const val CHANNEL = "forge_reflect"
    private const val REQUEST = 7950
    const val NOTIF = 7951
    const val ACTION_REMIND = "com.forge.app.reflect.REMIND"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(c: Context) = prefs(c).getBoolean(KEY_ON, true)
    /** Minutes after midnight. */
    fun minuteOfDay(c: Context) = prefs(c).getInt(KEY_MIN, DEFAULT_MIN).coerceIn(0, 24 * 60 - 1)

    fun set(c: Context, on: Boolean, minuteOfDay: Int = minuteOfDay(c)) {
        prefs(c).edit().putBoolean(KEY_ON, on).putInt(KEY_MIN, minuteOfDay.coerceIn(0, 24 * 60 - 1)).apply()
        schedule(c)
    }

    /** "21:30 every day" or "Off", for Settings and Reflect. */
    fun line(c: Context): String = if (!isOn(c)) "Off" else "${clock(c, minuteOfDay(c))} every day"

    fun clock(c: Context, minuteOfDay: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
        }
        return android.text.format.DateFormat.getTimeFormat(c).format(cal.time)
    }

    /** The next time the reminder is due, after [now]. */
    fun nextAt(minuteOfDay: Int, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private fun pending(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c.applicationContext, REQUEST,
        Intent(c.applicationContext, Receiver::class.java).setAction(ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Books the next reminder, or cancels it when it's off. Safe to call any time. */
    fun schedule(c: Context) {
        val app = c.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(app)
        alarms.cancel(pi)
        if (!isOn(app)) return
        val at = nextAt(minuteOfDay(app))
        try {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {
            try { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (_: Exception) {}
        }
    }

    private fun channel(c: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily reflection", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A reminder at the time you chose to write today's reflection"
            })
        }
    }

    fun notify(c: Context) {
        channel(c)
        val open = PendingIntent.getActivity(
            c, REQUEST + 1,
            Intent(c, SplashActivity::class.java).putExtra(SplashActivity.EXTRA_TAB, SplashActivity.TAB_REFLECT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prompt = ReflectPrompts.today()
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_reflect)
            .setContentTitle("Time to reflect")
            .setContentText(prompt)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$prompt\nA few honest lines, +15 XP."))
            .setColor(0xFFE53935.toInt())
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF, n)
        } catch (_: Exception) {
            // Notifications turned off: nothing to show
        }
    }

    /** Fires the reminder (unless today's reflection is written) and books tomorrow's; rebooks after reboots. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext
            if (intent.action != ACTION_REMIND) {
                schedule(app)
                return
            }
            val result = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val repo = ForgeRepository(ForgeDatabase.getDatabase(app))
                    if (isOn(app) && repo.getReflectionForDate(repo.getTodayDate()) == null) notify(app)
                } catch (_: Exception) {
                } finally {
                    schedule(app)
                    result.finish()
                }
            }
        }
    }
}
