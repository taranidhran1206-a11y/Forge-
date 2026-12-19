package com.forge.app.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.forge.app.R
import com.forge.app.focus.Distraction
import com.forge.app.focus.NudgeOverlay
import com.forge.app.focus.NudgeWords

/**
 * The time tracker's settings, shared by the Focus card and Settings so both behave the same:
 * the permission screens, your goals, the distracting apps and the nudge preview.
 */
object NudgeControls {

    fun openUsageAccess(c: Context) {
        Toast.makeText(c, "Find Forge in the list and allow usage access", Toast.LENGTH_LONG).show()
        open(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${c.packageName}")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun openOverlay(c: Context) {
        Toast.makeText(c, "Turn on \"Allow display over other apps\" for Forge", Toast.LENGTH_LONG).show()
        open(c, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }

    @SuppressLint("BatteryLife")
    fun askBatteryUnrestricted(c: Context) {
        open(c, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    fun openNotificationSettings(c: Context) {
        open(c, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName), null)
    }

    private fun open(c: Context, first: Intent, fallback: Intent?) {
        val flags = if (c is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            c.startActivity(first.addFlags(flags))
        } catch (_: Exception) {
            try { fallback?.let { c.startActivity(it.addFlags(flags)) } } catch (_: Exception) {}
        }
    }

    /** Your goals, one per line. Hercules brings them up in nudges. */
    fun editGoals(c: Context, onDone: () -> Unit) {
        val input = EditText(c).apply {
            setText(Distraction.goals(c).joinToString("\n"))
            hint = "One per line, like:\nPass my finals\nRun a 10K\nSave for my first car"
            minLines = 3
            maxLines = 6
            setTextColor(0xFFF5F5F5.toInt())
            setHintTextColor(0xFF757575.toInt())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val pad = (20 * c.resources.displayMetrics.density).toInt()
        val box = FrameLayout(c).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Your goals")
            .setMessage("Up to five. Nudges ask if the scrolling is getting you closer to them.")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                Distraction.setGoals(c, input.text.toString())
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .show()
            .window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
        input.setSelection(input.text.length)
    }

    fun pickApps(c: Context, onDone: () -> Unit) {
        val apps = Distraction.launcherApps(c)
        if (apps.isEmpty()) return
        val checked = BooleanArray(apps.size) { i -> Distraction.isDistracting(c, apps[i].first) }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Distracting apps")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Save") { _, _ ->
                Distraction.setChosenApps(c, apps.indices.filter { checked[it] }.map { apps[it].first }.toSet())
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Shows the pill and then the stop screen over Forge, with today's real numbers where there are any. */
    fun preview(c: Context) {
        if (!NudgeOverlay.canShow(c)) {
            openOverlay(c)
            return
        }
        val today = Distraction.today(c)
        val top = today.secondsByApp.maxByOrNull { it.value }
        val pkg = top?.key ?: "com.instagram.android"
        val label = if (top != null) Distraction.label(c, pkg) else "Instagram"
        val real = top?.value?.takeIf { it >= 60 }
        val seconds = real ?: 30 * 60
        // Real numbers when there are some; otherwise a believable example (30m of 2h 49m)
        val screen = if (real != null) maxOf(Distraction.screenTimeSeconds(c), seconds) else (2 * 60 + 49) * 60
        // Two nudges' worth of words, so the preview shows how they change
        fun sample() = NudgeOverlay.Info(
            pkg = pkg,
            label = label,
            headline = NudgeWords.headline(c, label),
            appSeconds = seconds,
            screenSeconds = screen,
            line = NudgeWords.line(c, label, seconds, 1),
            nextUp = nextOpenLabor(c),
            nudgeNumber = today.nudges + 1
        )
        NudgeOverlay.preview(c, sample(), sample())
    }

    private fun nextOpenLabor(c: Context): String? = try {
        val prefs = c.getSharedPreferences("forge_widget_prefs", Context.MODE_PRIVATE)
        val arr = org.json.JSONArray(prefs.getString("labors_json", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { !it.optBoolean("done", false) }
            ?.optString("name")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
