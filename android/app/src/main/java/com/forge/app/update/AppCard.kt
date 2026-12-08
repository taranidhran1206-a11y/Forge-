package com.forge.app.update

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.forge.app.BuildConfig
import com.forge.app.R
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.launch

/**
 * The "This app" cards on the Rank page: updates (check, update in place) and how to get
 * Today's plan and the focus timer into Samsung's Now Bar on the lock screen.
 */
object AppCard {

    fun bind(fragment: Fragment, label: TextView, card: LinearLayout) {
        label.visibility = View.VISIBLE
        card.visibility = View.VISIBLE
        render(fragment, card)
    }

    private fun render(fragment: Fragment, card: LinearLayout, busy: Boolean = false) {
        if (!fragment.isAdded) return
        val c = fragment.requireContext()
        card.removeAllViews()

        // ── updates ──
        val pending = Updater.pending(c)
        card.addView(Kit.twoColumn(c, "Forge ${BuildConfig.VERSION_NAME}", if (pending != null) "${pending.versionName} is ready" else "", bold = true,
            rightColor = Kit.RED_TEXT))
        val checked = Updater.lastChecked(c)
        card.addView(Kit.sub(c, when {
            busy -> "Checking…"
            pending != null -> pending.notes.lineSequence().firstOrNull()?.ifBlank { null } ?: "New features and fixes. Your data stays."
            checked > 0 -> "Up to date · checked " + DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
            else -> "Forge checks for updates by itself and updates in place: no more uninstalling."
        }).apply { id = R.id.tv_update_status; setPadding(0, Kit.dp(c, 2), 0, Kit.dp(c, 10)) })
        if (pending != null) {
            card.addView(Kit.primary(c, "Update to ${pending.versionName}") {
                val activity = fragment.activity ?: return@primary
                Updater.start(activity, fragment.viewLifecycleOwner.lifecycleScope, pending)
            }.apply { id = R.id.btn_update })
        } else {
            card.addView(Kit.secondary(c, "Check for updates") {
                render(fragment, card, busy = true)
                fragment.viewLifecycleOwner.lifecycleScope.launch {
                    val r = Updater.check(c, force = true)
                    render(fragment, card)
                    if (r == null && fragment.isAdded) {
                        Toast.makeText(c, if (Updater.lastChecked(c) > System.currentTimeMillis() - 10_000) "You're on the newest Forge"
                            else "Couldn't reach GitHub. Try again when you're online.", Toast.LENGTH_SHORT).show()
                    }
                }
            }.apply { id = R.id.btn_check_update })
        }

        // ── Now Bar ──
        card.addView(View(c).apply { setBackgroundColor(Kit.LINE) }, Kit.lp(h = Kit.dp(c, 1), top = Kit.dp(c, 14), bottom = Kit.dp(c, 14)))
        card.addView(Kit.row(c, "Lock screen Now Bar"))
        val promote = LiveNotif.canPromote(c)
        card.addView(Kit.sub(c, buildString {
            append("Today's plan and the focus timer are live notifications")
            append(when (promote) {
                true -> " (on for Forge)."
                false -> ", but they're turned off for Forge. Turn them on first."
                null -> "."
            })
            append(" Samsung puts only apps it has approved in the Now Bar by itself. For Forge: Settings → Developer options → turn on \"Live notifications for all apps\".")
        }).apply { setPadding(0, Kit.dp(c, 2), 0, Kit.dp(c, 4)) })
        card.addView(Kit.sub(c, "No Developer options? Settings → About phone → Software information → tap Build number 7 times.", Kit.FG3)
            .apply { setPadding(0, 0, 0, Kit.dp(c, 10)) })
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Kit.chip(c, "Developer options", false) { LiveNotif.openDeveloperOptions(c) }.apply { id = R.id.chip_dev_options })
        row.addView(Kit.chip(c, "Live notification settings", false) { LiveNotif.openSettings(c) })
        card.addView(row)
    }
}

/** Android 16 Live Updates (Samsung's live notifications and Now Bar), reached by name so Forge builds on SDK 34. */
object LiveNotif {
    /** Notification.EXTRA_SHORT_CRITICAL_TEXT: the few characters shown in the status bar chip and Now Bar pill. */
    const val EXTRA_SHORT_TEXT = "android.shortCriticalText"

    /** NotificationManager.canPostPromotedNotifications() on Android 16+, null before. */
    fun canPromote(c: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 36) return null
        return try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE)
            nm.javaClass.getMethod("canPostPromotedNotifications").invoke(nm) as? Boolean
        } catch (_: Exception) {
            null
        }
    }

    fun openSettings(c: Context) {
        val tries = listOf(
            Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS").putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
        )
        open(c, tries)
    }

    fun openDeveloperOptions(c: Context) {
        open(c, listOf(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)))
    }

    private fun open(c: Context, tries: List<Intent>) {
        for (i in tries) {
            try {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(c, "Couldn't open Settings", Toast.LENGTH_SHORT).show()
    }
}
