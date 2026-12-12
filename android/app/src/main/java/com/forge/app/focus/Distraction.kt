package com.forge.app.focus

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.lifecycle.MutableLiveData
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Settings and today's numbers for the distraction watch: which apps count as
 * distracting, when to nudge, and how long was spent in each one today.
 */
object Distraction {

    private const val PREFS = "forge_distraction"

    /** Popular time sinks. Games and apps the store labels social or video are added on top. */
    val DEFAULT_PACKAGES = setOf(
        "com.instagram.android", "com.instagram.barcelona",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.google.android.youtube", "app.revanced.android.youtube",
        "com.facebook.katana", "com.facebook.lite",
        "com.twitter.android", "com.reddit.frontpage",
        "com.snapchat.android", "com.pinterest",
        "com.netflix.mediaclient", "com.disney.disneyplus", "in.startv.hotstar",
        "com.amazon.avod.thirdpartyclient", "tv.twitch.android.app",
        "com.discord", "com.tumblr", "com.vkontakte.android",
        "com.mobile.legends", "com.tencent.ig", "com.dts.freefireth",
        "com.supercell.clashofclans", "com.supercell.brawlstars", "com.roblox.client",
        "com.kiloo.subwaysurf", "com.king.candycrushsaga"
    )

    data class Today(
        val secondsByApp: Map<String, Int>,
        val nudges: Int,
        /** Times a stop screen ended with "Leave". */
        val walkedAway: Int = 0
    ) {
        val totalSeconds: Int get() = secondsByApp.values.sum()
    }

    /** Pushed by the service so an open Focus screen can redraw. */
    val live = MutableLiveData<Long>(0L)

