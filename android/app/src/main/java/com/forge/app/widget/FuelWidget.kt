package com.forge.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.RemoteViews
import com.forge.app.R
import com.forge.app.SplashActivity

/**
 * The Fuel widget: a ring of today's calories against your goal with what's left in the middle, and
 * protein, carbs and fat under it. The numbers come from WidgetHelper.writeFuel; the ring is drawn here.
 */
class FuelWidget : AppWidgetProvider() {

    companion object {
        private const val PREFS = "forge_widget_prefs"

        /** The ring as a picture: track, the eaten share in red (amber once over), and the number left. */
        fun ring(eaten: Int, goal: Int, size: Int = 300): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val stroke = size * 0.085f
            val box = RectF(stroke / 2 + 2, stroke / 2 + 2, size - stroke / 2 - 2, size - stroke / 2 - 2)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
            paint.color = 0xFF1E1E1E.toInt()
            canvas.drawArc(box, 0f, 360f, false, paint)
            val over = goal in 1 until eaten
            if (goal > 0 && eaten > 0) {
                paint.color = if (over) 0xFFFFB300.toInt() else 0xFFE53935.toInt()
                val sweep = (eaten.toFloat() / goal).coerceIn(0f, 1f) * 360f
                canvas.drawArc(box, -90f, sweep.coerceAtLeast(4f), false, paint)
            }
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFFF5F5F5.toInt() }
            text.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            text.textSize = size * 0.17f
            val big = when {
                goal <= 0 -> "--"
                over -> String.format("%,d", eaten - goal)
                else -> String.format("%,d", goal - eaten)
            }
            canvas.drawText(big, size / 2f, size / 2f + text.textSize * 0.25f, text)
            text.typeface = Typeface.MONOSPACE
            text.textSize = size * 0.075f
            text.color = 0xFF9E9E9E.toInt()
            canvas.drawText(when { goal <= 0 -> "set a goal"; over -> "kcal over"; else -> "kcal left" }, size / 2f, size / 2f + size * 0.15f, text)
            return bmp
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
        val views = RemoteViews(context.packageName, R.layout.widget_fuel)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        // Yesterday's numbers don't count once the day has turned
        val fresh = p.getString("fuel_date", "") == today
        val goal = p.getInt("fuel_goal", 0)
        val eaten = if (fresh) p.getInt("fuel_eaten", 0) else 0
        val protein = if (fresh) p.getInt("fuel_protein", 0) else 0
        val proteinGoal = p.getInt("fuel_protein_goal", 0)
        val carbs = if (fresh) p.getInt("fuel_carbs", 0) else 0
        val fat = if (fresh) p.getInt("fuel_fat", 0) else 0
        val meals = if (fresh) p.getInt("fuel_meals", 0) else 0

        views.setImageViewBitmap(R.id.iv_wfu_ring, ring(eaten, goal))
        views.setContentDescription(
            R.id.iv_wfu_ring,
            if (goal <= 0) "No calorie goal yet" else if (eaten > goal) "${eaten - goal} calories over today" else "${goal - eaten} calories left today"
        )
        views.setTextViewText(R.id.tv_wfu_macros, if (proteinGoal > 0) "P $protein/$proteinGoal · C $carbs · F $fat" else "P $protein · C $carbs · F $fat")
        views.setTextViewText(R.id.tv_wfu_meals, if (meals == 1) "1 meal" else "$meals meals")

        val open = Intent(context, SplashActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(SplashActivity.EXTRA_TAB, SplashActivity.TAB_FUEL)
        }
        views.setOnClickPendingIntent(
            R.id.widget_fuel_root,
            PendingIntent.getActivity(context, 70, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )
        return views
    }
}
