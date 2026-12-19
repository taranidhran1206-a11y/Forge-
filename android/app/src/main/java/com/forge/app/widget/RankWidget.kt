package com.forge.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.widget.RemoteViews
import com.forge.app.SplashActivity
import com.forge.app.R

class RankWidget : AppWidgetProvider() {

    companion object {
        fun triggerUpdate(context: Context) {
            com.forge.app.util.WidgetHelper.pushAll(context)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            appWidgetManager.updateAppWidget(appWidgetIds, buildViews(context))
        } catch (_: Exception) {
        }
        WidgetSyncOnUpdate.refresh(this, context)
    }

    /** Builds exactly what the launcher draws. Public so a device test can inflate it. */
    fun buildViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_rank)
        val prefs = context.getSharedPreferences("forge_widget_prefs", Context.MODE_PRIVATE)

        val xp = prefs.getInt("total_xp", 0)
        val rank = com.forge.app.data.model.RankSystem.getRank(xp)
        val next = com.forge.app.data.model.RankSystem.getNextRank(rank)
        val progress = com.forge.app.data.model.RankSystem.getProgress(xp)
        val color = try { Color.parseColor(rank.colorHex) } catch (_: Exception) { Color.WHITE }

        views.setTextViewText(R.id.tv_widget_rank_name, rank.title)
        views.setTextColor(R.id.tv_widget_rank_name, color)
        views.setTextViewText(R.id.tv_widget_level, "lvl ${rank.ordinal + 1}")
        views.setInt(R.id.iv_widget_hex, "setColorFilter", color)
        views.setTextViewText(
            R.id.tv_widget_xp,
            if (next != null) "${String.format("%,d", xp - rank.minXp)} / ${String.format("%,d", next.minXp - rank.minXp)} xp"
            else "${String.format("%,d", xp)} xp"
        )
        views.setProgressBar(R.id.pb_widget_rank, 100, (progress * 100).toInt(), false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(R.id.pb_widget_rank, "setProgressTintList", ColorStateList.valueOf(color))
        }
        views.setTextViewText(
            R.id.tv_widget_next,
            if (next != null) "${String.format("%,d", (next.minXp - xp).coerceAtLeast(0))} to ${next.title.lowercase()}" else "top rank"
        )

        // Streak, and the last seven days (oldest first): lit where a labor was done
        val streak = prefs.getInt("streak", 0)
        views.setTextViewText(R.id.tv_widget_streak, "${streak}d streak")
        val week = prefs.getString("week_days", "") ?: ""
        val dayIds = intArrayOf(R.id.iv_day_0, R.id.iv_day_1, R.id.iv_day_2, R.id.iv_day_3, R.id.iv_day_4, R.id.iv_day_5, R.id.iv_day_6)
        dayIds.forEachIndexed { i, id ->
            views.setImageViewResource(id, if (week.getOrNull(i) == '1') R.drawable.widget_day_on else R.drawable.widget_day_off)
        }

        // Open Rank on tap
        val intent = Intent(context, SplashActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(SplashActivity.EXTRA_TAB, SplashActivity.TAB_RANK)
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_rank_root, pendingIntent)

        return views
    }
}
