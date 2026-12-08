package com.forge.app.ui.gym

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.forge.app.R
import com.forge.app.gym.ExerciseNote
import com.forge.app.gym.GymCatalogue
import com.forge.app.gym.GymDatabase
import com.forge.app.gym.GymSet
import com.forge.app.gym.Muscles
import com.forge.app.gym.Strength
import com.forge.app.gym.Workout
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A finished workout: stats, the muscles it hit, records, exercises, and a card to share. */
object WorkoutReport {

    data class Data(
        val workout: Workout,
        val sets: List<GymSet>,
        val notes: List<ExerciseNote>,
        val prs: List<Strength.Pr>
    ) {
        val minutes get() = (((workout.endedAt ?: System.currentTimeMillis()) - workout.startedAt) / 60000).toInt()
        val volume get() = sets.sumOf { it.weightKg * it.reps }
        val exercises get() = sets.sortedBy { it.position }.map { it.exercise }.distinct()
    }

    suspend fun load(c: Context, workoutId: Long, prs: List<Strength.Pr>? = null): Data? = withContext(Dispatchers.IO) {
        val dao = GymDatabase.get(c).gymDao()
        val w = dao.workout(workoutId) ?: return@withContext null
        val sets = dao.setsForNow(workoutId).filter { it.done == 1 }
        val notes = dao.notesForNow(workoutId).filter { it.workoutId == workoutId }
        // Records against what came before this workout only
        val records = prs ?: Strength.prs(sets, sets.map { it.exercise }.distinct()
            .associateWith { n -> dao.historyOf(n).filter { it.startedAt < w.startedAt } })
        Data(w, sets, notes, records)
    }

    fun heatOf(c: Context, sets: List<GymSet>): Map<String, Float> =
        Muscles.heat(sets.filter { it.setType != "warmup" }.map { it.exercise }, { GymCatalogue.find(c, it) },
            sets.associate { it.exercise to it.bodyPart })

