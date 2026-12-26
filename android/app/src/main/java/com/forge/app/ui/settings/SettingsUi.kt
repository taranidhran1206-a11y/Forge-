package com.forge.app.ui.settings

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.forge.app.BuildConfig
import com.forge.app.OnboardingActivity
import com.forge.app.R
import com.forge.app.alarm.AlarmUi
import com.forge.app.focus.Distraction
import com.forge.app.focus.DistractionService
import com.forge.app.focus.NudgeOverlay
import com.forge.app.sync.Account
import com.forge.app.sync.AccountUi
import com.forge.app.sync.CrossDevice
import com.forge.app.ui.fuel.GoalSheet
import com.forge.app.ui.kit.Kit
import com.forge.app.update.AppCard
import com.forge.app.util.Gemini
import kotlinx.coroutines.launch

/**
 * Settings: everything you can change in Forge, in one place. Each control is the same one the rest of the
 * app uses (the account card from Rank, the nudge settings from Focus, Fuel's goals, the alarm, the coach
 * key, updates), so changing it here or there is the same change.
 */
object SettingsUi {

    fun open(fragment: Fragment, onClose: () -> Unit = {}) {
        val c = fragment.requireContext()
        var dialog: Dialog? = null
        val (root, page) = Kit.sheet(c, "Settings", "Forge ${BuildConfig.VERSION_NAME}") { dialog?.dismiss() }
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        page.addView(body)
        val draw = { render(fragment, body) }
        draw()
        // Coming back from Android's settings (usage access, overlays, battery): show what changed
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) draw() }
        fragment.viewLifecycleOwner.lifecycle.addObserver(watch)
        dialog = Kit.showFull(c, root).apply {
            setOnDismissListener {
                fragment.viewLifecycleOwner.lifecycle.removeObserver(watch)
                onClose()
            }
        }
    }

    private fun render(fragment: Fragment, body: LinearLayout) {
        if (!fragment.isAdded) return
        val c = fragment.requireContext()
        val redraw = { render(fragment, body) }
        body.removeAllViews()

        // ── Account and sync ──
        if (Account.configured) {
            body.addView(Kit.label(c, "Account and sync"))
            val account = Kit.card(c)
            AccountUi.bindCard(fragment, account)
            body.addView(account)

            body.addView(Kit.label(c, "Your devices"))
            body.addView(devices(c))
        }

        // ── Time tracker and nudges ──
        body.addView(Kit.label(c, "Time tracker and nudges"))
        val tracker = Kit.card(c)
        val on = Distraction.isEnabled(c)
        tracker.addView(line(c, "Time tracker", if (on) "Counting time in your distracting apps and nudging you" else "Off",
            Kit.chip(c, if (on) "On" else "Off", on) {
                if (Distraction.isEnabled(c)) {
                    Distraction.setEnabled(c, false)
                    DistractionService.stop(c)
                } else {
                    Distraction.setEnabled(c, true)
                    if (!Distraction.hasUsageAccess(c)) NudgeControls.openUsageAccess(c) else DistractionService.start(c)
                }
                redraw()
            }))
        val apps = Distraction.chosenApps(c)
        tracker.addView(line(c, "Distracting apps", if (apps == null) "Forge's list (social, video, games) · tap to choose your own"
            else "${apps.size} app${if (apps.size == 1) "" else "s"} you chose · tap to change") {
            NudgeControls.pickApps(c, redraw)
        })
        tracker.addView(Kit.row(c, "Stop screen after").apply { setPadding(0, Kit.dp(c, 12), 0, Kit.dp(c, 6)) })
        val (chipScroll, chips) = Kit.chipRow(c)
        val stop = Distraction.stopAfterMinutes(c)
        (listOf(0 to "Off", 20 to "20 min", 30 to "30 min") + if (BuildConfig.DEBUG) listOf(2 to "2 min (test)") else emptyList())
            .forEach { (minutes, text) ->
                chips.addView(Kit.chip(c, text, stop == minutes) {
                    Distraction.setStopAfterMinutes(c, minutes)
                    if (minutes > 0 && !NudgeOverlay.canShow(c)) NudgeControls.openOverlay(c)
                    redraw()
                })
            }
        tracker.addView(chipScroll)
        tracker.addView(Kit.sub(c, if (stop > 0) "The pill every 5 min until then. After $stop min in one app today, the stop screen."
            else "Only the pill, every 5 min in an app.").apply { setPadding(0, Kit.dp(c, 6), 0, 0) })
        val goals = Distraction.goals(c)
        tracker.addView(line(c, "Your goals", if (goals.isEmpty()) "None yet. Nudges bring them up" else goals.joinToString(" · ")) {
            NudgeControls.editGoals(c, redraw)
        })
        tracker.addView(line(c, "Preview the nudge", "The pill, then the stop screen, over Forge") { NudgeControls.preview(c) })
        body.addView(tracker)

        // ── Permissions ──
        body.addView(Kit.label(c, "Permissions"))
        val perms = Kit.card(c)
        val notify = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        perms.addView(permission(c, "Notifications", "Focus calls, reminders, the alarm and updates", notify) {
            NudgeControls.openNotificationSettings(c)
        })
        perms.addView(permission(c, "Usage access", "Lets the time tracker see which app is open", Distraction.hasUsageAccess(c)) {
            NudgeControls.openUsageAccess(c)
        })
        perms.addView(permission(c, "Show over other apps", "The nudge pill and the stop screen", NudgeOverlay.canShow(c)) {
            NudgeControls.openOverlay(c)
        })
        perms.addView(permission(c, "Battery unrestricted", "Stops Samsung and others closing the tracker", Distraction.isBatteryUnrestricted(c)) {
            NudgeControls.askBatteryUnrestricted(c)
        })
        body.addView(perms)

        // ── Fuel, alarm, coach ──
        body.addView(Kit.label(c, "Reminders, Fuel and coach"))
        val more = Kit.card(c)
        more.addView(line(c, "Reflection reminder", com.forge.app.ui.reflect.ReflectReminder.line(c),
            Kit.chip(c, if (com.forge.app.ui.reflect.ReflectReminder.isOn(c)) "On" else "Off", com.forge.app.ui.reflect.ReflectReminder.isOn(c)) {
                com.forge.app.ui.reflect.ReflectReminder.set(c, !com.forge.app.ui.reflect.ReflectReminder.isOn(c))
                redraw()
            }))
        more.addView(line(c, "Reminder time", "Tap to change when it comes") {
            val m = com.forge.app.ui.reflect.ReflectReminder.minuteOfDay(c)
            android.app.TimePickerDialog(c, R.style.ForgeDialogTheme, { _, hour, minute ->
                com.forge.app.ui.reflect.ReflectReminder.set(c, true, hour * 60 + minute)
                redraw()
            }, m / 60, m % 60, android.text.format.DateFormat.is24HourFormat(c)).show()
        })
        more.addView(line(c, "Fuel goals", "Calories and protein for each day") {
            GoalSheet.open(c, scope = fragment.viewLifecycleOwner.lifecycleScope) { redraw() }
        })
        more.addView(line(c, "Push-up alarm", AlarmUi.cardLine(c)) {
            AlarmUi.open(c, fragment.viewLifecycleOwner.lifecycleScope) { redraw() }
        })
        val key = Gemini.savedKey(c)
        more.addView(line(c, "Coach API key", if (key.isEmpty()) "Using Forge's own key" else "Your own key, ending ${key.takeLast(4)}") {
            editCoachKey(c, redraw)
        })
        body.addView(more)

        // ── Health Connect ──
        body.addView(Kit.label(c, "Health Connect"))
        body.addView(healthCard(fragment, redraw))

        // ── Widgets ──
        body.addView(Kit.label(c, "Widgets"))
        val widgets = Kit.card(c)
        val calWanted = com.forge.app.widget.CalendarNext.wanted(c)
        val calOn = com.forge.app.widget.CalendarNext.on(c)
        widgets.addView(line(c, "Calendar on Today's plan",
            when {
                calOn -> "Shows your next event from this phone's calendars"
                calWanted -> "Needs calendar access: tap On to allow it"
                else -> "Off: the widget shows your next labor"
            },
            Kit.chip(c, if (calOn) "On" else "Off", calOn) {
                if (calOn) {
                    com.forge.app.widget.CalendarNext.setWanted(c, false)
                } else {
                    com.forge.app.widget.CalendarNext.setWanted(c, true)
                    if (!com.forge.app.widget.CalendarNext.allowed(c)) {
                        androidx.core.app.ActivityCompat.requestPermissions(
                            fragment.requireActivity(), arrayOf(Manifest.permission.READ_CALENDAR), 7960
                        )
                    }
                }
                com.forge.app.util.WidgetHelper.pushAll(c)
                redraw()
            }))
        widgets.addView(Kit.sub(c, "Add Forge's widgets from your home screen: Today's plan, Focus, Fuel, and Rank and streak.", Kit.FG2)
            .apply { setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 4)) })
        body.addView(widgets)

        // ── This app ──
        val appLabel = Kit.label(c, "This app")
        val app = Kit.card(c)
        body.addView(appLabel)
        body.addView(app)
        AppCard.bind(fragment, appLabel, app)

        // ── Help ──
        body.addView(Kit.label(c, "Help"))
        val help = Kit.card(c)
        help.addView(line(c, "Show the welcome again", "Sign-in and the permission steps from the first launch") {
            OnboardingActivity.reset(c)
            c.startActivity(Intent(c, OnboardingActivity::class.java).putExtra("replay", true))
        })
        body.addView(help)
    }

    /** This device and every other device that has sent its numbers, with today's screen time. */
    private fun devices(c: Context): LinearLayout {
        val card = Kit.card(c)
        val me = CrossDevice.thisDevice(c)
        val today = CrossDevice.others(c).associateBy { it.device }
        card.addView(line(c, "${CrossDevice.deviceName(c)} · this ${me.kind}",
            "Today ${Distraction.minutesText(me.totalSeconds)} of screen time · ${me.nudges} nudges"))
        val known = CrossDevice.known(c)
        known.forEach { d ->
            val seen = if (d.seenAt > 0) "synced " + DateUtils.getRelativeTimeSpanString(d.seenAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) else "not synced yet"
            val t = today[d.device]
            card.addView(line(c, "${d.name} · ${d.kind}",
                (if (t != null) "Today ${Distraction.minutesText(t.totalSeconds)} · " else "Nothing tracked today · ") + seen))
        }
        if (known.isEmpty()) {
            card.addView(Kit.sub(c, if (Account.user(c) == null)
                "Sign in above, then sign in to Forge on your tablet with the same Google account. Each device's screen time shows here and on Focus."
            else "Your tablet or other phone shows up here once Forge on it is signed in with the same Google account and its time tracker is on. The website shows everything too.",
                Kit.FG3).apply { setPadding(0, Kit.dp(c, 10), 0, 0) })
        }
        return card
    }

    private fun editCoachKey(c: Context, onDone: () -> Unit) {
        val input = EditText(c).apply {
            hint = "Paste your Gemini API key"
            setText(Gemini.savedKey(c))
            setTextColor(0xFFF5F5F5.toInt())
            setHintTextColor(0xFF9E9E9E.toInt())
            setBackgroundResource(R.drawable.bg_input)
            setPadding(36, 28, 36, 28)
            setSingleLine(true)
        }
        val box = FrameLayout(c).apply { setPadding(48, 24, 48, 0); addView(input) }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Coach API key")
            .setMessage("Leave empty to use Forge's own key.")
            .setView(box)
            .setPositiveButton("Save") { _, _ -> Gemini.saveKey(c, input.text.toString()); onDone() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── pieces ──

    /** A setting: its name, what it's set to now, and either a control on the right or the whole row tappable. */
    /** Sending meals, workouts and weight to Health Connect, for other apps on this phone. */
    private fun healthCard(fragment: Fragment, redraw: () -> Unit): View {
        val c = fragment.requireContext()
        val H = com.forge.app.health.HealthExport
        val card = Kit.card(c)
        val status = H.status(c)
        if (status != androidx.health.connect.client.HealthConnectClient.SDK_AVAILABLE) {
            val update = status == androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED
            card.addView(line(c, "Send to Health Connect",
                if (update) "Health Connect needs installing or updating first · tap to get it"
                else "Health Connect isn't available on this device") {
                if (update) try { c.startActivity(H.installIntent()) } catch (_: Exception) {}
            })
            return card
        }
        val on = H.enabled(c)
        val last = H.lastSent(c)
        val error = H.lastError(c)
        val state = when {
            !on -> "Meals with calories and macros, workouts and body weight, for apps that read Health Connect"
            error != null -> error
            last == 0L -> "On · sending shortly"
            System.currentTimeMillis() - last < 60_000 -> "On · sent just now"
            else -> "On · sent " + DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        }
        card.addView(line(c, "Send to Health Connect", state,
            Kit.chip(c, if (on) "On" else "Off", on) {
                if (on) {
                    H.setEnabled(c, false)
                    redraw()
                } else {
                    com.forge.app.health.HealthConnectActivity.open(c, ask = true)
                }
            }))
        if (on) {
            card.addView(line(c, "Send now", "Brings Health Connect up to date with the last 30 days") {
                fragment.viewLifecycleOwner.lifecycleScope.launch {
                    val n = try { H.export(c) } catch (e: Exception) { -1 }
                    android.widget.Toast.makeText(c, when {
                        n < 0 -> "Couldn't send: ${H.lastError(c) ?: "Health Connect didn't answer"}"
                        n == 0 -> "Health Connect is already up to date"
                        else -> "Sent $n change${if (n == 1) "" else "s"} to Health Connect"
                    }, android.widget.Toast.LENGTH_SHORT).show()
                    redraw()
                }
            })
            card.addView(line(c, "Open Health Connect", "See what Forge wrote, or change its permissions") {
                try { c.startActivity(H.manageIntent(c)) } catch (_: Exception) {}
            })
            // Permissions can be taken away in Health Connect: say so here
            fragment.viewLifecycleOwner.lifecycleScope.launch {
                if (H.granted(c).isEmpty() && H.enabled(c)) {
                    card.addView(Kit.sub(c, "Forge isn't allowed to write to Health Connect any more. Turn this off and on to allow it.", Kit.AMBER)
                        .apply { setPadding(0, Kit.dp(c, 6), 0, 0) })
                }
            }
        }
        return card
    }

    private fun line(c: Context, title: String, value: String, control: View? = null, onClick: (() -> Unit)? = null): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Kit.dimen(c, R.dimen.tap_min)
            setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 10))
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                val tv = TypedValue()
                c.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { onClick() }
            }
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.row(c, title))
        if (value.isNotEmpty()) col.addView(Kit.sub(c, value))
        row.addView(col, Kit.weight())
        when {
            control != null -> row.addView(control.apply {
                (layoutParams as? LinearLayout.LayoutParams)?.let { it.marginEnd = 0; it.marginStart = Kit.dp(c, 12) }
            })
            onClick != null -> row.addView(TextView(c).apply {
                text = "›"
                setTextColor(Kit.FG3)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setPadding(Kit.dp(c, 12), 0, 0, 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }
        return row
    }

    private fun permission(c: Context, title: String, value: String, done: Boolean, fix: () -> Unit): View =
        line(c, title, value, if (done) TextView(c).apply {
            text = "Allowed"
            setTextColor(0xFF4CC38A.toInt())
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, c.resources.getDimension(R.dimen.t_small))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        } else Kit.chip(c, "Allow", true) { fix() })
}
