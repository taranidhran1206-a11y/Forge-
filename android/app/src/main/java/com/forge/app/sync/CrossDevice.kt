package com.forge.app.sync

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import com.forge.app.focus.Distraction
import com.forge.app.focus.NudgeStore
import com.forge.app.ui.physique.PhysiqueUi
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Tracked data that lives in small settings files rather than tables, carried between devices
 * through the sync's kv documents:
 *
 * - screen_<date>_<device>: one device's day in the time tracker (time per app, nudges, walked
 *   away, the focus nudge tracker). Each device sends its own; the others are kept here and added
 *   to this device's numbers on the Focus card.
 * - nudge_settings: the distracting apps, the stop-screen time and your goals.
 * - alarm_done: which push-up alarms you finished, for the daily verdict.
 * - physique_reads: Hercules' physique reads (the photos stay on the device that took them).
 */
object CrossDevice {

    private const val REMOTE = "forge_screen_remote"
    private const val DEVICES = "forge_devices"
    private const val KEEP_DAYS = 35

    data class DeviceDay(
        val device: String,
        val name: String,
        val date: String,
        val apps: Map<String, Int>,
        val labels: Map<String, String>,
        val nudges: Int,
        val walked: Int,
        /** phone, tablet or pc */
        val kind: String = "phone"
    ) {
        val totalSeconds: Int get() = apps.values.sum()
    }

    // ── what this device sends ──

    /** This device's kv documents, keyed by id. */
    fun local(c: Context, device: String): Map<String, String> {
        val out = HashMap<String, String>()
        screenDoc(c, device, Distraction.today(c).let { Triple(Distraction.todayKey(), it, true) })?.let { out[it.first] = it.second }
        Distraction.previousDay(c)?.let { (date, day) -> screenDoc(c, device, Triple(date, day, false))?.let { out[it.first] = it.second } }
        nudgeSettings(c)?.let { out["nudge_settings"] = it }
        alarmDone(c)?.let { out["alarm_done"] = it }
        PhysiqueUi.readsJson(c)?.let { out["physique_reads"] = it }
        return out
    }

    private fun screenDoc(c: Context, device: String, day: Triple<String, Distraction.Today, Boolean>): Pair<String, String>? {
        val (date, today, isToday) = day
        val focus = if (isToday) NudgeStore.today(c) else null
        if (today.secondsByApp.isEmpty() && today.nudges == 0 && today.walkedAway == 0 && (focus == null || focus.sessions == 0)) return null
        val apps = JSONObject()
        val labels = JSONObject()
        today.secondsByApp.entries.sortedBy { it.key }.forEach { (pkg, s) ->
            apps.put(pkg, s)
            labels.put(pkg, Distraction.label(c, pkg))
        }
        val o = JSONObject()
            .put("date", date)
            .put("dev", device)
            .put("name", deviceName(c))
            .put("kind", if (isTablet(c)) "tablet" else "phone")
            .put("apps", apps)
            .put("labels", labels)
            .put("nudges", today.nudges)
            .put("walked", today.walkedAway)
        if (focus != null && focus.sessions > 0) {
            o.put("focus", JSONObject()
                .put("sessions", focus.sessions)
                .put("focusSeconds", focus.focusSeconds)
                .put("awaySeconds", focus.awaySeconds)
                .put("nudges", focus.nudges)
                .put("drifts", focus.drifts))
        }
        return "screen_${date}_$device" to o.toString()
    }

    /** The name you gave this device (Settings → About phone), or its model. */
    fun deviceName(c: Context): String {
        val given = try { Settings.Global.getString(c.contentResolver, "device_name") } catch (_: Exception) { null }
        return given?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }

