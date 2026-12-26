package com.forge.app.ui.gym

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.forge.app.R
import app.talktofit.exerciseplayer.ExercisePlayerView
import app.talktofit.exerciseplayer.ExerciseSex
import app.talktofit.exerciseplayer.ExerciseTheme
import com.forge.app.gym.Equipment
import com.forge.app.gym.Exercise3D
import com.forge.app.gym.ExerciseNote
import com.forge.app.gym.ExercisePhotos
import com.forge.app.gym.GymCatalogue
import com.forge.app.gym.GymDatabase
import com.forge.app.gym.Muscles
import com.forge.app.gym.SetWithDate
import com.forge.app.gym.Strength
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The exercise page (summary, history, how-to) and the exercise picker and browser. */
object ExerciseUi {

    /** A rounded photo box that flips between the start and end photos. */
    fun photoBox(c: Context, ex: GymCatalogue.Exercise, heightDp: Int = 220): View {
        val frame = FrameLayout(c).apply {
            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = Kit.dpf(c, 16f)
            }
            clipToOutline = true
            layoutParams = Kit.lp(h = Kit.dp(c, heightDp), bottom = Kit.dp(c, 12))
        }
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = ex.name }
        val wait = Kit.sub(c, "Loading photos…", 0xFF555555.toInt()).apply { gravity = Gravity.CENTER }
        frame.addView(wait, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(img, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        ExercisePhotos.animate(img, ex.imageId) {
            wait.text = "Photos need a connection the first time"
        }
        return frame
    }

    /**
     * The exercise in 3D (TalktoFit 3D Exercises): drag to turn, pinch to zoom, tap a muscle to see only that one,
     * and each common mistake next to the good form. The files come down the first time and stay on the phone.
     */
    fun player3d(c: Context, scope: CoroutineScope, entry: Exercise3D.Entry, controls: Boolean = true): View {
        val prefs = c.getSharedPreferences("forge_prefs", Context.MODE_PRIVATE)
        var sex = if (prefs.getString("ex3d_sex", "male") == "female") ExerciseSex.FEMALE else ExerciseSex.MALE
        var playing = true
        var slow = false
        var mistake: app.talktofit.exerciseplayer.Exercise.Mistake? = null
        var wrong = true
        val ex = entry.exercise

        val card = Kit.card(c, bottom = 12)
        val frame = FrameLayout(c).apply {
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = Kit.dpf(c, 14f) }
            clipToOutline = true
        }
        val view = ExercisePlayerView(c).apply {
            theme = ExerciseTheme.DARKEST
            accent = Kit.RED
            contentDescription = "${ex.name} in 3D. Drag to turn, pinch to zoom, tap a muscle."
        }
        val status = Kit.sub(c, "Loading the 3D model…", Kit.FG2).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
        }
        frame.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(status, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        card.addView(frame, Kit.lp(h = Kit.dp(c, 340), bottom = Kit.dp(c, 10)))

        val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val (muscleScroll, muscleRow) = Kit.chipRow(c)
        val mistakeBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (controls) {
            card.addView(buttons, Kit.lp(bottom = Kit.dp(c, 10)))
            card.addView(muscleScroll)
            card.addView(mistakeBox)
        }

        fun load() {
            status.visibility = View.VISIBLE
            status.text = "Loading the 3D model…"
            status.setOnClickListener(null)
            scope.launch {
                try {
                    Exercise3D.prepare(c, entry, sex)
                    view.load(ex, sex, Exercise3D.library(c))
                    mistake?.let { view.compare(it, wrong) }
                } catch (e: Exception) {
                    status.text = "The 3D model needs a connection the first time · tap to try again"
                    status.setOnClickListener { load() }
                }
            }
        }

        lateinit var render: () -> Unit
        render = {
            buttons.removeAllViews()
            buttons.addView(Kit.chip(c, if (playing) "Pause" else "Play", !playing) { playing = !playing; view.playing = playing; render() })
            buttons.addView(Kit.chip(c, "Slow", slow) { slow = !slow; view.speed = if (slow) 0.5f else 1f; render() })
            buttons.addView(Kit.chip(c, "Male", sex == ExerciseSex.MALE) {
                if (sex != ExerciseSex.MALE) { sex = ExerciseSex.MALE; prefs.edit().putString("ex3d_sex", "male").apply(); load(); render() }
            })
            buttons.addView(Kit.chip(c, "Female", sex == ExerciseSex.FEMALE) {
                if (sex != ExerciseSex.FEMALE) { sex = ExerciseSex.FEMALE; prefs.edit().putString("ex3d_sex", "female").apply(); load(); render() }
            })

            muscleRow.removeAllViews()
            muscleRow.addView(Kit.chip(c, "All muscles", view.muscle == 0) { view.muscle = 0; render() })
            ex.muscles.forEachIndexed { i, m ->
                muscleRow.addView(Kit.chip(c, m.name, view.muscle == i + 1) { view.muscle = if (view.muscle == i + 1) 0 else i + 1; render() })
            }

            mistakeBox.removeAllViews()
            if (ex.mistakes.isNotEmpty()) {
                mistakeBox.addView(Kit.sub(c, "Common mistakes", Kit.FG2).apply { setPadding(0, 0, 0, Kit.dp(c, 6)) })
                val (mScroll, mRow) = Kit.chipRow(c)
                mRow.addView(Kit.chip(c, "Whole body", mistake == null) { mistake = null; view.compare(null); render() })
                ex.mistakes.forEach { m ->
                    mRow.addView(Kit.chip(c, m.label, mistake == m) { mistake = m; wrong = true; view.compare(m, true); render() })
                }
                mistakeBox.addView(mScroll)
                mistake?.let { m ->
                    val (fScroll, fRow) = Kit.chipRow(c)
                    fRow.addView(Kit.chip(c, "Wrong form", wrong) { wrong = true; view.compare(m, true); render() })
                    fRow.addView(Kit.chip(c, "Good form", !wrong) { wrong = false; view.compare(m, false); render() })
                    mistakeBox.addView(fScroll)
                }
            }
        }
        view.onReady = { status.visibility = View.GONE }
        view.onError = {
            Exercise3D.forget(c, entry, sex)
            status.visibility = View.VISIBLE
            status.text = "Couldn't show the 3D model · tap to try again"
            status.setOnClickListener { load() }
        }
        view.onMuscle = { render() }
        render()
        load()
        card.addView(Kit.sub(c, if (controls) "3D: TalktoFit 3D Exercises (MIT). Drag to turn, pinch to zoom, tap a muscle."
            else "Drag to turn, pinch to zoom. Summary has the muscles and the common mistakes.", Kit.FG2).apply {
            setPadding(0, Kit.dp(c, 4), 0, 0)
        })
        return card
    }

    private fun fallback(name: String, group: String = "Other") =
        GymCatalogue.Exercise(name, group, emptyList(), emptyList(), "", "", "strength", "", emptyList())

    /** The muscles an exercise works, front and back, with a key underneath. */
    fun musclesCard(c: Context, ex: GymCatalogue.Exercise, heightDp: Int = 250): LinearLayout {
        val card = Kit.card(c, bottom = 12)
        val (main, also) = Muscles.regions(ex, ex.group)
        card.addView(MuscleMapView(c).apply {
            id = R.id.mm_exercise
            side = MuscleMapView.Side.BOTH
            show(main, also)
            contentDescription = "Muscles worked: " + (ex.primary + ex.secondary).joinToString(", ")
        }, Kit.lp(h = Kit.dp(c, heightDp), bottom = Kit.dp(c, 10)))
        fun key(color: Int, label: String, value: String) {
            if (value.isBlank()) return
            card.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Kit.dp(c, 3), 0, Kit.dp(c, 3))
                addView(Kit.dot(c, color, 10))
                addView(Kit.sub(c, label, Kit.FG2), LinearLayout.LayoutParams(Kit.dp(c, 92), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(Kit.body(c, value), Kit.weight())
            })
        }
        key(MuscleMapView.MAIN, "Main", ex.primary.joinToString(", ") { cap(it) }.ifBlank { ex.group })
        key(MuscleMapView.ALSO, "Also works", ex.secondary.joinToString(", ") { cap(it) })
        return card
    }

    fun show(
        c: Context,
        scope: CoroutineScope,
        name: String,
        swapLabel: String? = null,
        onSwap: ((GymCatalogue.Exercise) -> Unit)? = null
    ) {
        val ex = GymCatalogue.find(c, name) ?: fallback(name)
        var dialog: Dialog? = null
        val (root, page) = Kit.sheet(c, ex.group, ex.name) { dialog?.dismiss() }
        val dao = GymDatabase.get(c).gymDao()

        if (onSwap != null) {
            page.addView(Kit.accent(c, swapLabel ?: "Use this exercise") { dialog?.dismiss(); onSwap(ex) })
        }
        val tabsBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        page.addView(tabsBox)
        page.addView(body)

        var tab = 0
        var history: List<SetWithDate> = emptyList()
        var notes: List<ExerciseNote> = emptyList()
        var metric = 0
        var renderBody: () -> Unit = {}

        fun render() {
            tabsBox.removeAllViews()
            tabsBox.addView(GymKit.tabs(c, listOf("Summary", "History", "How to"), tab,
                listOf(R.id.tab_ex_summary, R.id.tab_ex_history, R.id.tab_ex_howto)) { tab = it; render() })
            renderBody()
        }

        fun summary() {
            val in3d = if (Exercise3D.supported(c)) Exercise3D.find(c, ex.name) else null
            if (in3d != null) body.addView(player3d(c, scope, in3d))
            body.addView(musclesCard(c, ex))
            val facts = Kit.card(c)
            fun fact(k: String, v: String) { if (v.isNotBlank()) facts.addView(Kit.twoColumn(c, k, v)) }
            fact("Equipment", cap(ex.equipment))
            fact("Type", cap(ex.mechanic))
            fact("Level", cap(ex.level))
            if (facts.childCount > 0) body.addView(facts)

            val pinned = notes.firstOrNull { it.workoutId == null }
            val noteCard = Kit.card(c, vertical = false).apply {
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener {
                    GymKit.editNote(c, "Note for ${ex.name}", pinned?.text ?: "", "Seat height, grip, cues…") { text ->
                        scope.launch {
                            withContext(Dispatchers.IO) { saveNote(c, ex.name, null, text) }
                            notes = withContext(Dispatchers.IO) { dao.notesOn(ex.name) }
                            render()
                        }
                    }
                }
            }
            val noteCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            noteCol.addView(Kit.label(c, "Pinned note", bottom = 0))
            noteCol.addView(Kit.body(c, pinned?.text ?: "Add a note that shows every time you do this", if (pinned == null) Kit.FG2 else Kit.FG))
            noteCard.addView(noteCol, Kit.weight())
            noteCard.addView(Kit.chevron(c))
            body.addView(noteCard)

            val work = history.filter { it.setType != "warmup" && it.reps > 0 }
            if (work.isEmpty()) {
                body.addView(Kit.label(c, "Your records"))
                body.addView(Kit.card(c, bottom = 18).apply {
                    addView(Kit.sub(c, "Log this exercise and your records, chart and history show up here."))
                })
                return
            }
            val sessions = work.groupBy { it.workoutId }.values.sortedBy { it.first().startedAt }

            body.addView(Kit.label(c, "Records"))
            val rec = Kit.card(c, bottom = 18)
            val heaviest = work.maxBy { it.weightKg }
            val bestE = work.maxBy { Strength.e1rm(it.weightKg, it.reps) }
            val bestSet = work.maxBy { it.weightKg * it.reps }
            val mostReps = work.maxBy { it.reps }
            val bestSession = sessions.maxBy { s -> s.sumOf { it.weightKg * it.reps } }
            val d = SimpleDateFormat("MMM d", Locale.getDefault())
            fun row(k: String, v: String, at: Long) = rec.addView(Kit.twoColumn(c, k, "$v  ·  ${d.format(Date(at))}"))
            row("Heaviest weight", "${Strength.kg(heaviest.weightKg)} × ${heaviest.reps}", heaviest.startedAt)
            row("Best est. 1RM", Strength.kg(Strength.e1rm(bestE.weightKg, bestE.reps)), bestE.startedAt)
            row("Best set volume", "${Strength.kg(bestSet.weightKg * bestSet.reps)}", bestSet.startedAt)
            row("Most reps", "${mostReps.reps} at ${Strength.kg(mostReps.weightKg)}", mostReps.startedAt)
            row("Best session", Strength.kg(bestSession.sumOf { it.weightKg * it.reps }), bestSession.first().startedAt)
            rec.addView(Kit.twoColumn(c, "Sessions logged", sessions.size.toString()))
            body.addView(rec)

            body.addView(Kit.label(c, "Progress"))
            val chartCard = Kit.card(c, bottom = 18)
            val (chipScroll, chips) = Kit.chipRow(c)
            chartCard.addView(chipScroll)
            val metrics = listOf("Est. 1RM", "Heaviest", "Session volume", "Best reps")
            val chart = ChartView(c) { v -> if (metric == 3) v.toInt().toString() else Strength.plain(v) }
            chartCard.addView(chart, Kit.lp(h = Kit.dp(c, 190)))
            fun plot() {
                chips.removeAllViews()
                metrics.forEachIndexed { i, m -> chips.addView(Kit.chip(c, m, i == metric) { metric = i; plot() }) }
                chart.set(sessions.map { s ->
                    s.first().startedAt to when (metric) {
                        0 -> s.maxOf { Strength.e1rm(it.weightKg, it.reps) }
                        1 -> s.maxOf { it.weightKg }
                        2 -> s.sumOf { it.weightKg * it.reps }
                        else -> s.maxOf { it.reps }.toDouble()
                    }
                }.takeLast(40))
            }
            plot()
            body.addView(chartCard)

            // Best weight you've lifted for each rep count
            val repRows = listOf(1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20).mapNotNull { r ->
                work.filter { it.reps >= r }.maxByOrNull { it.weightKg }?.let { r to it }
            }.distinctBy { it.second.weightKg to it.second.reps }
            if (repRows.isNotEmpty()) {
                body.addView(Kit.label(c, "Rep records"))
                val reps = Kit.card(c, bottom = 18)
                repRows.forEach { (r, s) ->
                    reps.addView(Kit.twoColumn(c, "$r rep${if (r == 1) "" else "s"}", "${Strength.kg(s.weightKg)}  ·  ${d.format(Date(s.startedAt))}"))
                }
                body.addView(reps)
            }
        }

        fun historyTab() {
            if (history.isEmpty()) {
                body.addView(Kit.card(c, bottom = 18).apply { addView(Kit.sub(c, "No sets of ${ex.name} yet.")) })
                return
            }
            val fmt = SimpleDateFormat("EEE, MMM d yyyy", Locale.getDefault())
            history.groupBy { it.workoutId }.values.sortedByDescending { it.first().startedAt }.take(60).forEach { s ->
                val card = Kit.card(c, bottom = 10)
                val best = s.filter { it.setType != "warmup" }.maxByOrNull { Strength.e1rm(it.weightKg, it.reps) }
                card.addView(Kit.twoColumn(c, fmt.format(Date(s.first().startedAt)),
                    best?.let { "e1RM ${Strength.kg(Strength.e1rm(it.weightKg, it.reps))}" } ?: "", bold = true))
                var n = 0
                s.forEach { set ->
                    val t = SetTypes.of(set.setType)
                    val label = if (t.key == "normal") { n++; "$n" } else { if (t.key != "warmup") n++; t.short }
                    val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Kit.dp(c, 3), 0, Kit.dp(c, 3)) }
                    row.addView(GymKit.badge(c, label, t.color), LinearLayout.LayoutParams(Kit.dp(c, 28), Kit.dp(c, 24)).apply { marginEnd = Kit.dp(c, 12) })
                    row.addView(Kit.mono(c, "${Strength.plain(set.weightKg)} kg × ${set.reps}", Kit.FG), Kit.weight())
                    if (set.rpe > 0) row.addView(Kit.mono(c, "RPE ${Strength.plain(set.rpe)}", Kit.FG2))
                    card.addView(row)
                }
                notes.firstOrNull { it.workoutId == s.first().workoutId }?.let { card.addView(Kit.sub(c, "“${it.text}”").apply { setPadding(0, Kit.dp(c, 6), 0, 0) }) }
                body.addView(card)
            }
        }

        fun howTo() {
            // The 3D model shows the movement; the photos are for exercises without one
            val in3d = if (Exercise3D.supported(c)) Exercise3D.find(c, ex.name) else null
            if (in3d != null) body.addView(player3d(c, scope, in3d, controls = false))
            else if (ex.hasPhotos) body.addView(photoBox(c, ex))
            if (ex.instructions.isNotEmpty()) {
                val how = Kit.card(c, bottom = 18)
                ex.instructions.forEachIndexed { i, step ->
                    how.addView(LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, Kit.dp(c, 5), 0, Kit.dp(c, 5))
                        addView(Kit.mono(c, "${i + 1}", Kit.RED_TEXT).apply { minWidth = Kit.dp(c, 22) })
                        addView(Kit.body(c, step), Kit.weight())
                    })
                }
                body.addView(how)
            }
            val mistakes = Exercise3D.find(c, ex.name)?.exercise?.mistakes.orEmpty()
            if (mistakes.isNotEmpty()) {
                val watch = Kit.card(c, bottom = 18)
                watch.addView(Kit.sub(c, "Watch out for", Kit.FG2).apply { setPadding(0, 0, 0, Kit.dp(c, 4)) })
                mistakes.forEach { m ->
                    watch.addView(LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, Kit.dp(c, 5), 0, Kit.dp(c, 5))
                        addView(Kit.mono(c, "!", Kit.AMBER).apply { minWidth = Kit.dp(c, 22) })
                        addView(Kit.body(c, m.label), Kit.weight())
                    })
                }
                watch.addView(Kit.sub(c, "The 3D model on Summary shows each one next to the good form.", Kit.FG2).apply { setPadding(0, Kit.dp(c, 6), 0, 0) })
                body.addView(watch)
            }
            if (ex.instructions.isEmpty() && !ex.hasPhotos && mistakes.isEmpty()) {
                body.addView(Kit.card(c, bottom = 18).apply { addView(Kit.sub(c, "No how-to for this one yet. The muscles it works are on the Summary tab.")) })
            }
            val vars = GymCatalogue.variations(c, ex)
            if (vars.isNotEmpty()) {
                body.addView(Kit.label(c, "Variations"))
                val list = Kit.card(c, bottom = 18).apply { setPadding(paddingLeft, Kit.dp(c, 6), paddingRight, Kit.dp(c, 6)) }
                vars.forEach { v ->
                    list.addView(resultRow(c, v) {
                        dialog?.dismiss()
                        show(c, scope, v.name, swapLabel, onSwap)
                    })
                }
                body.addView(list)
            }
            if (ex.hasPhotos) body.addView(Kit.sub(c, "Photos and how-to: Free Exercise DB (public domain)").apply { gravity = Gravity.CENTER })
        }

        fun renderBodyNow() {
            body.removeAllViews()
            when (tab) { 0 -> summary(); 1 -> historyTab(); else -> howTo() }
        }
        renderBody = { renderBodyNow() }
        render()
        scope.launch {
            val (h, n) = withContext(Dispatchers.IO) { dao.historyOf(ex.name) to dao.notesOn(ex.name) }
            history = h
            notes = n
            renderBodyNow()
        }
        dialog = Kit.showFull(c, root)
    }

    /** Saves a note: pinned when [workoutId] is null. An empty note deletes it. */
    suspend fun saveNote(c: Context, exercise: String, workoutId: Long?, text: String) {
        val dao = GymDatabase.get(c).gymDao()
        val existing = if (workoutId == null) dao.pinnedNote(exercise) else dao.sessionNote(exercise, workoutId)
        when {
            text.isBlank() && existing != null -> dao.deleteNote(existing.id)
            text.isBlank() -> Unit
            existing != null -> dao.updateNote(existing.copy(text = text, updatedAt = System.currentTimeMillis()))
            else -> dao.insertNote(ExerciseNote(exercise = exercise, workoutId = workoutId, text = text))
        }
    }

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    /** One exercise in a list: small photo, name, muscle · equipment. */
    fun resultRow(c: Context, ex: GymCatalogue.Exercise, onClick: () -> Unit): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 8))
            layoutParams = Kit.lp()
            contentDescription = ex.name
            setOnClickListener { onClick() }
        }
        row.addView(GymKit.thumb(c, ex, ex.name, 48))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.body(c, ex.name).apply { setTypeface(typeface, Typeface.BOLD) })
        col.addView(Kit.sub(c, ex.subtitle))
        row.addView(col, Kit.weight())
        return row
    }

    /**
     * Full-screen list: search, muscle and equipment chips, results with photos.
     * [first] shows at the top before searching (for swaps: the variations).
     * With [browse], tapping an exercise opens its page instead of picking it.
     */
    fun pick(
        c: Context,
        heading: String,
        first: List<GymCatalogue.Exercise> = emptyList(),
        firstLabel: String = "Suggested",
        group: String? = null,
        groups: List<String>? = null,
        equipment: String? = null,
        browse: CoroutineScope? = null,
        onPick: (GymCatalogue.Exercise) -> Unit = {}
    ) {
        var dialog: Dialog? = null
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            val pad = Kit.dimen(c, R.dimen.page_pad)
            setPadding(pad, Kit.dp(c, 20), pad, 0)
        }
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.label(c, "Exercises", bottom = 0))
        col.addView(Kit.title(c, heading, bottom = 0))
        head.addView(col, Kit.weight())
        head.addView(Kit.quiet(c, "Close") { dialog?.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        root.addView(head, Kit.lp(bottom = Kit.dp(c, 12)))

        val search = Kit.input(c, "Search exercises, e.g. bench or chest").apply { id = R.id.et_exercise_search }
        root.addView(search)
        val (chipScroll, chips) = Kit.chipRow(c)
        chipScroll.layoutParams = Kit.lp(bottom = Kit.dp(c, 6))
        root.addView(chipScroll)
        val (eqScroll, eqChips) = Kit.chipRow(c)
        root.addView(eqScroll)

        // A picture can stand for several groups (Legs: quads, hamstrings, glutes…); a chip then narrows it.
        var muscle: String? = if (groups != null && groups.size == 1) groups[0] else group
        val within: List<String>? = groups?.takeIf { it.size > 1 }
        var kit: String? = equipment
        var query = ""
        val items = mutableListOf<Any>() // String = section label, Exercise = row, Pair = custom
        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemViewType(position: Int) = when (items[position]) { is String -> 0; is GymCatalogue.Exercise -> 1; else -> 2 }
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v: View = when (viewType) {
                    0 -> Kit.label(c, "", bottom = 0).apply { setPadding(0, Kit.dp(c, 14), 0, Kit.dp(c, 4)) }
                    else -> LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                }
                v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                return object : RecyclerView.ViewHolder(v) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                when (val item = items[position]) {
                    is String -> (holder.itemView as TextView).text = item
                    is GymCatalogue.Exercise -> {
                        val box = holder.itemView as LinearLayout
                        box.removeAllViews()
                        box.addView(resultRow(c, item) {
                            if (browse != null) show(c, browse, item.name)
                            else { dialog?.dismiss(); onPick(item) }
                        })
                    }
                    is Pair<*, *> -> {
                        val box = holder.itemView as LinearLayout
                        box.removeAllViews()
                        val name = item.first as String
                        box.addView(LinearLayout(c).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 10))
                            addView(Kit.body(c, "Add \"$name\"").apply { setTypeface(typeface, Typeface.BOLD) })
                            addView(Kit.sub(c, "Your own exercise"))
                            setOnClickListener {
                                dialog?.dismiss()
                                onPick(fallback(name, muscle ?: within?.firstOrNull() ?: "Other"))
                            }
                        })
                    }
                }
            }
        }
        val list = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, 0, 0, Kit.dp(c, 24))
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun refresh() {
            items.clear()
            val q = query.trim()
            if (q.isEmpty() && muscle == null && kit == null && first.isNotEmpty()) {
                items.add(firstLabel)
                items.addAll(first)
                items.add("All exercises")
            }
            val limit = if (q.isEmpty()) 200 else 100
            val results = if (within != null && muscle == null)
                GymCatalogue.search(c, q, null, limit = 4000, equipment = kit).filter { it.group in within }.take(limit)
            else GymCatalogue.search(c, q, muscle, limit = limit, equipment = kit)
            if (browse == null && q.length >= 2 && results.none { it.name.equals(q, true) }) items.add(GymCatalogue.titleCase(q) to true)
            if (q.isEmpty() && (muscle != null || kit != null || within != null)) items.add("${results.size}${if (results.size >= 200) "+" else ""} exercises")
            items.addAll(results)
            if (results.isEmpty() && q.isNotEmpty()) items.add(if (browse == null) "Nothing matches. Add it as your own exercise above." else "Nothing matches")
            adapter.notifyDataSetChanged()
            list.scrollToPosition(0)
        }

        fun renderChips() {
            chips.removeAllViews()
            chips.addView(Kit.chip(c, if (within != null) "All ${heading.lowercase()}" else "All muscles", muscle == null) { muscle = null; renderChips(); refresh() })
            (within ?: (Muscles.GROUPS + listOf("Neck", "Cardio"))).forEach { g ->
                chips.addView(Kit.chip(c, g, muscle == g) { muscle = if (muscle == g) null else g; renderChips(); refresh() })
            }
            eqChips.removeAllViews()
            eqChips.addView(Kit.chip(c, "All equipment", kit == null) { kit = null; renderChips(); refresh() })
            Equipment.ALL.forEach { k ->
                eqChips.addView(Kit.chip(c, k.label, kit == k.key) { kit = if (kit == k.key) null else k.key; renderChips(); refresh() })
            }
        }
        renderChips()
        refresh()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; refresh() }
        })
        dialog = Kit.showFull(c, root)
    }
}
