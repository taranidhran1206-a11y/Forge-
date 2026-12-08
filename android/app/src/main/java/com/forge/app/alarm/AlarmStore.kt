package com.forge.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.forge.app.SplashActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Wake-up alarms you switch off with a mission (push-ups, squats, sums, scanning a code, typing,
 * memory, steps). Kept in prefs, scheduled with setAlarmClock. Also books snoozes, the bedtime
 * reminder and the "are you awake?" check.
 */
object AlarmStore {

    private const val PREFS = "forge_alarms"
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_PREVIEW = "alarm_preview"
    const val EXTRA_SNOOZES = "alarm_snoozes"
    const val EXTRA_AGAIN = "alarm_again"
    private const val REQUEST_BASE = 7400
    private const val REQUEST_SNOOZE = 7600
    private const val REQUEST_AWAKE = 7700
    private const val REQUEST_RERING = 7800
    private const val REQUEST_BEDTIME = 7900

    /** Missions, in the order the editor shows them. */
    val MISSIONS = listOf(
        "pushups" to "Push-ups", "squats" to "Squats", "steps" to "Steps", "scan" to "Scan a code",
        "type" to "Type it", "memory" to "Memory", "math" to "Sums"
    )

    data class Alarm(
        val id: Int,
        val hour: Int,
        val minute: Int,
        /** Calendar.DAY_OF_WEEK values; empty means ring once. */
        val days: Set<Int> = emptySet(),
        val enabled: Boolean = true,
        /** The mission: a key from [MISSIONS]. */
        val challenge: String = "pushups",
        /** Reps for push-ups and squats, steps for steps, sums for sums, rounds for memory. */
        val reps: Int = 15,
        val label: String = "",
        /** Alarm sound: a content URI, "" for the phone's default alarm, "silent" for vibration only. */
        val sound: String = "",
        val soundName: String = "",
        /** How loud, as a share of the phone's alarm volume. */
        val volume: Int = 85,
        /** Seconds to rise from quiet to full volume; 0 starts at full. */
        val rampSec: Int = 30,
        val vibrate: Boolean = true,
        /** Snooze length in minutes; 0 means no snooze. */
        val snoozeMin: Int = 0,
        val snoozeMax: Int = 2,
        /** Minutes after you switch it off to check you're still up; 0 for no check. */
        val awakeMin: Int = 0,
        /** For the scan mission: the code's value and what it's on. */
        val code: String = "",
        val codeLabel: String = ""
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("hour", hour).put("minute", minute)
            .put("days", JSONArray(days.sorted())).put("enabled", enabled)
            .put("challenge", challenge).put("reps", reps).put("label", label)
            .put("sound", sound).put("soundName", soundName).put("volume", volume).put("rampSec", rampSec)
            .put("vibrate", vibrate).put("snoozeMin", snoozeMin).put("snoozeMax", snoozeMax)
            .put("awakeMin", awakeMin).put("code", code).put("codeLabel", codeLabel)

        val challengeText: String
            get() = when (challenge) {
                "math" -> "$reps sums"
                "squats" -> "$reps squats"
                "steps" -> "$reps steps"
                "scan" -> "scan ${codeLabel.ifBlank { "your code" }}"
                "type" -> "type a line"
                "memory" -> "$reps memory rounds"
                else -> "$reps push-ups"
            }

        companion object {
            fun fromJson(o: JSONObject): Alarm {
                val d = o.optJSONArray("days") ?: JSONArray()
                val challenge = o.optString("challenge", "pushups")
                return Alarm(
                    o.getInt("id"), o.getInt("hour"), o.getInt("minute"),
                    (0 until d.length()).map { d.getInt(it) }.toSet(),
                    o.optBoolean("enabled", true), challenge,
                    o.optInt("reps", 15), o.optString("label", ""),
                    sound = o.optString("sound", ""), soundName = o.optString("soundName", ""),
                    volume = o.optInt("volume", 85), rampSec = o.optInt("rampSec", 30),
                    vibrate = o.optBoolean("vibrate", true), snoozeMin = o.optInt("snoozeMin", 0),
                    snoozeMax = o.optInt("snoozeMax", 2), awakeMin = o.optInt("awakeMin", 0),
                    code = o.optString("code", ""), codeLabel = o.optString("codeLabel", "")
                )
            }
        }
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(c: Context): List<Alarm> = try {
        val a = JSONArray(prefs(c).getString("alarms", "[]"))
        (0 until a.length()).map { Alarm.fromJson(a.getJSONObject(it)) }.sortedWith(compareBy({ it.hour }, { it.minute }))
    } catch (_: Exception) { emptyList() }

    fun get(c: Context, id: Int) = all(c).firstOrNull { it.id == id }

    private fun write(c: Context, list: List<Alarm>) {
        val a = JSONArray()
        list.forEach { a.put(it.toJson()) }
        prefs(c).edit().putString("alarms", a.toString()).apply()
    }

    fun newId(c: Context) = (all(c).maxOfOrNull { it.id } ?: 0) + 1

    fun save(c: Context, alarm: Alarm) {
        write(c, all(c).filter { it.id != alarm.id } + alarm)
        if (alarm.enabled) schedule(c, alarm) else cancel(c, alarm.id)
        scheduleBedtime(c)
    }

    fun delete(c: Context, id: Int) {
        cancel(c, id)
        write(c, all(c).filter { it.id != id })
        scheduleBedtime(c)
    }

    /** Next time this alarm rings, or null when it's off. */
    fun nextTrigger(alarm: Alarm, now: Long = System.currentTimeMillis()): Long? {
        if (!alarm.enabled) return null
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        if (alarm.days.isNotEmpty()) {
            var guard = 0
            while (cal.get(Calendar.DAY_OF_WEEK) !in alarm.days && guard++ < 8) cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    /** The soonest alarm that's on, with when it rings. */
    fun next(c: Context): Pair<Alarm, Long>? =
        all(c).mapNotNull { a -> nextTrigger(a)?.let { a to it } }.minByOrNull { it.second }

    private fun ringIntent(c: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        c, REQUEST_BASE + id,
        Intent(c, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_RING).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(c: Context, alarm: Alarm) {
        val at = nextTrigger(alarm) ?: return cancel(c, alarm.id)
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(
            c, REQUEST_BASE + 99, Intent(c, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ringIntent(c, alarm.id))
        } catch (_: SecurityException) {
            // Exact alarms switched off for Forge: still ring, a little less precisely.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ringIntent(c, alarm.id))
        }
    }

    fun cancel(c: Context, id: Int) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(ringIntent(c, id))
    }

    /** After a reboot, an update or a clock change. */
    fun rescheduleAll(c: Context) {
        all(c).forEach { if (it.enabled) schedule(c, it) else cancel(c, it.id) }
        scheduleBedtime(c)
    }

    /** A one-off alarm turns itself off once it has rung; a repeating one books the next day. */
    fun afterRing(c: Context, id: Int) {
        val a = get(c, id) ?: return
        if (a.days.isEmpty()) save(c, a.copy(enabled = false)) else { schedule(c, a); scheduleBedtime(c) }
    }

    private fun exact(c: Context, at: Long, pi: PendingIntent) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun broadcast(c: Context, request: Int, action: String, id: Int, extras: Intent.() -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            c, request,
            Intent(c, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    // ── snooze ──

    /** Rings [id] again in its snooze time; [count] is how many snoozes that makes. */
    fun snooze(c: Context, id: Int, minutes: Int, count: Int): Long {
        val at = System.currentTimeMillis() + minutes * 60_000L
        val pi = broadcast(c, REQUEST_SNOOZE + id, AlarmReceiver.ACTION_RING, id) { putExtra(EXTRA_SNOOZES, count); putExtra(EXTRA_AGAIN, true) }
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(
            c, REQUEST_SNOOZE + 99, Intent(c, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        return at
    }

    // ── are you awake? ──

    /** [minutes] after the alarm's switched off, ask; if there's no answer, it rings again. */
    fun scheduleAwakeCheck(c: Context, id: Int, minutes: Int) {
        if (minutes <= 0) return
        exact(c, System.currentTimeMillis() + minutes * 60_000L, broadcast(c, REQUEST_AWAKE + id, AlarmReceiver.ACTION_AWAKE_CHECK, id))
    }

    /** Two minutes to answer the check, then the alarm rings again. */
    fun scheduleReRing(c: Context, id: Int) {
        exact(c, System.currentTimeMillis() + 2 * 60_000L,
            broadcast(c, REQUEST_RERING + id, AlarmReceiver.ACTION_RING, id) { putExtra(EXTRA_AGAIN, true); putExtra(EXTRA_SNOOZES, 99) })
    }

    fun cancelReRing(c: Context, id: Int) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(broadcast(c, REQUEST_RERING + id, AlarmReceiver.ACTION_RING, id) { putExtra(EXTRA_AGAIN, true); putExtra(EXTRA_SNOOZES, 99) })
        am.cancel(broadcast(c, REQUEST_AWAKE + id, AlarmReceiver.ACTION_AWAKE_CHECK, id))
    }

    // ── bedtime ──

    fun bedtimeOn(c: Context) = prefs(c).getBoolean("bedtime_on", false)
    /** Hours of sleep you're aiming for, in minutes. */
    fun sleepMinutes(c: Context) = prefs(c).getInt("sleep_min", 480)
    /** How long before bedtime the reminder comes. */
    fun windDownMinutes(c: Context) = prefs(c).getInt("wind_down_min", 30)

    fun setBedtime(c: Context, on: Boolean, sleepMin: Int = sleepMinutes(c), windDown: Int = windDownMinutes(c)) {
        prefs(c).edit().putBoolean("bedtime_on", on).putInt("sleep_min", sleepMin).putInt("wind_down_min", windDown).apply()
        scheduleBedtime(c)
    }

    /** When to be in bed for the next alarm, or null without one. */
    fun bedtimeFor(c: Context): Pair<Alarm, Long>? {
        val (a, at) = next(c) ?: return null
        return a to (at - sleepMinutes(c) * 60_000L)
    }

    fun scheduleBedtime(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = broadcast(c, REQUEST_BEDTIME, AlarmReceiver.ACTION_BEDTIME, 0)
        am.cancel(pi)
        if (!bedtimeOn(c)) return
        val (_, bed) = bedtimeFor(c) ?: return
        val at = bed - windDownMinutes(c) * 60_000L
        if (at <= System.currentTimeMillis()) return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** "7 h 40 min" */
    fun span(ms: Long): String {
        val mins = (ms / 60_000L).coerceAtLeast(0)
        return if (mins < 60) "$mins min" else "${mins / 60} h" + if (mins % 60 > 0) " ${mins % 60} min" else ""
    }

    fun canExact(c: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
}