    fun isTablet(c: Context): Boolean =
        (c.resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE ||
            c.resources.configuration.smallestScreenWidthDp >= 600

    private fun nudgeSettings(c: Context): String? {
        val s = Distraction.syncedSettings(c) ?: return null
        return JSONObject()
            .put("apps", s.apps?.let { JSONArray(it.sorted()) } ?: JSONObject.NULL)
            .put("stop", s.stopAfterMinutes ?: JSONObject.NULL)
            .put("goals", s.goals)
            .toString()
    }

    private fun alarmDone(c: Context): String? {
        val p = c.getSharedPreferences("forge_alarms", Context.MODE_PRIVATE)
        val cutoff = daysAgo(14)
        val o = JSONObject()
        p.all.entries.filter { it.key.startsWith("done_") && it.key.removePrefix("done_") >= cutoff && it.value is String }
            .sortedBy { it.key }
            .forEach { o.put(it.key, it.value) }
        return if (o.length() == 0) null else o.toString()
    }

    // ── what arrives from the other devices ──

    /** A kv document from the sync. Returns true if it was one of ours. */
    fun received(c: Context, id: String, s: String, device: String): Boolean {
        when {
            id.startsWith("screen_") -> {
                if (id.endsWith("_$device")) return true
                try {
                    val o = JSONObject(s)
                    if (o.optString("dev") == device) return true
                    val p = c.getSharedPreferences(REMOTE, Context.MODE_PRIVATE)
                    val cutoff = daysAgo(KEEP_DAYS)
                    val e = p.edit().putString(id, s)
                    p.all.keys.filter { it.removePrefix("screen_").take(10) < cutoff }.forEach { e.remove(it) }
                    e.apply()
                    remember(c, o)
                    Distraction.live.postValue(System.currentTimeMillis())
                } catch (_: Exception) {}
            }
            id == "nudge_settings" -> try {
                val o = JSONObject(s)
                val apps = if (o.isNull("apps")) null else o.optJSONArray("apps")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                val stop = if (o.isNull("stop")) null else o.optInt("stop")
                Distraction.applySyncedSettings(c, apps, stop, o.optString("goals", ""))
            } catch (_: Exception) {}
            id == "alarm_done" -> try {
                val o = JSONObject(s)
                val e = c.getSharedPreferences("forge_alarms", Context.MODE_PRIVATE).edit()
                o.keys().forEach { k -> if (k.startsWith("done_")) e.putString(k, o.getString(k)) }
                e.apply()
            } catch (_: Exception) {}
            id == "physique_reads" -> PhysiqueUi.mergeReads(c, s)
            else -> return false
        }
        return true
    }

    /** The other devices' numbers for [date] (today by default). */
    fun others(c: Context, date: String = Distraction.todayKey()): List<DeviceDay> {
        val p = c.getSharedPreferences(REMOTE, Context.MODE_PRIVATE)
        return p.all.entries.filter { it.key.startsWith("screen_${date}_") }.mapNotNull { (_, v) ->
            try {
                val o = JSONObject(v as String)
                val apps = HashMap<String, Int>()
                val labels = HashMap<String, String>()
                o.optJSONObject("apps")?.let { a -> a.keys().forEach { apps[it] = a.optInt(it) } }
                o.optJSONObject("labels")?.let { a -> a.keys().forEach { labels[it] = a.optString(it) } }
                DeviceDay(o.optString("dev"), o.optString("name", "Other device"), date, apps, labels, o.optInt("nudges"), o.optInt("walked"), o.optString("kind", "phone"))
            } catch (_: Exception) { null }
        }.sortedByDescending { it.totalSeconds }
    }

    /** A device you've used Forge on, and when its numbers last came in. */
    data class Known(val device: String, val name: String, val kind: String, val seenAt: Long)

    private fun remember(c: Context, o: JSONObject) {
        val dev = o.optString("dev").ifEmpty { return }
        val p = c.getSharedPreferences(DEVICES, Context.MODE_PRIVATE)
        p.edit().putString(dev, JSONObject()
            .put("name", o.optString("name", "Other device"))
            .put("kind", o.optString("kind", "phone"))
            .put("seen", System.currentTimeMillis()).toString()).apply()
    }

    /** Your other devices, most recently heard from first. */
    fun known(c: Context): List<Known> =
        c.getSharedPreferences(DEVICES, Context.MODE_PRIVATE).all.mapNotNull { (dev, v) ->
            try {
                val o = JSONObject(v as String)
                if (dev == SyncEngine.deviceId(c)) null
                else Known(dev, o.optString("name", "Other device"), o.optString("kind", "phone"), o.optLong("seen"))
            } catch (_: Exception) { null }
        }.sortedByDescending { it.seenAt }

    /** This device's day, in the same shape as the others'. */
    fun thisDevice(c: Context): DeviceDay {
        val today = Distraction.today(c)
        val labels = today.secondsByApp.keys.associateWith { Distraction.label(c, it) }
        return DeviceDay(SyncEngine.deviceId(c), deviceName(c), Distraction.todayKey(), today.secondsByApp, labels,
            today.nudges, today.walkedAway, if (isTablet(c)) "tablet" else "phone")
    }

    fun rank(kind: String): Int = when (kind) { "phone" -> 0; "tablet" -> 1; "pc" -> 2; else -> 3 }

    private val COLOURS = intArrayOf(0xFFE53935.toInt(), 0xFF64B5F6.toInt(), 0xFFFFB300.toInt(), 0xFF00E676.toInt())

    /** One colour per device, the same every day and the same as on the website: by kind, then device id. */
    fun colours(c: Context): Map<String, Int> {
        val devs = HashMap<String, String>()
        devs[SyncEngine.deviceId(c)] = if (isTablet(c)) "tablet" else "phone"
        c.getSharedPreferences(REMOTE, Context.MODE_PRIVATE).all.values.forEach { v ->
            try {
                val o = JSONObject(v as String)
                val dev = o.optString("dev")
                if (dev.isNotEmpty() && dev !in devs) devs[dev] = o.optString("kind", "phone")
            } catch (_: Exception) {}
        }
        return devs.entries.sortedWith(compareBy<Map.Entry<String, String>> { rank(it.value) }.thenBy { it.key })
            .mapIndexed { i, e -> e.key to COLOURS[i % COLOURS.size] }.toMap()
    }

    private fun daysAgo(n: Int): String {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -n) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }
}
