package com.forge.app.alarm

import android.app.AlertDialog
import android.app.Dialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.forge.app.R
import com.forge.app.ui.kit.Kit
import com.forge.app.util.Photos
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CoroutineScope
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The alarm list, bedtime and the alarm editor, opened from Today. */
object AlarmUi {

    private val DAY_ORDER = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
    private val DAY_SHORT = mapOf(
        Calendar.MONDAY to "Mon", Calendar.TUESDAY to "Tue", Calendar.WEDNESDAY to "Wed", Calendar.THURSDAY to "Thu",
        Calendar.FRIDAY to "Fri", Calendar.SATURDAY to "Sat", Calendar.SUNDAY to "Sun"
    )
    private val WEEKDAYS = setOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
    private val WEEKEND = setOf(Calendar.SATURDAY, Calendar.SUNDAY)

    /** Amount choices per mission, and the default. */
    private fun amounts(mission: String): Pair<List<Int>, Int> = when (mission) {
        "pushups", "squats" -> listOf(5, 10, 15, 20, 30) to 15
        "steps" -> listOf(20, 30, 50, 100) to 30
        "math" -> listOf(3, 5, 8) to 3
        "memory" -> listOf(2, 3, 4) to 3
        else -> emptyList<Int>() to 0
    }

    private fun amountWord(mission: String) = when (mission) {
        "pushups" -> "push-ups"; "squats" -> "squats"; "steps" -> "steps"; "math" -> "sums"; "memory" -> "rounds"; else -> ""
    }

    private fun about(mission: String) = when (mission) {
        "pushups" -> "Counted by the front camera. Lie side-on to the phone."
        "squats" -> "Counted by the front camera. Stand where it can see you head to feet."
        "steps" -> "Counted by the phone's motion sensor while you walk around."
        "scan" -> "Scan a barcode or QR code you saved, on something away from your bed, like the toothpaste in the bathroom."
        "type" -> "Type a line exactly, sometimes one of your own goals. Hard to do half asleep."
        "memory" -> "Watch squares light up and tap them back in order. Each round is longer."
        else -> "Sums like 37 + 48 or 7 × 13."
    }

