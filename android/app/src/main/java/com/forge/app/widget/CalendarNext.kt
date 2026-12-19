package com.forge.app.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Your next calendar event, for the Today's plan widget. It reads the calendars already on this phone
 * (Google Calendar syncs into them), so there's no sign-in; Forge only reads, and only once you turn it
 * on in Settings and allow calendar access.
 */
object CalendarNext {

    private const val PREFS = "forge_prefs"
    private const val KEY = "widget_calendar"

    data class Event(val title: String, val begin: Long, val allDay: Boolean)

    fun wanted(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setWanted(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    fun allowed(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun on(c: Context) = wanted(c) && allowed(c)

    /** The next event that hasn't ended, within three days; null when there's none or it's off. */
    fun next(c: Context, now: Long = System.currentTimeMillis()): Event? {
        if (!on(c)) return null
        return try {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
                android.content.ContentUris.appendId(it, now - 24 * 3_600_000L)
                android.content.ContentUris.appendId(it, now + 3 * 24 * 3_600_000L)
                it.build()
            }
            val cols = arrayOf(
                CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY
            )
            c.contentResolver.query(
                uri, cols,
                "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.END} > ?",
                arrayOf(now.toString()),
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val title = cur.getString(0)?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    return@use Event(title, cur.getLong(1), cur.getInt(3) != 0)
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** "14:00", "tmrw 09:30", "Mon 14:00", or "today" / "Mon" for an all-day event. */
    fun whenText(c: Context, e: Event, now: Long = System.currentTimeMillis()): String {
        val day = Calendar.getInstance().apply { timeInMillis = now }
        val at = Calendar.getInstance().apply { timeInMillis = e.begin }
        val days = dayIndex(at) - dayIndex(day)
        val clock = android.text.format.DateFormat.getTimeFormat(c).format(at.time)
        val dayName = SimpleDateFormat("EEE", Locale.getDefault()).format(at.time)
        return when {
            e.allDay && days <= 0 -> "today"
            e.allDay -> if (days == 1) "tmrw" else dayName
            days <= 0 -> clock
            days == 1 -> "tmrw $clock"
            else -> "$dayName $clock"
        }
    }

    private fun dayIndex(c: Calendar) = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
}
