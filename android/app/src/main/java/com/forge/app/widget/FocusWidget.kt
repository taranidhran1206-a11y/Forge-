package com.forge.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.forge.app.R
import com.forge.app.SplashActivity
import com.forge.app.focus.FocusService

/**
 * The Focus widget: a session's countdown and its buttons on the home screen. The countdown is a
 * Chronometer the launcher runs by itself, so the widget is only redrawn when the session starts,
 * pauses, resumes, gets five more minutes or ends (FocusService calls [save]).
 */
class FocusWidget : AppWidgetProvider() {

    companion object {
        private const val PREFS = "forge_widget_prefs"

        /** What FocusService is doing, kept where the widget can read it while Forge is closed. */
        fun save(c: Context, active: Boolean, running: Boolean, endAtElapsed: Long, remainingMs: Long, totalSeconds: Int, label: String) {
            c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("focus_active", active)
                .putBoolean("focus_running", running)
                .putLong("focus_end_elapsed", endAtElapsed)
                .putLong("focus_remaining_ms", remainingMs)
                .putInt("focus_total", totalSeconds)
                .putString("focus_label", label)
                .apply()
            update(c)
        }

        /** No session (a new process can't have one: FocusService doesn't restart itself). */
        fun saveIdle(c: Context) = save(c, false, false, 0L, 0L, 0, "")

        fun update(c: Context) {
            val app = c.applicationContext
            try {
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, FocusWidget::class.java))
                if (ids.isNotEmpty()) manager.updateAppWidget(ids, FocusWidget().buildViews(app))
            } catch (_: Exception) {
            }
        }

        private fun service(c: Context, action: String, request: Int, minutes: Int = 0): PendingIntent {
            val intent = Intent(c, FocusService::class.java).setAction(action)
            if (action == FocusService.ACTION_START) intent.putExtra(FocusService.EXTRA_MINUTES, minutes).putExtra(FocusService.EXTRA_LABEL, "")
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            // Starting a session needs a foreground service; a tap on a widget is allowed to start one
            return if (action == FocusService.ACTION_START && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                PendingIntent.getForegroundService(c, request, intent, flags)
            else PendingIntent.getService(c, request, intent, flags)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            appWidgetManager.updateAppWidget(appWidgetIds, buildViews(context))
        } catch (_: Exception) {
        }
    }

    /** Builds exactly what the launcher draws. Public so a device test can inflate it. */
    fun buildViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_focus)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val idleMinutes = context.getSharedPreferences("forge_prefs", Context.MODE_PRIVATE).getInt("focus_minutes", 25).coerceIn(1, 240)
        var active = p.getBoolean("focus_active", false)
        val running = p.getBoolean("focus_running", false)
        val endAt = p.getLong("focus_end_elapsed", 0L)
        val remaining = p.getLong("focus_remaining_ms", 0L)
        val total = p.getInt("focus_total", 0)
        val label = p.getString("focus_label", "") ?: ""
        val now = SystemClock.elapsedRealtime()
        // A running session whose end has passed, or one from before a reboot, is over
        if (active && running && (endAt <= now || endAt - now > 6 * 3_600_000L)) active = false

        val minutes = if (active) (total / 60).coerceAtLeast(1) else idleMinutes
        views.setTextViewText(R.id.tv_wf_label, (label.ifBlank { "deep work" }.lowercase()) + " · ${minutes}m")

        if (active && running) {
            views.setViewVisibility(R.id.ch_wf_time, View.VISIBLE)
            views.setViewVisibility(R.id.tv_wf_time, View.GONE)
            // Counts down by itself: its base is the session's end on the same clock
            views.setChronometer(R.id.ch_wf_time, endAt, null, true)
            views.setChronometerCountDown(R.id.ch_wf_time, true)
            views.setTextViewText(R.id.tv_wf_state, "running")
            views.setTextColor(R.id.tv_wf_state, 0xFF4CC38A.toInt())
        } else {
            views.setViewVisibility(R.id.ch_wf_time, View.GONE)
            views.setViewVisibility(R.id.tv_wf_time, View.VISIBLE)
            val secs = if (active) ((remaining + 999) / 1000).toInt() else idleMinutes * 60
            views.setTextViewText(R.id.tv_wf_time, String.format("%02d:%02d", secs / 60, secs % 60))
            views.setTextViewText(R.id.tv_wf_state, if (active) "paused" else "ready")
            views.setTextColor(R.id.tv_wf_state, if (active) 0xFFFFB300.toInt() else 0xFF9E9E9E.toInt())
        }

        // Buttons: start when idle; stop and pause while running; stop and resume when paused
        views.setViewVisibility(R.id.btn_wf_stop, if (active) View.VISIBLE else View.GONE)
        views.setOnClickPendingIntent(R.id.btn_wf_stop, service(context, FocusService.ACTION_STOP, 61))
        when {
            !active -> {
                views.setImageViewResource(R.id.btn_wf_main, R.drawable.ic_play)
                views.setContentDescription(R.id.btn_wf_main, "Start a $minutes minute focus session")
                views.setOnClickPendingIntent(R.id.btn_wf_main, service(context, FocusService.ACTION_START, 62, minutes))
            }
            running -> {
                views.setImageViewResource(R.id.btn_wf_main, R.drawable.ic_pause)
                views.setContentDescription(R.id.btn_wf_main, "Pause")
                views.setOnClickPendingIntent(R.id.btn_wf_main, service(context, FocusService.ACTION_PAUSE, 63))
            }
            else -> {
                views.setImageViewResource(R.id.btn_wf_main, R.drawable.ic_play)
                views.setContentDescription(R.id.btn_wf_main, "Resume")
                views.setOnClickPendingIntent(R.id.btn_wf_main, service(context, FocusService.ACTION_RESUME, 64))
            }
        }

        val open = Intent(context, SplashActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(SplashActivity.EXTRA_TAB, SplashActivity.TAB_FOCUS)
        }
        views.setOnClickPendingIntent(
            R.id.widget_focus_root,
            PendingIntent.getActivity(context, 60, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )
        return views
    }
}
