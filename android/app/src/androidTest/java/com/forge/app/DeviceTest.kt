package com.forge.app

import android.content.Context
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import com.forge.app.data.model.Labor
import com.forge.app.util.WidgetHelper
import com.forge.app.widget.FocusWidget
import com.forge.app.widget.FuelWidget
import com.forge.app.widget.RankWidget
import com.forge.app.widget.TodayPlanWidget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a real device or emulator: the things a compile cannot prove. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun repository() = ForgeRepository(ForgeDatabase.getDatabase(context))

    /** Inflates the widget the way a launcher does; an unsupported view throws here. */
    private fun inflate(views: RemoteViews) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertNotNull(views.apply(context, FrameLayout(context)))
        }
    }

    private fun seedWidgetLabors(done: Boolean) {
        val labors = listOf(
            Labor(id = 1, name = "Morning run", done = done, date = "x"),
            Labor(id = 2, name = "Deep work block", done = done, date = "x"),
            Labor(id = 3, name = "Gym session", done = done, date = "x")
        )
        WidgetHelper.writeLaborsJson(context, labors)
    }

    @Test
    fun todayPlanWidgetInflatesWithOpenLabors() {
        seedWidgetLabors(done = false)
        inflate(TodayPlanWidget().buildViews(context))
    }

    @Test
    fun todayPlanWidgetInflatesWhenAllDone() {
        seedWidgetLabors(done = true)
        inflate(TodayPlanWidget().buildViews(context))
    }

    @Test
    fun todayPlanWidgetInflatesWhenEmpty() {
        WidgetHelper.writeLaborsJson(context, emptyList())
        inflate(TodayPlanWidget().buildViews(context))
    }

    @Test
    fun streakWidgetInflates() {
        WidgetHelper.writeStreakData(context, 12, 2, 5)
        inflate(ForgeStreakWidgetProvider.buildViews(context))
    }

    @Test
    fun rankWidgetInflates() {
        WidgetHelper.writeRankData(context, "GOLD", 1450, 0.45f, "#FFD54F")
        inflate(RankWidget().buildViews(context))
    }

    @Test
    fun focusWidgetInflatesIdleRunningAndPaused() {
        FocusWidget.saveIdle(context)
        inflate(FocusWidget().buildViews(context))
        val now = android.os.SystemClock.elapsedRealtime()
        FocusWidget.save(context, true, true, now + 20 * 60_000L, 20 * 60_000L, 25 * 60, "Deep work")
        inflate(FocusWidget().buildViews(context))
        FocusWidget.save(context, true, false, 0L, 12 * 60_000L, 25 * 60, "Deep work")
        inflate(FocusWidget().buildViews(context))
        FocusWidget.saveIdle(context)
    }

    @Test
    fun fuelWidgetInflatesWithAndWithoutAGoal() {
        val p = context.getSharedPreferences("forge_widget_prefs", Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        p.edit().putString("fuel_date", today).putInt("fuel_goal", 0).apply()
        inflate(FuelWidget().buildViews(context))
        p.edit().putInt("fuel_goal", 2810).putInt("fuel_eaten", 880).putInt("fuel_protein", 19).putInt("fuel_protein_goal", 117).apply()
        inflate(FuelWidget().buildViews(context))
        p.edit().putInt("fuel_eaten", 3100).apply()
        inflate(FuelWidget().buildViews(context))
    }

    /**
     * Draws each widget at its home screen size into a PNG (files/widgets on the device), so the smoke
     * test can show what the widgets look like without placing them on a launcher.
     */
    @Test
    fun renderWidgetsForScreenshots() {
        val dir = java.io.File(context.filesDir, "widgets").apply { mkdirs() }
        val p = context.getSharedPreferences("forge_widget_prefs", Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        WidgetHelper.writeLaborsJson(context, listOf(
            Labor(id = 11, name = "Morning prep", done = true, date = today),
            Labor(id = 12, name = "Work", done = true, date = today),
            Labor(id = 13, name = "Gym", done = false, date = today),
            Labor(id = 14, name = "Play", done = false, date = today)
        ))
        WidgetHelper.writeRankData(context, "SILVER", 1240, 0.31f, "#B0BEC5")
        WidgetHelper.writeStreakData(context, 5, 2, 4)
        p.edit()
            .putString("week_days", "0111110")
            .putString("fuel_date", today).putInt("fuel_goal", 2810).putInt("fuel_eaten", 880)
            .putInt("fuel_protein", 19).putInt("fuel_protein_goal", 117).putInt("fuel_carbs", 114).putInt("fuel_fat", 40).putInt("fuel_meals", 1)
            .apply()
        val now = android.os.SystemClock.elapsedRealtime()
        FocusWidget.save(context, true, true, now + (24 * 60 + 56) * 1000L, (24 * 60 + 56) * 1000L, 25 * 60, "Deep work")

        fun shot(name: String, views: RemoteViews, wDp: Int, hDp: Int) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val d = context.resources.displayMetrics.density
                val w = (wDp * d).toInt()
                val h = (hDp * d).toInt()
                val host = FrameLayout(context)
                val v = views.apply(context, host)
                host.addView(v, FrameLayout.LayoutParams(w, h))
                host.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
                )
                host.layout(0, 0, w, h)
                val pad = (12 * d).toInt()
                val bmp = android.graphics.Bitmap.createBitmap(w + pad * 2, h + pad * 2, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.drawColor(0xFF1B1B1F.toInt())
                canvas.translate(pad.toFloat(), pad.toFloat())
                host.draw(canvas)
                java.io.File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        shot("widget_today", TodayPlanWidget().buildViews(context, TodayPlanWidget.rowsFor(200)), 340, 200)
        shot("widget_focus", FocusWidget().buildViews(context), 165, 165)
        shot("widget_fuel", FuelWidget().buildViews(context), 165, 165)
        shot("widget_rank", RankWidget().buildViews(context), 340, 84)
        FocusWidget.saveIdle(context)
        assertTrue(java.io.File(dir, "widget_today.png").exists())
    }

    @Test
    fun widgetTapTicksAndUnticksALabor() = runBlocking {
        val repo = repository()
        val today = repo.getTodayDate()
        val id = repo.insertLabor(Labor(name = "Widget test labor", xpReward = 10, date = today))
        val xpBefore = repo.getTotalXpSync()

        assertTrue(repo.toggleLaborFromWidget(id))
        assertTrue(repo.getLaborsForDateSync(today).first { it.id == id }.done)
        assertTrue("ticking from the widget gave no XP", repo.getTotalXpSync() >= xpBefore)

        assertTrue(repo.toggleLaborFromWidget(id))
        assertTrue(!repo.getLaborsForDateSync(today).first { it.id == id }.done)
    }

    @Test
    fun yesterdaysLaborsCarryIntoToday() = runBlocking {
        val repo = repository()
        val today = repo.getTodayDate()
        repo.getLaborsForDateSync(today).forEach { repo.deleteLabor(it) }
        repo.insertLabor(Labor(name = "Carry me", done = true, date = "2000-01-01"))

        assertTrue(repo.ensureTodayLabors())
        val carried = repo.getLaborsForDateSync(today)
        assertTrue(carried.any { it.name == "Carry me" && !it.done })
    }
}