    /**
     * [justFinished]: the "Workout saved" screen after Finish, with [extra] (e.g. the labor it ticked).
     * Otherwise it's a past workout, which can be deleted.
     */
    fun show(c: Context, scope: CoroutineScope, data: Data, justFinished: Boolean, extra: String? = null) {
        var dialog: Dialog? = null
        val date = SimpleDateFormat("EEEE, MMM d · h:mm a", Locale.getDefault()).format(Date(data.workout.startedAt))
        val (root, page) = Kit.sheet(c,
            if (justFinished) (if (data.prs.isNotEmpty()) "Workout saved · new records" else "Workout saved") else date,
            data.workout.name) { dialog?.dismiss() }
        if (justFinished) page.addView(Kit.sub(c, date).apply { setPadding(0, 0, 0, Kit.dp(c, 12)) })

        val (stats, _) = Kit.statsCard(c,
            "${data.minutes} min" to "Time",
            Strength.kg(data.volume) to "Volume",
            "${data.sets.size}" to "Sets")
        page.addView(stats)

        page.addView(Kit.label(c, "Muscles worked"))
        val mapCard = Kit.card(c, bottom = 18)
        mapCard.addView(MuscleMapView(c).apply {
            id = R.id.mm_workout
            side = MuscleMapView.Side.BOTH
            heat(heatOf(c, data.sets))
            contentDescription = "Muscles this workout worked"
        }, Kit.lp(h = Kit.dp(c, 260)))
        mapCard.addView(Kit.sub(c, "Brighter red: more sets for that muscle.", Kit.FG3).apply { gravity = Gravity.CENTER; setPadding(0, Kit.dp(c, 8), 0, 0) })
        page.addView(mapCard)

        if (data.prs.isNotEmpty()) {
            page.addView(Kit.label(c, "New records"))
            val rec = Kit.card(c, bottom = 18)
            data.prs.forEach { rec.addView(Kit.twoColumn(c, it.exercise, "${it.kind} ${it.value}", rightColor = Kit.RED_TEXT)) }
            page.addView(rec)
        }

        page.addView(Kit.label(c, "Exercises"))
        val list = Kit.card(c, bottom = 18).apply { setPadding(paddingLeft, Kit.dp(c, 8), paddingRight, Kit.dp(c, 8)) }
        data.exercises.forEach { name ->
            val sets = data.sets.filter { it.exercise == name }
            val best = sets.filter { it.setType != "warmup" }.maxByOrNull { Strength.e1rm(it.weightKg, it.reps) } ?: sets.first()
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 8))
                setOnClickListener { ExerciseUi.show(c, scope, name) }
            }
            row.addView(GymKit.thumb(c, GymCatalogue.find(c, name), name, 40))
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(Kit.body(c, name).apply { setTypeface(typeface, Typeface.BOLD) })
            val superset = sets.first().superset > 0
            col.addView(Kit.sub(c, "${sets.size} set${if (sets.size == 1) "" else "s"} · best ${Strength.plain(best.weightKg)} kg × ${best.reps}" +
                if (superset) " · superset" else ""))
            data.notes.firstOrNull { it.exercise == name }?.let { col.addView(Kit.sub(c, "“${it.text}”", Kit.SOFT)) }
            row.addView(col, Kit.weight())
            list.addView(row)
        }
        page.addView(list)
        extra?.let { page.addView(Kit.sub(c, it).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, Kit.dp(c, 12)) }) }

        page.addView(Kit.primary(c, "Share workout") { share(c, data) }.apply { id = R.id.btn_share_workout })
        if (justFinished) {
            page.addView(Kit.secondary(c, "Done") { dialog?.dismiss() }.apply { id = R.id.btn_summary_done })
        } else {
            page.addView(Kit.quiet(c, "Delete workout") {
                AlertDialog.Builder(c, R.style.ForgeDialogTheme)
                    .setTitle("Delete this workout?")
                    .setMessage("Its sets and notes go too.")
                    .setPositiveButton("Delete") { _, _ ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val dao = GymDatabase.get(c).gymDao()
                                dao.deleteSetsFor(data.workout.id)
                                dao.deleteNotesFor(data.workout.id)
                                dao.deleteWorkout(data.workout.id)
                            }
                            dialog?.dismiss()
                        }
                    }
                    .setNegativeButton("Keep", null)
                    .show()
            })
        }
        dialog = Kit.showFull(c, root)
    }

    // ── the share card ──

    /** The picture that gets shared: Forge's mark, the stats, the heat map and the top lifts. */
    fun card(c: Context, data: Data): View {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0A0A0A.toInt())
            setPadding(Kit.dp(c, 22), Kit.dp(c, 22), Kit.dp(c, 22), Kit.dp(c, 18))
        }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(c).apply {
            text = "FORGE"
            setTextColor(Kit.RED)
            letterSpacing = 0.3f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT_BOLD)
        }, Kit.weight())
        top.addView(Kit.mono(c, SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(data.workout.startedAt)), Kit.FG2))
        box.addView(top)
        box.addView(TextView(c).apply {
            text = data.workout.name
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 14))
        })
        val stats = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        fun stat(v: String, l: String) = stats.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(Kit.num(c, v))
            addView(Kit.label(c, l, bottom = 0))
        }, Kit.weight())
        stat("${data.minutes}m", "Time")
        stat(Strength.kg(data.volume), "Volume")
        stat("${data.sets.size}", "Sets")
        if (data.prs.isNotEmpty()) stat("${data.prs.size}", "Records")
        box.addView(stats)
        box.addView(MuscleMapView(c).apply {
            side = MuscleMapView.Side.BOTH
            heat(heatOf(c, data.sets))
        }, Kit.lp(h = Kit.dp(c, 280), top = Kit.dp(c, 14), bottom = Kit.dp(c, 12)))
        data.exercises.take(6).forEach { name ->
            val sets = data.sets.filter { it.exercise == name }
            val best = sets.filter { it.setType != "warmup" }.maxByOrNull { Strength.e1rm(it.weightKg, it.reps) } ?: sets.first()
            val pr = data.prs.any { it.exercise == name }
            box.addView(Kit.twoColumn(c, (if (pr) "★ " else "") + name, "${sets.size} × ${Strength.plain(best.weightKg)}kg×${best.reps}",
                rightColor = if (pr) Kit.RED_TEXT else Kit.SOFT))
        }
        if (data.exercises.size > 6) box.addView(Kit.sub(c, "+ ${data.exercises.size - 6} more"))
        box.addView(Kit.sub(c, "Logged with Forge", Kit.FG3).apply { gravity = Gravity.END; setPadding(0, Kit.dp(c, 12), 0, 0) })
        return box
    }

    fun share(c: Context, data: Data) {
        try {
            val view = card(c, data)
            val width = Kit.dp(c, 380)
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val bmp = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            val dir = File(c.cacheDir, "share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "forge-workout-${data.workout.id}.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "${data.workout.name}: ${data.sets.size} sets, ${Strength.kg(data.volume)} in ${data.minutes} min")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            c.startActivity(Intent.createChooser(send, "Share workout").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            Toast.makeText(c, "Couldn't make the picture: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