    /** Label of the app in front right now, when the watch can see it. */
    @Volatile
    var currentAppLabel: String? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    // --- Settings ---

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("enabled", enabled).apply()
    }

    /**
     * Nudges run themselves, like AppBlock's time nudge: nothing to pick. The pill comes at every
     * [PILL_EVERY_MIN] minutes an app has had today (5, 10, 15 …). Once the app passes its stop-screen
     * time, it gets the stop screen on opening it, then again every [STOP_EVERY_MIN] minutes.
     */
    const val PILL_EVERY_MIN = 5
    const val STOP_EVERY_MIN = 10

    /** The emulator test's 2-minute stop screen runs everything on a 1-minute clock. */
    fun pillEverySeconds(context: Context): Int = if (stopAfterMinutes(context) == 2) 60 else PILL_EVERY_MIN * 60
    fun stopEverySeconds(context: Context): Int = if (stopAfterMinutes(context) == 2) 60 else STOP_EVERY_MIN * 60

    /**
     * Once one app has had this many minutes today, its nudges become the stop screen (the first one
     * straight away). Before that they're the pill. 0 = pills only. 2 is for the emulator test.
     */
    val STOP_AFTER = listOf(0, 20, 30)

    fun stopAfterMinutes(context: Context): Int = prefs(context).getInt("stop_after_min", 30)

    fun setStopAfterMinutes(context: Context, minutes: Int) {
        prefs(context).edit().putInt("stop_after_min", minutes.coerceIn(0, 240)).apply()
    }

    // --- What the tracker is doing right now (same process, so the Focus screen can show it) ---

    /** When the tracker last looked at the screen; 0 if it hasn't run since Forge started. */
    @Volatile var lastTickAt = 0L
    /** The app it's counting a stretch for, and how long that stretch is. */
    @Volatile var streakLabel: String? = null
    @Volatile var streakSeconds = 0

    /** Remembers the last nudge ("pill over Instagram"), so the Focus screen can say what happened. */
    fun recordNudge(context: Context, what: String) {
        prefs(context).edit().putLong("last_nudge_at", System.currentTimeMillis()).putString("last_nudge", what).apply()
    }

    fun lastNudge(context: Context): Pair<Long, String>? {
        val p = prefs(context)
        val at = p.getLong("last_nudge_at", 0L)
        val what = p.getString("last_nudge", null)
        return if (at > 0 && what != null) at to what else null
    }

    /** Your goals, one per line, for Hercules to bring up in nudges. */
    fun goals(context: Context): List<String> =
        (prefs(context).getString("goals", "") ?: "").lines().map { it.trim() }.filter { it.isNotEmpty() }.take(5)

    fun setGoals(context: Context, text: String) {
        val clean = text.lines().map { it.trim().take(60) }.filter { it.isNotEmpty() }.take(5).joinToString("\n")
        prefs(context).edit().putString("goals", clean).apply()
    }

    fun snoozedUntil(context: Context): Long = prefs(context).getLong("snoozed_until", 0L)

    fun snooze(context: Context, minutes: Int) {
        prefs(context).edit().putLong("snoozed_until", System.currentTimeMillis() + minutes * 60_000L).apply()
    }

    /** null until the user picks their own list. */
    fun chosenApps(context: Context): Set<String>? {
        val p = prefs(context)
        if (!p.getBoolean("customized", false)) return null
        return p.getStringSet("apps", emptySet())?.toSet() ?: emptySet()
    }

    fun setChosenApps(context: Context, apps: Set<String>) {
        prefs(context).edit().putBoolean("customized", true).putStringSet("apps", apps).apply()
    }

    // --- Carried to your other devices (sync/CrossDevice) ---

    /** [apps] null = still the built-in list; [stopAfterMinutes] null = never changed. */
    class SyncedSettings(val apps: Set<String>?, val stopAfterMinutes: Int?, val goals: String)

    /** The settings you've chosen yourself; null while all are defaults, so a new device takes yours. */
    fun syncedSettings(context: Context): SyncedSettings? {
        val p = prefs(context)
        val apps = if (p.getBoolean("customized", false)) p.getStringSet("apps", emptySet())?.toSet() ?: emptySet() else null
        val stop = if (p.contains("stop_after_min")) p.getInt("stop_after_min", 30).takeIf { it != 2 } else null
        val goals = p.getString("goals", "") ?: ""
        if (apps == null && stop == null && goals.isBlank()) return null
        return SyncedSettings(apps, stop, goals)
    }

    fun applySyncedSettings(context: Context, apps: Set<String>?, stopAfterMinutes: Int?, goals: String) {
        val e = prefs(context).edit()
        if (apps != null) e.putBoolean("customized", true).putStringSet("apps", apps)
        if (stopAfterMinutes != null && prefs(context).getInt("stop_after_min", 30) != 2) e.putInt("stop_after_min", stopAfterMinutes.coerceIn(0, 240))
        e.putString("goals", goals)
        e.apply()
        live.postValue(System.currentTimeMillis())
    }

    /** The last day before today that had numbers (kept when the day rolls over, so its final count still syncs). */
    fun previousDay(context: Context): Pair<String, Today>? {
        val p = prefs(context)
        val date = p.getString("prev_date", null) ?: return null
        if (date == todayKey()) return null
        val map = mutableMapOf<String, Int>()
        try {
            val json = JSONObject(p.getString("prev_seconds", "{}") ?: "{}")
            json.keys().forEach { key -> map[key] = json.optInt(key, 0) }
        } catch (_: Exception) {
        }
        return date to Today(map, p.getInt("prev_nudges", 0), p.getInt("prev_walked", 0))
    }

    /** First write of a new day: keep the old day's numbers as the previous day before they're reset. */
    private fun keepPrevious(context: Context) {
        val p = prefs(context)
        val date = p.getString("date", null) ?: return
        if (date == todayKey()) return
        p.edit()
            .putString("prev_date", date)
            .putString("prev_seconds", p.getString("seconds", "{}"))
            .putInt("prev_nudges", p.getInt("nudges", 0))
            .putInt("prev_walked", p.getInt("walked_away", 0))
            .apply()
    }

    fun isDistracting(context: Context, pkg: String): Boolean {
        if (pkg == context.packageName) return false
        chosenApps(context)?.let { return pkg in it }
        if (pkg in DEFAULT_PACKAGES) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                if (info.category == ApplicationInfo.CATEGORY_GAME ||
                    info.category == ApplicationInfo.CATEGORY_SOCIAL ||
                    info.category == ApplicationInfo.CATEGORY_VIDEO
                ) return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun label(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg.substringAfterLast('.')
    }

    /** Apps with a launcher icon, for the picker, sorted by name. */
    fun launcherApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .map { it to label(context, it) }
            .sortedBy { it.second.lowercase() }
    }

    // --- Permissions ---

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        if (mode == AppOpsManager.MODE_DEFAULT) {
            return context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    // --- Today's numbers ---

    @Synchronized
    fun today(context: Context): Today {
        val p = prefs(context)
        if (p.getString("date", "") != todayKey()) return Today(emptyMap(), 0)
        val map = mutableMapOf<String, Int>()
        try {
            val json = JSONObject(p.getString("seconds", "{}") ?: "{}")
            json.keys().forEach { key -> map[key] = json.optInt(key, 0) }
        } catch (_: Exception) {
        }
        return Today(map, p.getInt("nudges", 0), p.getInt("walked_away", 0))
    }

    @Synchronized
    fun addWalkedAway(context: Context) {
        keepPrevious(context)
        val day = today(context)
        val p = prefs(context)
        val e = p.edit().putInt("walked_away", day.walkedAway + 1)
        if (p.getString("date", "") != todayKey()) {
            // first thing today: start the day's numbers fresh
            e.putString("date", todayKey()).putString("seconds", "{}").putInt("nudges", 0)
        }
        e.apply()
        live.postValue(System.currentTimeMillis())
    }

    @Synchronized
    fun add(context: Context, seconds: Map<String, Int>, nudges: Int = 0) {
        if (seconds.isEmpty() && nudges == 0) return
        keepPrevious(context)
        val day = today(context)
        val merged = day.secondsByApp.toMutableMap()
        seconds.forEach { (pkg, s) -> merged[pkg] = (merged[pkg] ?: 0) + s }
        val json = JSONObject()
        merged.forEach { (pkg, s) -> json.put(pkg, s) }
        prefs(context).edit()
            .putString("date", todayKey())
            .putString("seconds", json.toString())
            .putInt("nudges", day.nudges + nudges)
            .putInt("walked_away", day.walkedAway)
            .apply()
    }

    /**
     * Time on the phone today, every app but the home screen: added up from Android's own
     * record of which app was in front (needs Usage access). 0 when that isn't available.
     */
    fun screenTimeSeconds(context: Context): Int {
        if (!hasUsageAccess(context)) return 0
        return try {
            val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val midnight = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val now = System.currentTimeMillis()
            val home = context.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName
            val events = usage.queryEvents(midnight, now)
            val event = UsageEvents.Event()
            var front: String? = null
            var since = 0L
            var total = 0L
            fun close(at: Long) {
                if (front != null && front != home && front != "com.android.systemui") total += (at - since).coerceAtLeast(0L)
                front = null
            }
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                when (event.eventType) {
                    1 -> { close(event.timeStamp); front = event.packageName; since = event.timeStamp } // resumed
                    2, 23 -> if (event.packageName == front) close(event.timeStamp)                   // paused, stopped
                    16 -> close(event.timeStamp)                                                       // screen off
                }
            }
            close(now)
            (total / 1000).toInt()
        } catch (_: Exception) {
            0
        }
    }

    fun minutesText(seconds: Int): String {
        val m = seconds / 60
        return when {
            m >= 60 -> "${m / 60}h ${m % 60}m"
            m > 0 -> "${m}m"
            else -> "${seconds}s"
        }
    }
}