    fun time(c: Context, hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) }
        return SimpleDateFormat(if (DateFormat.is24HourFormat(c)) "HH:mm" else "h:mm a", Locale.getDefault()).format(cal.time)
    }

    fun time(c: Context, at: Long): String =
        SimpleDateFormat(if (DateFormat.is24HourFormat(c)) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(at))

    fun daysText(days: Set<Int>): String = when {
        days.isEmpty() -> "Once"
        days.size == 7 -> "Every day"
        days == WEEKDAYS -> "Weekdays"
        days == WEEKEND -> "Weekends"
        else -> DAY_ORDER.filter { it in days }.joinToString(" ") { DAY_SHORT[it]!! }
    }

    private fun dayWord(at: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        return when {
            cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> "Today"
            cal.get(Calendar.YEAR) == tomorrow.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == tomorrow.get(Calendar.DAY_OF_YEAR) -> "Tomorrow"
            else -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(at))
        }
    }

    /** For Today's tile: (time, "Tomorrow · Push-ups") for the next alarm, or null when none is on. */
    fun tileLine(c: Context): Pair<String, String>? {
        val (a, at) = AlarmStore.next(c) ?: return null
        return time(c, a.hour, a.minute) to "${dayWord(at)} · ${a.challengeText}"
    }

    /** The line on Today's card. */
    fun cardLine(c: Context): String {
        val (a, at) = AlarmStore.next(c) ?: return "Alarms you switch off with a mission"
        return "${dayWord(at)} ${time(c, a.hour, a.minute)} · ${a.challengeText}"
    }

    fun open(c: Context, scope: CoroutineScope, onChange: () -> Unit = {}) {
        AlarmService.ensureChannel(c)
        AlarmReceiver.channels(c)
        var dialog: Dialog? = null
        val (root, page) = Kit.sheet(c, "Wake-up alarm", "Alarms") { dialog?.dismiss(); onChange() }
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        page.addView(body)

        lateinit var render: () -> Unit
        render = {
            body.removeAllViews()
            warnings(c)?.let { (text, fix) ->
                body.addView(Kit.card(c, background = R.drawable.bg_card_next).apply {
                    addView(Kit.body(c, text))
                    addView(Kit.spacer(c, 8))
                    addView(Kit.accent(c, "Fix it") { fix() })
                })
            }
            body.addView(nextCard(c))
            body.addView(Kit.primary(c, "New alarm") { edit(c, null) { render(); onChange() } }.apply { id = R.id.btn_new_alarm })

            val alarms = AlarmStore.all(c)
            if (alarms.isEmpty()) {
                body.addView(Kit.card(c).apply { addView(Kit.body(c, "No alarms yet. Set one for tomorrow morning.")) })
            }
            alarms.forEach { a -> body.addView(alarmCard(c, a, { edit(c, a) { render(); onChange() } }) { render(); onChange() }) }

            body.addView(Kit.spacer(c, 8))
            body.addView(Kit.label(c, "Bedtime"))
            body.addView(bedtimeCard(c) { render() })

            body.addView(Kit.label(c, "Try a mission"))
            listOf(AlarmStore.MISSIONS.take(4), AlarmStore.MISSIONS.drop(4)).forEach { group ->
                val (row, chips) = Kit.chipRow(c)
                group.forEach { (key, name) -> chips.addView(Kit.chip(c, name, false) { practice(c, key) }) }
                body.addView(row)
            }
            body.addView(Kit.sub(c, "A practice run with no ringing. The alarm keeps ringing until the mission's done; the camera only counts, nothing is recorded or sent anywhere.")
                .apply { setPadding(0, 0, 0, Kit.dp(c, 16)) })
        }
        render()
        dialog = Kit.showFull(c, root)
    }

    private fun nextCard(c: Context): LinearLayout {
        val card = Kit.card(c, background = R.drawable.bg_card_next)
        card.addView(Kit.label(c, "Next alarm", bottom = 2))
        val next = AlarmStore.next(c)
        if (next == null) {
            card.addView(Kit.body(c, "None set", Kit.FG2).apply { id = R.id.tv_alarm_next })
            return card
        }
        val (a, at) = next
        card.addView(TextView(c).apply {
            id = R.id.tv_alarm_next
            text = time(c, a.hour, a.minute)
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        })
        card.addView(Kit.body(c, "${dayWord(at)} · in ${AlarmStore.span(at - System.currentTimeMillis())} · ${a.challengeText}"))
        if (AlarmStore.bedtimeOn(c)) {
            val bed = at - AlarmStore.sleepMinutes(c) * 60_000L
            card.addView(Kit.sub(c, if (bed > System.currentTimeMillis())
                "Bed by ${time(c, bed)} for ${AlarmStore.span(AlarmStore.sleepMinutes(c) * 60_000L)} of sleep"
            else "If you go to bed now: ${AlarmStore.span(at - System.currentTimeMillis())} of sleep", Kit.SOFT).apply { setPadding(0, Kit.dp(c, 4), 0, 0) })
        }
        return card
    }

    private fun alarmCard(c: Context, a: AlarmStore.Alarm, onEdit: () -> Unit, onChange: () -> Unit): LinearLayout {
        val card = Kit.card(c, vertical = false).apply { gravity = Gravity.CENTER_VERTICAL; setOnClickListener { onEdit() } }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.num(c, time(c, a.hour, a.minute), if (a.enabled) Kit.FG else Kit.FG3).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f) })
        col.addView(Kit.sub(c, listOfNotNull(daysText(a.days), a.challengeText, a.label.ifBlank { null }).joinToString(" · ")))
        val extras = listOfNotNull(
            if (a.sound == "silent") "Vibrate only" else a.soundName.ifBlank { null },
            if (a.snoozeMin > 0) "Snooze ${a.snoozeMin} min ×${a.snoozeMax}" else "No snooze",
            if (a.awakeMin > 0) "Awake check" else null
        )
        col.addView(Kit.sub(c, extras.joinToString(" · "), Kit.FG3))
        card.addView(col, Kit.weight())
        card.addView(Kit.chip(c, if (a.enabled) "On" else "Off", a.enabled) {
            AlarmStore.save(c, a.copy(enabled = !a.enabled))
            if (!a.enabled) toastNext(c, a.copy(enabled = true))
            onChange()
        })
        return card
    }

    private fun bedtimeCard(c: Context, onChange: () -> Unit): LinearLayout {
        val card = Kit.card(c, bottom = 18)
        val on = AlarmStore.bedtimeOn(c)
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Kit.body(c, "Remind me when to go to bed").apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }, Kit.weight())
        head.addView(Kit.chip(c, if (on) "On" else "Off", on) {
            AlarmStore.setBedtime(c, !on)
            if (!on && Build.VERSION.SDK_INT >= 33) {
                Photos.activityOf(c)?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 71)
            }
            onChange()
        }.apply { id = R.id.chip_bedtime; (layoutParams as LinearLayout.LayoutParams).marginEnd = 0 })
        card.addView(head)
        if (!on) {
            card.addView(Kit.sub(c, "Works back from your next alarm, so you get the sleep you're aiming for.").apply { setPadding(0, Kit.dp(c, 6), 0, 0) })
            return card
        }
        card.addView(Kit.sub(c, "Sleep goal").apply { setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 4)) })
        val (sRow, sChips) = Kit.chipRow(c)
        listOf(420 to "7 h", 450 to "7½ h", 480 to "8 h", 510 to "8½ h", 540 to "9 h").forEach { (m, text) ->
            sChips.addView(Kit.chip(c, text, m == AlarmStore.sleepMinutes(c)) {
                AlarmStore.setBedtime(c, true, sleepMin = m); onChange()
            })
        }
        card.addView(sRow)
        card.addView(Kit.sub(c, "Remind me before"))
        val (wRow, wChips) = Kit.chipRow(c)
        listOf(15, 30, 45, 60).forEach { m ->
            wChips.addView(Kit.chip(c, "$m min", m == AlarmStore.windDownMinutes(c)) { AlarmStore.setBedtime(c, true, windDown = m); onChange() })
        }
        card.addView(wRow)
        AlarmStore.bedtimeFor(c)?.let { (a, bed) ->
            val remind = bed - AlarmStore.windDownMinutes(c) * 60_000L
            card.addView(Kit.sub(c, "For your ${time(c, a.hour, a.minute)} alarm: reminder at ${time(c, remind)}, bed by ${time(c, bed)}.", Kit.SOFT))
        } ?: card.addView(Kit.sub(c, "Set an alarm and this works out your bedtime."))
        return card
    }

    private fun toastNext(c: Context, a: AlarmStore.Alarm) {
        val at = AlarmStore.nextTrigger(a) ?: return
        Toast.makeText(c, "Rings in ${AlarmStore.span(at - System.currentTimeMillis())}", Toast.LENGTH_SHORT).show()
    }

    private fun practice(c: Context, mission: String) {
        val codeFrom = AlarmStore.all(c).firstOrNull { it.code.isNotBlank() }
        if (mission == "scan" && codeFrom == null) {
            Toast.makeText(c, "Save a code in an alarm first (Scan a code → Save the code)", Toast.LENGTH_LONG).show()
            return
        }
        val go = {
            c.startActivity(Intent(c, AlarmActivity::class.java)
                .putExtra(AlarmStore.EXTRA_PREVIEW, true)
                .putExtra("challenge", mission)
                .putExtra("reps", when (mission) { "steps" -> 15; "memory" -> 2; "math" -> 3; else -> 5 })
                .putExtra("code", codeFrom?.code ?: "")
                .putExtra("codeLabel", codeFrom?.codeLabel ?: ""))
        }
        val activity = Photos.activityOf(c)
        if (mission !in setOf("pushups", "squats", "scan") || activity == null) go()
        else Photos.askCamera(activity) { go() }
    }

    /** Things that would stop the alarm from ringing properly, with a way to fix each. */
    private fun warnings(c: Context): Pair<String, () -> Unit>? {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 33 && !nm.areNotificationsEnabled()) {
            return "Notifications are off for Forge, so alarms can't ring." to {
                c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName))
            }
        }
        if (!AlarmStore.canExact(c) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return "Exact alarms are off for Forge, so alarms may ring a few minutes late." to {
                c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")))
            }
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            return "Forge can't open the mission over the lock screen. Allow full-screen alerts." to {
                c.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")))
            }
        }
        return null
    }

    // ── sound picker ──

    /** Alarm sounds on the phone, each previewed when tapped. Calls [onPick] with (uri, name). */
    private fun pickSound(c: Context, current: String, onPick: (String, String) -> Unit) {
        val names = mutableListOf("Phone's alarm sound", "Silent (vibrate only)")
        val uris = mutableListOf("", "silent")
        try {
            val rm = RingtoneManager(c).apply { setType(RingtoneManager.TYPE_ALARM) }
            val cursor = rm.cursor
            while (cursor.moveToNext() && names.size < 60) {
                names.add(cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX))
                uris.add(rm.getRingtoneUri(cursor.position).toString())
            }
        } catch (_: Exception) {}
        var chosen = uris.indexOf(current).coerceAtLeast(0)
        var playing: Ringtone? = null
        fun stop() { try { playing?.stop() } catch (_: Exception) {}; playing = null }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Alarm sound")
            .setSingleChoiceItems(names.toTypedArray(), chosen) { _, which ->
                chosen = which
                stop()
                val uri = when (uris[which]) {
                    "silent" -> null
                    "" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    else -> Uri.parse(uris[which])
                }
                if (uri != null) try {
                    playing = RingtoneManager.getRingtone(c, uri)?.apply {
                        audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                        play()
                    }
                } catch (_: Exception) {}
            }
            .setPositiveButton("Use this") { _, _ -> onPick(uris[chosen], if (chosen == 0) "" else names[chosen]) }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { stop() }
            .show()
    }

    // ── editor ──

    private fun edit(c: Context, existing: AlarmStore.Alarm?, done: () -> Unit) {
        var a = existing ?: AlarmStore.Alarm(AlarmStore.newId(c), 6, 30, WEEKDAYS)
        val days = a.days.toMutableSet()

        var dialog: Dialog? = null
        val (root, page) = Kit.sheet(c, "Wake-up alarm", if (existing == null) "New alarm" else "Edit alarm") { dialog?.dismiss() }
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        page.addView(body)
        val label = Kit.input(c, "Label (optional)").apply { setText(a.label) }

        fun section(title: String) = body.addView(Kit.label(c, title).apply { setPadding(0, Kit.dp(c, 6), 0, 0) })
        fun chips(options: List<Pair<String, Boolean>>, onTap: (Int) -> Unit) {
            val (row, box) = Kit.chipRow(c)
            options.forEachIndexed { i, (t, on) -> box.addView(Kit.chip(c, t, on) { onTap(i) }) }
            body.addView(row)
        }
        fun note(text: String) = body.addView(Kit.sub(c, text).apply { setPadding(0, 0, 0, Kit.dp(c, 12)) })

        lateinit var render: () -> Unit
        render = {
            body.removeAllViews()
            val preview = a.copy(days = days.toSet(), enabled = true)
            body.addView(Kit.card(c, background = R.drawable.bg_card_next).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(TextView(c).apply {
                    text = time(c, a.hour, a.minute)
                    setTextColor(Kit.FG)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    minimumHeight = Kit.dimen(c, R.dimen.tap_min)
                    setOnClickListener {
                        TimePickerDialog(c, R.style.ForgeDialogTheme, { _, h, m -> a = a.copy(hour = h, minute = m); render() }, a.hour, a.minute, DateFormat.is24HourFormat(c)).show()
                    }
                })
                val at = AlarmStore.nextTrigger(preview)
                addView(Kit.sub(c, if (at != null) "Rings in ${AlarmStore.span(at - System.currentTimeMillis())} · tap the time to change it" else "Tap the time to change it").apply { gravity = Gravity.CENTER })
            })

            section("Repeat")
            chips(listOf("Weekdays" to (days == WEEKDAYS), "Every day" to (days.size == 7), "Weekends" to (days == WEEKEND), "Once" to days.isEmpty())) { i ->
                days.clear()
                when (i) { 0 -> days.addAll(WEEKDAYS); 1 -> days.addAll(DAY_ORDER); 2 -> days.addAll(WEEKEND) }
                render()
            }
            chips(DAY_ORDER.map { DAY_SHORT[it]!! to (it in days) }) { i ->
                val d = DAY_ORDER[i]; if (d in days) days.remove(d) else days.add(d); render()
            }
            note(daysText(days) + if (days.isEmpty()) ": turns itself off after ringing" else "")

            section("Mission to switch it off")
            // Moving missions on one row, thinking ones on the next, so none hide off the edge
            listOf(AlarmStore.MISSIONS.take(4), AlarmStore.MISSIONS.drop(4)).forEach { group ->
                chips(group.map { (k, n) -> n to (a.challenge == k) }) { i ->
                    val key = group[i].first
                    val (choices, def) = amounts(key)
                    a = a.copy(challenge = key, reps = if (a.reps in choices) a.reps else def)
                    render()
                }
            }
            val (choices, _) = amounts(a.challenge)
            if (choices.isNotEmpty()) chips(choices.map { "$it ${amountWord(a.challenge)}" to (a.reps == it) }) { i -> a = a.copy(reps = choices[i]); render() }
            if (a.challenge == "scan") {
                body.addView(Kit.accent(c, if (a.code.isBlank()) "Save the code" else "Code saved: ${a.codeLabel.ifBlank { "your code" }} · change") {
                    GmsBarcodeScanning.getClient(c).startScan()
                        .addOnSuccessListener { code ->
                            val value = code.rawValue ?: return@addOnSuccessListener
                            val field = Kit.input(c, "e.g. Toothpaste, shampoo, coffee jar").apply { setText(a.codeLabel) }
                            val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 20), Kit.dp(c, 8), Kit.dp(c, 20), 0); addView(field) }
                            AlertDialog.Builder(c, R.style.ForgeDialogTheme)
                                .setTitle("What's the code on?")
                                .setView(box)
                                .setPositiveButton("Save") { _, _ ->
                                    a = a.copy(code = value, codeLabel = field.text.toString().trim().ifBlank { "your code" })
                                    render()
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                        .addOnFailureListener { e -> Toast.makeText(c, "Scanner unavailable: ${e.message}", Toast.LENGTH_LONG).show() }
                })
            }
            note(about(a.challenge))

            section("Sound")
            body.addView(Kit.card(c, vertical = false).apply {
                id = R.id.btn_alarm_sound
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { pickSound(c, a.sound) { uri, name -> a = a.copy(sound = uri, soundName = name); render() } }
                addView(Kit.body(c, when (a.sound) { "" -> "Phone's alarm sound"; "silent" -> "Silent (vibrate only)"; else -> a.soundName.ifBlank { "Custom sound" } }), Kit.weight())
                addView(Kit.chevron(c))
            })
            if (a.sound != "silent") {
                val volLabel = Kit.sub(c, "Volume ${a.volume}%")
                body.addView(volLabel)
                body.addView(SeekBar(c).apply {
                    id = R.id.sb_alarm_volume
                    max = 18
                    progress = ((a.volume - 10) / 5).coerceIn(0, 18)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                            a = a.copy(volume = 10 + p * 5)
                            volLabel.text = "Volume ${a.volume}%"
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                }, Kit.lp(bottom = Kit.dp(c, 8)))
                body.addView(Kit.sub(c, "Gets louder over"))
                val ramps = listOf(0 to "Off", 15 to "15 s", 30 to "30 s", 60 to "1 min", 120 to "2 min")
                chips(ramps.map { (s, t) -> t to (a.rampSec == s) }) { i -> a = a.copy(rampSec = ramps[i].first); render() }
            }
            chips(listOf("Vibrate" to a.vibrate, "No vibration" to !a.vibrate)) { i -> a = a.copy(vibrate = i == 0); render() }

            section("Snooze")
            val snoozes = listOf(0, 5, 10, 15)
            chips(snoozes.map { (if (it == 0) "No snooze" else "$it min") to (a.snoozeMin == it) }) { i -> a = a.copy(snoozeMin = snoozes[i]); render() }
            if (a.snoozeMin > 0) {
                chips((1..3).map { "${it}×" to (a.snoozeMax == it) }) { i -> a = a.copy(snoozeMax = i + 1); render() }
                note("Up to ${a.snoozeMax} snooze${if (a.snoozeMax == 1) "" else "s"} of ${a.snoozeMin} min. After that, only the mission stops it.")
            } else note("No way out but the mission.")

            section("Are you awake?")
            val checks = listOf(0, 3, 5, 10)
            chips(checks.map { (if (it == 0) "Off" else "After $it min") to (a.awakeMin == it) }) { i -> a = a.copy(awakeMin = checks[i]); render() }
            note(if (a.awakeMin == 0) "Turn it on to make sure you don't fall back asleep."
            else "${a.awakeMin} min after you switch it off, Forge asks if you're up. No answer in 2 minutes and it rings again.")

            section("Label")
            (label.parent as? LinearLayout)?.removeView(label)
            body.addView(label)
            body.addView(Kit.spacer(c, 12))

            body.addView(Kit.primary(c, "Save alarm") {
                if (a.challenge == "scan" && a.code.isBlank()) {
                    Toast.makeText(c, "Save the code you'll scan first", Toast.LENGTH_SHORT).show()
                    return@primary
                }
                val save = {
                    val saved = a.copy(days = days.toSet(), enabled = true, label = label.text.toString().trim())
                    AlarmStore.save(c, saved)
                    toastNext(c, saved)
                    dialog?.dismiss()
                    done()
                }
                val activity = Photos.activityOf(c)
                if (a.challenge in setOf("pushups", "squats", "scan") && activity != null) Photos.askCamera(activity) { granted ->
                    if (!granted) Toast.makeText(c, "Without the camera, this alarm will ask for sums instead", Toast.LENGTH_LONG).show()
                    save()
                } else save()
            }.apply { id = R.id.btn_save_alarm })
            if (existing != null) {
                body.addView(Kit.quiet(c, "Delete alarm") {
                    AlertDialog.Builder(c, R.style.ForgeDialogTheme)
                        .setTitle("Delete this alarm?")
                        .setPositiveButton("Delete") { _, _ -> AlarmStore.delete(c, existing.id); dialog?.dismiss(); done() }
                        .setNegativeButton("Keep", null)
                        .show()
                })
            }
        }
        render()
        dialog = Kit.showFull(c, root)
    }
}
