package com.forge.app.ui.gym

import android.app.AlarmManager
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.asLiveData
import androidx.lifecycle.lifecycleScope
import com.forge.app.R
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import com.forge.app.gym.BodyWeight
import com.forge.app.gym.Equipment
import com.forge.app.gym.ExerciseNote
import com.forge.app.gym.FormCheck
import com.forge.app.gym.GymCatalogue
import com.forge.app.gym.GymDatabase
import com.forge.app.gym.GymSet
import com.forge.app.gym.MuscleShapes
import com.forge.app.gym.Muscles
import com.forge.app.gym.Routine
import com.forge.app.gym.RoutineItem
import com.forge.app.gym.SetWithDate
import com.forge.app.gym.Strength
import com.forge.app.gym.Workout
import com.forge.app.gym.WorkoutExercise
import com.forge.app.ui.kit.Kit
import com.forge.app.ui.kit.Spark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Gym log, three tabs: Train (start a workout, routines, recent), Exercises (browse by muscle or
 * equipment) and Progress (recovery map, records, body weight, history). A running workout takes
 * the whole page: exercise cards with set rows (type, previous, kg, reps, RPE, done), supersets,
 * notes, rest timer and plate calculator.
 */
class GymFragment : Fragment() {

    private val dao by lazy { GymDatabase.get(requireContext()).gymDao() }
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { requireContext().getSharedPreferences("forge_prefs", Context.MODE_PRIVATE) }

    private lateinit var title: TextView
    private lateinit var tabsBox: LinearLayout
    private lateinit var idle: LinearLayout
    private lateinit var trainBox: LinearLayout
    private lateinit var exploreBox: LinearLayout
    private lateinit var progressBox: LinearLayout
    private lateinit var activeBox: LinearLayout
    private var tab = 0

    // Train
    private lateinit var weekStats: List<TextView>
    private lateinit var routinesBox: LinearLayout
    private lateinit var recentBox: LinearLayout

    // Exercises
    private lateinit var exploreResults: LinearLayout
    private lateinit var exploreGrids: LinearLayout

    // Progress
    private lateinit var recoveryMap: MuscleMapView
    private lateinit var recoveryList: LinearLayout
    private lateinit var weightBox: LinearLayout
    private lateinit var bestsBox: LinearLayout
    private lateinit var historyBox: LinearLayout

    // Workout
    private lateinit var activeName: TextView
    private lateinit var activeSummary: TextView
    private lateinit var activeTime: TextView
    private lateinit var restCard: LinearLayout
    private lateinit var restTime: TextView
    private lateinit var restLabel: TextView
    private lateinit var exercisesBox: LinearLayout

    private var active: Workout? = null
    private var setsObservedFor = -1L
    private var sets: List<GymSet> = emptyList()
    private var notes: List<ExerciseNote> = emptyList()
    private var structure = ""
    private var restFor: Map<String, Int> = emptyMap()
    private var previous: Map<String, List<GymSet>> = emptyMap()
    private var suggestion: Map<String, String> = emptyMap()
    private var routines: List<Routine> = emptyList()
    private var routineItems: List<RoutineItem> = emptyList()
    private var recent: List<com.forge.app.gym.WorkoutSummary> = emptyList()
    private var recentEx: List<WorkoutExercise> = emptyList()

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            updateRest()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        tab = prefs.getInt("gym_tab", 0).coerceIn(0, 2)
        val (root, page) = Kit.page(c)
        page.addView(Kit.label(c, "Gym log", bottom = 0))
        title = Kit.title(c, "Workouts", bottom = 10).apply { id = R.id.tv_gym_title }
        page.addView(title)
        tabsBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        page.addView(tabsBox)
        idle = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        activeBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        page.addView(idle)
        page.addView(activeBox)
        trainBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        exploreBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        progressBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        idle.addView(trainBox)
        idle.addView(exploreBox)
        idle.addView(progressBox)
        buildTrain(c)
        buildExplore(c)
        buildProgress(c)
        buildActive(c)
        renderTabs()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val c = requireContext()
        viewLifecycleOwner.lifecycleScope.launch { RoutineEditor.seedStarters(c) }

        dao.activeWorkout().asLiveData().observe(viewLifecycleOwner) { workout ->
            active = workout
            idle.visibility = if (workout == null) View.VISIBLE else View.GONE
            tabsBox.visibility = if (workout == null) View.VISIBLE else View.GONE
            activeBox.visibility = if (workout == null) View.GONE else View.VISIBLE
            title.text = if (workout == null) "Workouts" else "Workout in progress"
            if (workout != null) {
                activeName.text = workout.name
                if (setsObservedFor != workout.id) {
                    setsObservedFor = workout.id
                    structure = ""
                    viewLifecycleOwner.lifecycleScope.launch { loadRestTimes(workout) }
                    dao.setsFor(workout.id).asLiveData().observe(viewLifecycleOwner) { list ->
                        if (active?.id == workout.id) onSets(list)
                    }
                    dao.notesFor(workout.id).asLiveData().observe(viewLifecycleOwner) { list ->
                        if (active?.id == workout.id) { notes = list; onSets(sets) }
                    }
                }
            } else {
                setsObservedFor = -1L
                clearRest()
            }
        }
        dao.recentWorkouts(30).asLiveData().observe(viewLifecycleOwner) { recent = it; renderHistory() }
        dao.recentExercises(30).asLiveData().observe(viewLifecycleOwner) { recentEx = it; renderHistory() }
        dao.bests(8).asLiveData().observe(viewLifecycleOwner) { renderBests(it) }
        dao.routines().asLiveData().observe(viewLifecycleOwner) { routines = it; renderRoutines() }
        dao.allRoutineItems().asLiveData().observe(viewLifecycleOwner) { routineItems = it; renderRoutines() }
        dao.setsSince(System.currentTimeMillis() - 8 * 86_400_000L).asLiveData().observe(viewLifecycleOwner) { renderRecovery(it) }
        dao.weights(60).asLiveData().observe(viewLifecycleOwner) { renderWeights(it) }
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
        cancelRestAlarm(requireContext())
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        val left = restUntil(requireContext()) - System.currentTimeMillis()
        if (left > 1500) scheduleRestAlarm(requireContext(), left)
    }

    private fun renderTabs() {
        val c = context ?: return
        tabsBox.removeAllViews()
        tabsBox.addView(GymKit.tabs(c, listOf("Train", "Exercises", "Progress"), tab,
            listOf(R.id.tab_gym_train, R.id.tab_gym_explore, R.id.tab_gym_progress)) {
            tab = it
            prefs.edit().putInt("gym_tab", it).apply()
            renderTabs()
        })
        trainBox.visibility = if (tab == 0) View.VISIBLE else View.GONE
        exploreBox.visibility = if (tab == 1) View.VISIBLE else View.GONE
        progressBox.visibility = if (tab == 2) View.VISIBLE else View.GONE
    }

    // ═════════════════════════ Train ═════════════════════════

    private fun buildTrain(c: Context) {
        trainBox.addView(Kit.primary(c, "Start empty workout") { startWorkout(null) }.apply { id = R.id.btn_start_workout })
        // Rep grader inside Forge: film a set, every rep gets graded
        trainBox.addView(Kit.secondary(c, "Check my form") { FormCheckActivity.open(c) }.apply { id = R.id.btn_form_check })
        val (stats, values) = Kit.statsCard(c, "0" to "This week", "0" to "Sets", "–" to "Last trained")
        weekStats = values
        trainBox.addView(stats)
        trainBox.addView(sectionHead(c, "Routines", "New routine") { RoutineEditor.open(c, viewLifecycleOwner.lifecycleScope, null) })
        routinesBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; layoutParams = Kit.lp(bottom = Kit.dp(c, 6)) }
        trainBox.addView(routinesBox)
        trainBox.addView(sectionHead(c, "Recent workouts", "See all") { tab = 2; prefs.edit().putInt("gym_tab", 2).apply(); renderTabs() })
        recentBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        trainBox.addView(recentBox)
    }

    private fun sectionHead(c: Context, label: String, action: String, onAction: () -> Unit) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = Kit.lp(bottom = Kit.dp(c, 8))
        addView(Kit.label(c, label, bottom = 0), Kit.weight())
        addView(TextView(c).apply {
            text = action
            setTextColor(Kit.RED_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(Kit.dp(c, 12), Kit.dp(c, 4), 0, Kit.dp(c, 4))
            setOnClickListener { onAction() }
        })
    }

    private fun renderRoutines() {
        val c = context ?: return
        if (!::routinesBox.isInitialized) return
        routinesBox.removeAllViews()
        if (routines.isEmpty()) {
            routinesBox.addView(Kit.sub(c, "Make a routine for each gym day, then start it in one tap.").apply { setPadding(0, 0, 0, Kit.dp(c, 12)) })
            return
        }
        routines.forEach { r ->
            val items = routineItems.filter { it.routineId == r.id }
            val card = Kit.card(c, bottom = 8, vertical = false).apply {
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { RoutineEditor.open(c, viewLifecycleOwner.lifecycleScope, r.id) }
            }
            val regions = items.map { Muscles.regions(GymCatalogue.find(c, it.exercise), it.bodyPart).first }.flatten().toSet()
            card.addView(MuscleMapView(c).apply { side = MuscleMapView.Side.AUTO; crop = null; show(regions) },
                LinearLayout.LayoutParams(Kit.dp(c, 34), Kit.dp(c, 64)).apply { marginEnd = Kit.dp(c, 12) })
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(Kit.row(c, r.name))
            val groups = items.mapNotNull { GymCatalogue.find(c, it.exercise)?.group ?: it.bodyPart.ifBlank { null } }.distinct().take(4)
            val supersets = items.filter { it.superset > 0 }.map { it.superset }.distinct().size
            col.addView(Kit.sub(c, "${items.size} exercise${if (items.size == 1) "" else "s"}" +
                (if (groups.isNotEmpty()) " · ${groups.joinToString(", ")}" else "") +
                (if (supersets > 0) " · $supersets superset${if (supersets == 1) "" else "s"}" else "")))
            card.addView(col, Kit.weight())
            card.addView(TextView(c).apply {
                text = "Start"
                gravity = Gravity.CENTER
                setTextColor(Kit.RED_TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_chip_on)
                setPadding(Kit.dp(c, 16), Kit.dp(c, 8), Kit.dp(c, 16), Kit.dp(c, 8))
                contentDescription = "Start ${r.name}"
                setOnClickListener { startWorkout(r) }
            })
            routinesBox.addView(card)
        }
    }

    private fun renderHistory() {
        val c = context ?: return
        val weekStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis
        val thisWeek = recent.filter { it.startedAt >= weekStart }
        weekStats[0].text = thisWeek.size.toString()
        weekStats[1].text = thisWeek.sumOf { it.sets }.toString()
        weekStats[2].text = recent.firstOrNull()?.let { daysAgo(it.startedAt) } ?: "–"

        recentBox.removeAllViews()
        historyBox.removeAllViews()
        if (recent.isEmpty()) {
            recentBox.addView(Kit.sub(c, "No workouts yet. Start one when you get to the gym.").apply { setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 12)) })
            historyBox.addView(Kit.sub(c, "Finished workouts show up here.").apply { setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 12)) })
            return
        }
        recent.take(3).forEach { recentBox.addView(historyCard(c, it)) }
        recent.forEach { historyBox.addView(historyCard(c, it)) }
    }

    private fun historyCard(c: Context, w: com.forge.app.gym.WorkoutSummary): View {
        val fmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        val minutes = (((w.endedAt ?: w.startedAt) - w.startedAt) / 60000).toInt()
        val card = Kit.card(c, bottom = 8).apply {
            setPadding(paddingLeft, Kit.dp(c, 12), paddingRight, Kit.dp(c, 12))
            setOnClickListener { openWorkout(w.id) }
        }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.twoColumn(c, w.name, "$minutes min", bold = true))
        col.addView(Kit.sub(c, "${fmt.format(Date(w.startedAt))} · ${w.sets} set${if (w.sets == 1) "" else "s"} · ${Strength.kg(w.volume)}"))
        top.addView(col, Kit.weight())
        val ex = recentEx.filter { it.workoutId == w.id }
        val levels = Muscles.heat(ex.flatMap { e -> List(e.sets) { e.exercise } }, { GymCatalogue.find(c, it) })
        top.addView(MuscleMapView(c).apply { side = MuscleMapView.Side.BOTH; heat(levels) },
            LinearLayout.LayoutParams(Kit.dp(c, 58), Kit.dp(c, 62)).apply { marginStart = Kit.dp(c, 8) })
        card.addView(top)
        if (ex.isNotEmpty()) {
            val lines = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Kit.dp(c, 6), 0, 0) }
            ex.take(4).forEach { e ->
                lines.addView(Kit.twoColumn(c, "${e.sets} × ${e.exercise}", if (e.best > 0) Strength.kg(e.best) else "").apply {
                    setPadding(0, Kit.dp(c, 2), 0, Kit.dp(c, 2))
                })
            }
            if (ex.size > 4) lines.addView(Kit.sub(c, "+ ${ex.size - 4} more"))
            card.addView(lines)
        }
        return card
    }

    private fun openWorkout(id: Long) {
        val c = requireContext()
        val scope = viewLifecycleOwner.lifecycleScope
        scope.launch { WorkoutReport.load(c, id)?.let { WorkoutReport.show(c, scope, it, justFinished = false) } }
    }

    // ═════════════════════════ Exercises ═════════════════════════

    /** Tarani's muscle pictures, each with the groups it opens. */
    private class MuscleTile(val name: String, val picture: Int, val groups: List<String>)

    private val MUSCLE_TILES = listOf(
        MuscleTile("Chest", R.drawable.muscle_chest, listOf("Chest")),
        MuscleTile("Back", R.drawable.muscle_back, listOf("Back", "Traps", "Lower back")),
        MuscleTile("Shoulders", R.drawable.muscle_shoulders, listOf("Shoulders")),
        MuscleTile("Biceps", R.drawable.muscle_biceps, listOf("Biceps")),
        MuscleTile("Triceps", R.drawable.muscle_triceps, listOf("Triceps")),
        MuscleTile("Forearms", R.drawable.muscle_forearms, listOf("Forearms")),
        MuscleTile("Core", R.drawable.muscle_core, listOf("Abs")),
        MuscleTile("Legs", R.drawable.muscle_legs, listOf("Quads", "Hamstrings", "Glutes", "Calves", "Hips"))
    )

    private fun buildExplore(c: Context) {
        val search = Kit.input(c, "Search exercises…").apply { id = R.id.et_explore_search }
        exploreBox.addView(search)
        exploreResults = Kit.card(c, bottom = 18).apply { visibility = View.GONE; setPadding(paddingLeft, Kit.dp(c, 6), paddingRight, Kit.dp(c, 6)) }
        exploreBox.addView(exploreResults)
        exploreGrids = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        exploreBox.addView(exploreGrids)
        val scope = lifecycleScope
        val (byGroup, byKit) = GymCatalogue.counts(c)

        exploreGrids.addView(Kit.label(c, "By muscle"))
        exploreGrids.addView(GymKit.grid(c, MUSCLE_TILES.map { t ->
            val picture = ImageView(c).apply {
                setImageResource(t.picture)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val count = t.groups.sumOf { byGroup[it] ?: 0 }
            GymKit.tile(c, picture, t.name, "$count exercises") {
                ExerciseUi.pick(c, t.name, groups = t.groups, browse = scope)
            }.apply { id = if (t.name == "Chest") R.id.tile_muscle_chest else View.NO_ID }
        }))

        exploreGrids.addView(Kit.label(c, "By equipment"))
        exploreGrids.addView(GymKit.grid(c, Equipment.ALL.map { k ->
            GymKit.tile(c, EquipmentArt.view(c, k.key), k.label, "${byKit[k.key] ?: 0} exercises") {
                ExerciseUi.pick(c, k.label, equipment = k.key, browse = scope)
            }
        }))
        val (physique, _) = Kit.linkCard(c, "Physique check", "Progress photos and Hercules' read") {
            com.forge.app.ui.physique.PhysiqueUi.open(c, viewLifecycleOwner.lifecycleScope)
        }
        exploreGrids.addView(physique)
        exploreGrids.addView(credit(c))

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                exploreResults.removeAllViews()
                if (q.isEmpty()) {
                    exploreResults.visibility = View.GONE
                    exploreGrids.visibility = View.VISIBLE
                    return
                }
                exploreGrids.visibility = View.GONE
                exploreResults.visibility = View.VISIBLE
                val found = GymCatalogue.search(c, q, limit = 40)
                if (found.isEmpty()) exploreResults.addView(Kit.sub(c, "Nothing matches \"$q\"").apply { setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 8)) })
                found.forEach { ex -> exploreResults.addView(ExerciseUi.resultRow(c, ex) { ExerciseUi.show(c, scope, ex.name) }) }
            }
        })
    }

    private fun credit(c: Context) = Kit.quiet(c, "Exercises: Free Exercise DB, ExerciseDB and TalktoFit 3D Exercises") {
        fun read(f: String) = try { c.assets.open("licenses/$f").bufferedReader().use { it.readText() } } catch (_: Exception) { "Licence text missing" }
        val text = read("exercises.txt") +
            "\n\n──────────\n\n3D exercises: TalktoFit 3D Exercises (github.com/cihataykas/talktofit-3d-exercises), " +
            "data at commit f28f0b3, used unchanged. The TalktoFit name and logo aren't part of its license.\n\n" + read("talktofit-3d-exercises.txt") +
            "\n\n──────────\n\nGym machines and benches in the 3D exercises: gym3d (github.com/devteamdrew/gym3d)\n\n" + read("gym3d.txt")
        AlertDialog.Builder(c, R.style.ForgeDialogTheme).setTitle("Exercise list").setMessage(text).setPositiveButton("Close", null).show()
    }.apply { id = R.id.tv_gym_credit; setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small)) }

    // ═════════════════════════ Progress ═════════════════════════

    private fun buildProgress(c: Context) {
        progressBox.addView(Kit.label(c, "Muscle recovery"))
        val card = Kit.card(c, bottom = 18)
        recoveryMap = MuscleMapView(c).apply { id = R.id.mm_recovery; side = MuscleMapView.Side.BOTH; contentDescription = "Muscle recovery map" }
        card.addView(recoveryMap, Kit.lp(h = Kit.dp(c, 250)))
        val legend = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 6)) }
        listOf(recoveryColor(Muscles.State.WORKED) to "Worked hard", recoveryColor(Muscles.State.RECOVERING) to "Recovering", recoveryColor(Muscles.State.FRESH) to "Ready").forEach { (col, l) ->
            legend.addView(Kit.dot(c, col, 9))
            legend.addView(Kit.sub(c, l).apply { setPadding(0, 0, Kit.dp(c, 14), 0) })
        }
        card.addView(legend)
        recoveryList = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        card.addView(recoveryList)
        progressBox.addView(card)

        progressBox.addView(Kit.label(c, "Best lifts"))
        bestsBox = Kit.card(c, bottom = 18).apply { setPadding(paddingLeft, Kit.dp(c, 8), paddingRight, Kit.dp(c, 8)) }
        progressBox.addView(bestsBox)

        progressBox.addView(Kit.label(c, "Body weight"))
        weightBox = Kit.card(c, bottom = 18)
        progressBox.addView(weightBox)

        progressBox.addView(Kit.label(c, "All workouts"))
        historyBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        progressBox.addView(historyBox)
    }

    private fun recoveryColor(state: Muscles.State) = when (state) {
        Muscles.State.WORKED -> 0xFFFE640A.toInt()
        Muscles.State.RECOVERING -> 0xFFFF8564.toInt()
        Muscles.State.FRESH -> 0xFF4CC38A.toInt()
        Muscles.State.IDLE -> Kit.FG3
    }

    private fun renderRecovery(list: List<SetWithDate>) {
        val c = context ?: return
        val status = Muscles.recovery(list, { GymCatalogue.find(c, it) })
        val colours = HashMap<String, Int>()
        status.filter { it.state != Muscles.State.IDLE }.forEach { s ->
            MuscleShapes.GROUPS[s.group].orEmpty().forEach { colours[it] = recoveryColor(s.state) }
        }
        recoveryMap.colors(colours)
        recoveryList.removeAllViews()
        if (list.isEmpty()) {
            recoveryList.addView(Kit.sub(c, "Log a workout and the map shows which muscles are fresh, recovering or worked hard.").apply { gravity = Gravity.CENTER })
            return
        }
        status.filter { it.state != Muscles.State.IDLE }.chunked(2).forEach { pair ->
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Kit.dp(c, 4), 0, Kit.dp(c, 4)) }
            pair.forEach { s ->
                val cell = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                cell.addView(Kit.dot(c, recoveryColor(s.state)))
                val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                col.addView(Kit.body(c, s.group).apply { setTypeface(typeface, Typeface.BOLD) })
                col.addView(Kit.sub(c, "${s.state.label} · ${Strength.plain(s.hardSets)} set${if (s.hardSets == 1.0) "" else "s"}"))
                cell.addView(col)
                row.addView(cell, Kit.weight())
            }
            if (pair.size == 1) row.addView(View(c), Kit.weight())
            recoveryList.addView(row)
        }
        val idleGroups = status.filter { it.state == Muscles.State.IDLE }.map { it.group }
        if (idleGroups.isNotEmpty()) recoveryList.addView(Kit.sub(c, "Not trained this week: ${idleGroups.joinToString(", ")}", Kit.FG3).apply { setPadding(0, Kit.dp(c, 8), 0, 0) })
    }

    private fun renderWeights(list: List<BodyWeight>) {
        val c = context ?: return
        weightBox.removeAllViews()
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val latest = list.firstOrNull()
        val (col, _) = Kit.stat(c, latest?.let { Strength.kg(it.kg) } ?: "–", "Latest")
        top.addView(col, Kit.weight())
        if (list.size >= 2) {
            val monthAgo = System.currentTimeMillis() - 30 * 86_400_000L
            val ref = list.lastOrNull { it.timestamp >= monthAgo } ?: list.last()
            val diff = (latest!!.kg - ref.kg)
            top.addView(Kit.mono(c, (if (diff >= 0) "+" else "−") + Strength.kg(kotlin.math.abs(diff)) + " / 30 days"))
        }
        weightBox.addView(top)
        if (list.size >= 2) {
            weightBox.addView(Spark(c, list.take(30).reversed().map { it.kg })
                .apply { layoutParams = Kit.lp(h = Kit.dp(c, 48), top = Kit.dp(c, 8)) })
        }
        weightBox.addView(Kit.accent(c, "Log weight") { logWeight(latest) }.apply {
            (layoutParams as LinearLayout.LayoutParams).apply { topMargin = Kit.dp(c, 10); bottomMargin = 0 }
        })
    }

    private fun logWeight(latest: BodyWeight?) {
        val c = requireContext()
        val field = Kit.input(c, "Weight (kg)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        latest?.let { field.setText(Strength.plain(it.kg)) }
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 20), Kit.dp(c, 8), Kit.dp(c, 20), 0); addView(field) }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Today's weight")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val kg = field.text.toString().replace(',', '.').toDoubleOrNull()
                if (kg == null || kg < 20 || kg > 400) { Toast.makeText(c, "Enter your weight in kg", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    dao.deleteWeightOn(date)
                    dao.insertWeight(BodyWeight(date = date, kg = kg))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderBests(bests: List<com.forge.app.gym.ExerciseBest>) {
        val c = context ?: return
        bestsBox.removeAllViews()
        if (bests.isEmpty()) {
            bestsBox.addView(Kit.sub(c, "Finish a workout to see your best lifts here.").apply { setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 6)) })
        }
        bests.forEach { b ->
            val row = Kit.twoColumn(c, b.exercise, "${Strength.kg(b.weightKg)} × ${b.reps}")
            row.setOnClickListener { ExerciseUi.show(c, viewLifecycleOwner.lifecycleScope, b.exercise) }
            bestsBox.addView(row)
        }
    }

    // ═════════════════════════ workout screen ═════════════════════════

    private fun buildActive(c: Context) {
        val head = Kit.card(c, background = R.drawable.bg_card_next, vertical = false).apply {
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { renameWorkout() }
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        activeName = Kit.row(c, "").apply { id = R.id.tv_active_name }
        activeSummary = Kit.sub(c, "").apply { id = R.id.tv_active_summary }
        col.addView(activeName)
        col.addView(activeSummary)
        head.addView(col, Kit.weight())
        activeTime = Kit.num(c, "00:00").apply { id = R.id.tv_active_time; typeface = Typeface.MONOSPACE }
        head.addView(activeTime)
        activeBox.addView(head)

        restCard = Kit.card(c, vertical = false).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; id = R.id.card_rest }
        val restCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        restLabel = Kit.label(c, "Rest", bottom = 0)
        restCol.addView(restLabel)
        restTime = Kit.num(c, "0:00", Kit.GREEN).apply { typeface = Typeface.MONOSPACE }
        restCol.addView(restTime)
        restCard.addView(restCol, Kit.weight())
        restCard.addView(Kit.chip(c, "−15s", false) { bumpRest(-15) })
        restCard.addView(Kit.chip(c, "+15s", false) { bumpRest(15) })
        restCard.addView(Kit.chip(c, "Skip", true) { clearRest() }.apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = 0 })
        activeBox.addView(restCard)

        exercisesBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; id = R.id.ll_exercises }
        activeBox.addView(exercisesBox)
        activeBox.addView(Kit.secondary(c, "Add exercise") { addExercise() }.apply { id = R.id.btn_add_exercise })
        activeBox.addView(Kit.primary(c, "Finish workout") { finishWorkout() }.apply { id = R.id.btn_finish_workout })
        activeBox.addView(Kit.quiet(c, "Discard workout") { confirmDiscard() }.apply { id = R.id.btn_discard_workout })
    }

    private fun renameWorkout() {
        val w = active ?: return
        GymKit.editNote(requireContext(), "Workout name", w.name, "e.g. Push day") { name ->
            if (name.isNotBlank()) viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.updateWorkout(w.copy(name = name)) }
        }
    }

    private fun startWorkout(routine: Routine?) {
        val c = requireContext()
        val now = System.currentTimeMillis()
        val day = SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(now))
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            if (dao.activeWorkoutNow() != null) return@launch
            val id = dao.insertWorkout(Workout(name = routine?.name ?: "$day workout", date = date, startedAt = now, routineId = routine?.id))
            if (routine != null) {
                dao.routineItems(routine.id).forEachIndexed { i, item ->
                    val last = dao.lastSession(item.exercise, id)
                    val ex = GymCatalogue.find(c, item.exercise)
                    val next = Strength.suggestion(last, item.repsLow, item.repsHigh, ex?.equipment ?: "")
                    val work = last.filter { it.setType != "warmup" }
                    repeat(item.sets) { s ->
                        val prev = work.getOrNull(s)
                        dao.insertSet(GymSet(
                            workoutId = id, exercise = item.exercise, bodyPart = ex?.group ?: item.bodyPart,
                            weightKg = next?.first ?: prev?.weightKg ?: 0.0,
                            reps = next?.second ?: prev?.reps ?: item.repsLow,
                            setType = prev?.setType?.takeIf { it != "normal" } ?: "normal",
                            done = 0, position = i, superset = item.superset
                        ))
                    }
                    if (item.notes.isNotBlank() && dao.pinnedNote(item.exercise) == null) {
                        ExerciseUi.saveNote(c, item.exercise, null, item.notes)
                    }
                }
            }
        }
    }

    private suspend fun loadRestTimes(workout: Workout) {
        val rid = workout.routineId ?: run { restFor = emptyMap(); return }
        restFor = withContext(Dispatchers.IO) { dao.routineItems(rid) }.associate { it.exercise to it.restSec }
    }

    private fun restSeconds(exercise: String): Int = prefs.getInt("gym_rest_$exercise", restFor[exercise] ?: 90)

    /** Exercise names in workout order. */
    private fun order(list: List<GymSet> = sets): List<String> {
        val by = list.groupBy { it.exercise }
        return by.keys.sortedBy { n -> by[n]!!.minOf { it.position } }
    }

    private fun supersetOf(name: String): Int = sets.filter { it.exercise == name }.maxOfOrNull { it.superset } ?: 0

    private fun onSets(list: List<GymSet>) {
        sets = list
        val done = list.filter { it.done == 1 }
        val names = order(list)
        val volume = done.sumOf { it.weightKg * it.reps }
        activeSummary.text = if (list.isEmpty()) "Add your first exercise"
        else "${names.size} exercise${if (names.size == 1) "" else "s"} · ${done.size}/${list.size} sets · ${Strength.kg(volume)}"
        val key = list.joinToString("|") { "${it.id}:${it.done}:${it.setType}:${it.exercise}:${it.superset}:${it.position}:${it.rpe}" } +
            "#" + notes.joinToString("|") { "${it.id}:${it.text}" }
        if (key == structure) return
        structure = key
        val workout = active ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val c = context ?: return@launch
            val prev = HashMap<String, List<GymSet>>()
            val sugg = HashMap<String, String>()
            withContext(Dispatchers.IO) {
                names.forEach { n ->
                    val last = dao.lastSession(n, workout.id)
                    prev[n] = last
                    val item = routineItems.firstOrNull { it.routineId == workout.routineId && it.exercise == n }
                    val ex = GymCatalogue.find(c, n)
                    Strength.suggestion(last, item?.repsLow ?: 8, item?.repsHigh ?: 12, ex?.equipment ?: "")?.let { (w, r) ->
                        sugg[n] = if (w > 0) "Try ${Strength.kg(w)} × $r" else "Try $r reps"
                    }
                }
            }
            previous = prev
            suggestion = sugg
            renderExercises()
        }
    }

    private val SUPERSET_COLOURS = listOf(Kit.RED, 0xFF64B5F6.toInt(), 0xFFB388FF.toInt(), 0xFF4DB6AC.toInt(), 0xFFFFB300.toInt())

    private fun renderExercises() {
        val c = context ?: return
        exercisesBox.removeAllViews()
        val byExercise = sets.groupBy { it.exercise }
        val names = order()
        var i = 0
        var letter = 0
        while (i < names.size) {
            val group = supersetOf(names[i])
            if (group <= 0) {
                exercisesBox.addView(exerciseCard(c, names[i], byExercise[names[i]]!!, null, Kit.FG))
                i++
                continue
            }
            val members = mutableListOf<String>()
            while (i < names.size && supersetOf(names[i]) == group) { members.add(names[i]); i++ }
            val tag = ('A' + letter).toString()
            val colour = SUPERSET_COLOURS[letter % SUPERSET_COLOURS.size]
            letter++
            if (members.size == 1) {
                exercisesBox.addView(exerciseCard(c, members[0], byExercise[members[0]]!!, null, Kit.FG))
                continue
            }
            val wrap = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; layoutParams = Kit.lp(bottom = Kit.dp(c, 4)) }
            wrap.addView(Kit.label(c, "Superset $tag · one after another, then rest", bottom = 6).apply { setTextColor(colour) })
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(View(c).apply {
                background = android.graphics.drawable.GradientDrawable().apply { setColor(colour); cornerRadius = Kit.dpf(c, 2f) }
            }, LinearLayout.LayoutParams(Kit.dp(c, 3), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = Kit.dp(c, 8); bottomMargin = Kit.dp(c, 10) })
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            members.forEachIndexed { j, n -> col.addView(exerciseCard(c, n, byExercise[n]!!, "$tag${j + 1}", colour)) }
            row.addView(col, Kit.weight())
            wrap.addView(row)
            exercisesBox.addView(wrap)
        }
    }

    private fun exerciseCard(c: Context, name: String, list: List<GymSet>, tag: String?, tagColour: Int): View {
        val workout = active
        val ex = GymCatalogue.find(c, name)
        val card = Kit.card(c, bottom = 10)
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(GymKit.thumb(c, ex, name, 40).apply { setOnClickListener { ExerciseUi.show(c, viewLifecycleOwner.lifecycleScope, name) } })
        val titleCol = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setOnClickListener { ExerciseUi.show(c, viewLifecycleOwner.lifecycleScope, name) }
        }
        titleCol.addView(Kit.row(c, name))
        val sub = listOfNotNull(tag?.let { "Superset $it" }, ex?.group, ex?.equipment?.ifBlank { null }).joinToString(" · ")
        if (sub.isNotBlank()) titleCol.addView(Kit.sub(c, sub, if (tag != null) tagColour else Kit.FG2))
        head.addView(titleCol, Kit.weight())
        head.addView(TextView(c).apply {
            text = "•••"
            setTextColor(Kit.FG2)
            setPadding(Kit.dp(c, 12), Kit.dp(c, 8), 0, Kit.dp(c, 8))
            contentDescription = "More for $name"
            setOnClickListener { exerciseMenu(name) }
        })
        card.addView(head)

        notes.firstOrNull { it.exercise == name && it.workoutId == null }?.let { n ->
            card.addView(Kit.sub(c, "Pinned: ${n.text}", Kit.AMBER).apply {
                setPadding(0, Kit.dp(c, 8), 0, 0)
                setOnClickListener { editNote(name, pinned = true) }
            })
        }
        notes.firstOrNull { it.exercise == name && workout != null && it.workoutId == workout.id }?.let { n ->
            card.addView(Kit.sub(c, "“${n.text}”", Kit.SOFT).apply {
                setPadding(0, Kit.dp(c, 6), 0, 0)
                setOnClickListener { editNote(name, pinned = false) }
            })
        }

        val last = previous[name].orEmpty()
        val hint = buildString {
            if (last.isNotEmpty()) append("Last time: " + last.filter { it.setType != "warmup" }.take(4).joinToString(", ") { "${Strength.plain(it.weightKg)}×${it.reps}" })
            suggestion[name]?.let { if (isNotEmpty()) append(" · "); append(it) }
            if (isEmpty()) append("First time logging this one")
        }
        card.addView(Kit.sub(c, hint).apply { setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 6)) })

        val tools = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, Kit.dp(c, 8)) }
        val rest = restSeconds(name)
        tools.addView(Kit.chip(c, if (rest == 0) "Rest off" else "Rest ${GymKit.mmss(rest)}", false) { pickRest(name) }.apply { id = R.id.chip_rest })
        val kind = Equipment.of(ex?.equipment ?: "", name).key
        if (kind == "barbell" || kind == "smith" || kind == "ezbar" || kind == "trapbar") {
            tools.addView(Kit.chip(c, "Plates", false) {
                GymKit.plateCalculator(c, list.maxOfOrNull { it.weightKg } ?: 0.0)
            }.apply { id = R.id.chip_plates })
        }
        if (FormCheck.keyFor(name) != null) {
            tools.addView(Kit.chip(c, "Form check", false) {
                FormCheckActivity.open(c, name, workout?.id)
            }.apply { id = R.id.chip_form_check; contentDescription = "Form check for $name" })
        }
        card.addView(tools)

        card.addView(setHeader(c))
        var number = 0
        val work = last.filter { it.setType != "warmup" }
        list.forEach { s ->
            val t = SetTypes.of(s.setType)
            val label = when (t.key) {
                "warmup" -> "W"
                "normal" -> { number++; "$number" }
                else -> { number++; t.short }
            }
            val prev = if (t.key == "warmup") last.firstOrNull { it.setType == "warmup" } else work.getOrNull(number - 1)
            card.addView(setRow(c, s, label, t.color, prev))
        }
        card.addView(Kit.accent(c, "Add set") { addSet(name, list.last()) }.apply {
            (layoutParams as LinearLayout.LayoutParams).apply { topMargin = Kit.dp(c, 8); bottomMargin = 0 }
        })
        return card
    }

    private fun setHeader(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, 0, 0, Kit.dp(c, 4))
        fun h(t: String, w: Int, weight: Float = 0f, center: Boolean = true) = addView(
            Kit.label(c, t, bottom = 0).apply { if (center) gravity = Gravity.CENTER },
            if (weight > 0) Kit.weight(weight) else LinearLayout.LayoutParams(Kit.dp(c, w), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 4) }
        )
        h("Set", 34)
        h("Previous", 0, 1f, center = false)
        h("Kg", 60)
        h("Reps", 48)
        h("RPE", 38)
        h("", 36)
    }

    private fun cell(c: Context, value: String, hint: String, decimal: Boolean) = EditText(c).apply {
        setText(value)
        this.hint = hint
        inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_NUMBER
        imeOptions = EditorInfo.IME_ACTION_DONE
        gravity = Gravity.CENTER
        isSingleLine = true
        typeface = Typeface.MONOSPACE
        setTextColor(Kit.FG)
        setHintTextColor(Kit.FG3)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_body))
        setBackgroundResource(R.drawable.bg_chip)
        setPadding(Kit.dp(c, 2), Kit.dp(c, 8), Kit.dp(c, 2), Kit.dp(c, 8))
        setSelectAllOnFocus(true)
    }

    private fun setRow(c: Context, s: GymSet, label: String, typeColour: Int, prev: GymSet?): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Kit.dp(c, 3), 0, Kit.dp(c, 3))
            if (s.done == 1) setBackgroundColor(0x1400E676)
        }
        row.addView(GymKit.badge(c, label, typeColour).apply {
            id = R.id.btn_set_type
            contentDescription = "${SetTypes.of(s.setType).label}, tap to change"
            setOnClickListener {
                GymKit.pickType(c, s.setType) { t -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setType(s.id, t) } }
            }
        }, LinearLayout.LayoutParams(Kit.dp(c, 34), Kit.dp(c, 34)).apply { marginEnd = Kit.dp(c, 4) })
        row.addView(Kit.mono(c, prev?.let { "${Strength.plain(it.weightKg)}×${it.reps}" } ?: "—", Kit.FG2).apply {
            setPadding(Kit.dp(c, 4), 0, 0, 0)
            maxLines = 1
            setOnClickListener {
                if (prev != null && s.done == 0) {
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setValues(s.id, prev.weightKg, prev.reps) }
                    structure = ""
                }
            }
        }, Kit.weight())
        val kg = cell(c, if (s.weightKg > 0 || s.done == 1) Strength.plain(s.weightKg) else "", "kg", true).apply { id = R.id.et_set_kg }
        val reps = cell(c, if (s.reps > 0) s.reps.toString() else "", "reps", false).apply { id = R.id.et_set_reps }
        row.addView(kg, LinearLayout.LayoutParams(Kit.dp(c, 60), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 4) })
        row.addView(reps, LinearLayout.LayoutParams(Kit.dp(c, 48), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 4) })
        val save = {
            val w = kg.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            val r = reps.text.toString().toIntOrNull() ?: 0
            if (w != s.weightKg || r != s.reps) {
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setValues(s.id, w, r) }
            }
        }
        kg.setOnFocusChangeListener { _, has -> if (!has) save() }
        reps.setOnFocusChangeListener { _, has -> if (!has) save() }
        // Save as you type too, so a redraw (changing the set type, a note) never loses what's typed
        var written = s.weightKg to s.reps
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(e: Editable?) {
                val now = (kg.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0) to (reps.text.toString().toIntOrNull() ?: 0)
                if (now != written) {
                    written = now
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setValues(s.id, now.first, now.second) }
                }
            }
        }
        kg.addTextChangedListener(watcher)
        reps.addTextChangedListener(watcher)
        kg.setOnLongClickListener {
            val w = kg.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            GymKit.plateCalculator(c, w) { loaded ->
                kg.setText(Strength.plain(loaded))
                val r = reps.text.toString().toIntOrNull() ?: 0
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setValues(s.id, loaded, r) }
            }
            true
        }
        row.addView(TextView(c).apply {
            id = R.id.btn_set_rpe
            text = if (s.rpe > 0) Strength.plain(s.rpe) else "–"
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setTextColor(if (s.rpe > 0) Kit.FG else Kit.FG3)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(0, Kit.dp(c, 9), 0, Kit.dp(c, 9))
            contentDescription = if (s.rpe > 0) "RPE ${Strength.plain(s.rpe)}, tap to change" else "Add RPE"
            setOnClickListener {
                GymKit.pickRpe(c, s.rpe) { v -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setRpe(s.id, v) } }
            }
        }, LinearLayout.LayoutParams(Kit.dp(c, 38), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 2) })
        row.addView(ImageView(c).apply {
            id = R.id.btn_set_done
            setImageResource(if (s.done == 1) R.drawable.check_circle_done else R.drawable.check_circle_empty)
            contentDescription = if (s.done == 1) "Set done" else "Mark set done"
            setPadding(Kit.dp(c, 6), Kit.dp(c, 6), Kit.dp(c, 6), Kit.dp(c, 6))
            setOnClickListener {
                val w = kg.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                val r = reps.text.toString().toIntOrNull() ?: 0
                toggleDone(s, w, r)
            }
        }, LinearLayout.LayoutParams(Kit.dp(c, 38), Kit.dp(c, 38)))
        row.setOnLongClickListener {
            AlertDialog.Builder(c, R.style.ForgeDialogTheme)
                .setTitle("Delete this set?")
                .setPositiveButton("Delete") { _, _ -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.deleteSet(s.id) } }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
        return row
    }

    private fun toggleDone(s: GymSet, weight: Double, reps: Int) {
        val c = requireContext()
        if (s.done == 1) {
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.setDone(s.id, 0, weight, reps, s.timestamp) }
            return
        }
        if (reps <= 0) { Toast.makeText(c, "Enter the reps for this set", Toast.LENGTH_SHORT).show(); return }
        val workout = active ?: return
        activity?.currentFocus?.clearFocus()
        viewLifecycleOwner.lifecycleScope.launch {
            val best = withContext(Dispatchers.IO) {
                val b = dao.bestWeightBefore(s.exercise, workout.id)
                dao.setDone(s.id, 1, weight, reps, System.currentTimeMillis())
                b
            }
            if (best > 0 && weight > best && s.setType != "warmup") {
                Toast.makeText(c, "New best on ${s.exercise}: ${Strength.kg(weight)}", Toast.LENGTH_LONG).show()
            }
            if (s.setType == "warmup") return@launch
            // In a superset, go straight to the next exercise; rest after the last one
            val group = supersetOf(s.exercise)
            if (group > 0) {
                val members = order().filter { supersetOf(it) == group }
                val at = members.indexOf(s.exercise)
                if (at in 0 until members.size - 1) {
                    clearRest()
                    Toast.makeText(c, "Superset: now ${members[at + 1]}", Toast.LENGTH_SHORT).show()
                    return@launch
                }
            }
            if (s.setType == "drop") return@launch // drop sets go straight on
            startRest(restSeconds(s.exercise), s.exercise)
        }
    }

    private fun addSet(name: String, after: GymSet) {
        val workout = active ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val type = when (after.setType) { "top", "backoff" -> "backoff"; "warmup" -> "normal"; else -> after.setType.takeIf { it == "drop" } ?: "normal" }
            dao.insertSet(GymSet(workoutId = workout.id, exercise = name, bodyPart = after.bodyPart,
                weightKg = after.weightKg, reps = after.reps, done = 0, position = after.position,
                setType = type, superset = after.superset))
        }
    }

    private fun addExercise() {
        val c = requireContext()
        val workout = active ?: return
        ExerciseUi.pick(c, "Add exercise") { ex ->
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val last = dao.lastSession(ex.name, workout.id)
                val work = last.filter { it.setType != "warmup" }
                val pos = dao.maxPosition(workout.id) + 1
                val first = work.firstOrNull()
                repeat(maxOf(1, minOf(work.size, 5))) { i ->
                    val p = work.getOrNull(i) ?: first
                    dao.insertSet(GymSet(workoutId = workout.id, exercise = ex.name, bodyPart = ex.group,
                        weightKg = p?.weightKg ?: 0.0, reps = p?.reps ?: 0, done = 0, position = pos,
                        setType = p?.setType?.takeIf { it != "warmup" } ?: "normal"))
                }
            }
        }
    }

    private fun editNote(name: String, pinned: Boolean) {
        val c = requireContext()
        val workout = active ?: return
        val current = notes.firstOrNull { it.exercise == name && (if (pinned) it.workoutId == null else it.workoutId == workout.id) }?.text ?: ""
        GymKit.editNote(c, if (pinned) "Pinned note" else "Note for today", current,
            if (pinned) "Shows every time, e.g. seat on 4" else "How it went, e.g. left shoulder tight") { text ->
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { ExerciseUi.saveNote(c, name, if (pinned) null else workout.id, text) }
        }
    }

    private fun pickRest(name: String) {
        val c = requireContext()
        val options = listOf(0, 30, 45, 60, 90, 120, 150, 180, 240, 300)
        val current = restSeconds(name)
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Rest after $name")
            .setItems(options.map { (if (it == 0) "Off" else GymKit.mmss(it)) + if (it == current) "  ✓" else "" }.toTypedArray()) { _, which ->
                prefs.edit().putInt("gym_rest_$name", options[which]).apply()
                structure = ""
                onSets(sets)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Rewrites exercise order; [names] is the new order. */
    private fun reorder(names: List<String>) {
        val workout = active ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            names.forEachIndexed { i, n -> dao.setPosition(workout.id, n, i) }
        }
    }

    private fun linkSuperset(name: String) {
        val c = requireContext()
        val workout = active ?: return
        val names = order()
        val others = names.filter { it != name }
        if (others.isEmpty()) { Toast.makeText(c, "Add another exercise first", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Superset $name with")
            .setItems(others.toTypedArray()) { _, which ->
                val other = others[which]
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    val group = supersetOf(other).takeIf { it > 0 } ?: supersetOf(name).takeIf { it > 0 } ?: (dao.maxSuperset(workout.id) + 1)
                    dao.setSuperset(workout.id, name, group)
                    dao.setSuperset(workout.id, other, group)
                    // Keep the superset together: this exercise goes right after the last one in it
                    val newOrder = names.toMutableList()
                    newOrder.remove(name)
                    val lastMember = newOrder.indexOfLast { it == other || supersetOf(it) == group }
                    newOrder.add(lastMember + 1, name)
                    newOrder.forEachIndexed { i, n -> dao.setPosition(workout.id, n, i) }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun unlinkSuperset(name: String) {
        val workout = active ?: return
        val group = supersetOf(name)
        val rest = order().filter { it != name && supersetOf(it) == group }
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            dao.setSuperset(workout.id, name, 0)
            if (rest.size == 1) dao.setSuperset(workout.id, rest[0], 0)
        }
    }

    private fun exerciseMenu(name: String) {
        val c = requireContext()
        val workout = active ?: return
        val names = order()
        val at = names.indexOf(name)
        val inSuperset = supersetOf(name) > 0
        val hasNote = notes.any { it.exercise == name && it.workoutId == workout.id }
        val hasPin = notes.any { it.exercise == name && it.workoutId == null }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        fun item(label: String, run: () -> Unit) { actions.add(label to run) }
        item("Exercise page") { ExerciseUi.show(c, viewLifecycleOwner.lifecycleScope, name) }
        item(if (hasNote) "Edit today's note" else "Add a note") { editNote(name, pinned = false) }
        item(if (hasPin) "Edit pinned note" else "Pin a note") { editNote(name, pinned = true) }
        if (inSuperset) item("Remove from superset") { unlinkSuperset(name) } else item("Superset with…") { linkSuperset(name) }
        item("Rest timer") { pickRest(name) }
        item("Plate calculator") { GymKit.plateCalculator(c, sets.filter { it.exercise == name }.maxOfOrNull { it.weightKg } ?: 0.0) }
        if (at > 0) item("Move up") { reorder(names.toMutableList().apply { add(at - 1, removeAt(at)) }) }
        if (at in 0 until names.size - 1) item("Move down") { reorder(names.toMutableList().apply { add(at + 1, removeAt(at)) }) }
        item("Swap for a variation") {
            val ex = GymCatalogue.find(c, name)
            val vars = if (ex != null) GymCatalogue.variations(c, ex, 15) else emptyList()
            ExerciseUi.pick(c, "Swap $name", vars, "Same muscle") { to ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    dao.renameExercise(workout.id, name, to.name, to.group)
                    dao.renameNotes(workout.id, name, to.name)
                }
            }
        }
        item("Remove from workout") { viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { dao.deleteExerciseFrom(workout.id, name) } }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle(name)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun finishWorkout() {
        val workout = active ?: return
        val c = requireContext()
        activity?.currentFocus?.clearFocus()
        viewLifecycleOwner.lifecycleScope.launch {
            val all = withContext(Dispatchers.IO) { dao.setsForNow(workout.id) }
            val done = all.filter { it.done == 1 }
            if (done.isEmpty()) { confirmDiscard(); return@launch }
            val open = all.size - done.size
            if (open > 0) {
                AlertDialog.Builder(c, R.style.ForgeDialogTheme)
                    .setTitle("Finish with $open set${if (open == 1) "" else "s"} not done?")
                    .setMessage("Sets you didn't tick are dropped.")
                    .setPositiveButton("Finish") { _, _ -> viewLifecycleOwner.lifecycleScope.launch { saveWorkout(workout, done) } }
                    .setNegativeButton("Keep going", null)
                    .show()
            } else saveWorkout(workout, done)
        }
    }

    private suspend fun saveWorkout(workout: Workout, done: List<GymSet>) {
        val c = context ?: return
        val prs = withContext(Dispatchers.IO) {
            val history = done.map { it.exercise }.distinct().associateWith { dao.historyOf(it) }
            dao.deletePlannedSets(workout.id)
            dao.updateWorkout(workout.copy(endedAt = System.currentTimeMillis()))
            Strength.prs(done, history)
        }
        clearRest()
        val ticked = tickGymLabor()
        val extra = ticked?.let { "Ticked \"${it.first}\"" + if (it.second > 0) " · +${it.second} XP" else "" }
        val data = WorkoutReport.load(c, workout.id, prs) ?: return
        tab = 0
        prefs.edit().putInt("gym_tab", 0).apply()
        renderTabs()
        WorkoutReport.show(c, viewLifecycleOwner.lifecycleScope, data, justFinished = true, extra = extra)
    }

    /** Ticks today's gym or exercise labor, if there is one still open. Returns its name and XP. */
    private suspend fun tickGymLabor(): Pair<String, Int>? = withContext(Dispatchers.IO) {
        try {
            val repository = ForgeRepository(ForgeDatabase.getDatabase(requireContext().applicationContext))
            val match = Regex("gym|exercise|workout|lift|train|strength", RegexOption.IGNORE_CASE)
            val labor = repository.getLaborsForDateSync(repository.getTodayDate())
                .firstOrNull { !it.done && match.containsMatchIn(it.name) } ?: return@withContext null
            labor.name to repository.completeLabor(labor)
        } catch (_: Exception) {
            null
        }
    }

    private fun confirmDiscard() {
        val workout = active ?: return
        AlertDialog.Builder(requireContext(), R.style.ForgeDialogTheme)
            .setTitle("Discard workout")
            .setMessage("Remove this workout and its sets?")
            .setPositiveButton("Discard") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    dao.deleteSetsFor(workout.id)
                    dao.deleteNotesFor(workout.id)
                    dao.deleteWorkout(workout.id)
                }
                clearRest()
            }
            .setNegativeButton("Keep", null)
            .show()
    }

    // ═════════════════════════ clock and rest timer ═════════════════════════

    private fun updateClock() {
        val workout = active ?: return
        val seconds = ((System.currentTimeMillis() - workout.startedAt) / 1000).toInt()
        activeTime.text = if (seconds >= 3600) String.format("%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        else String.format("%02d:%02d", seconds / 60, seconds % 60)
    }

    private fun startRest(seconds: Int, after: String) {
        if (seconds <= 0) return
        setRestUntil(requireContext(), System.currentTimeMillis() + seconds * 1000L)
        restLabel.text = "Rest · after $after"
        updateRest()
    }

    private fun bumpRest(delta: Int) {
        val c = requireContext()
        val until = restUntil(c)
        if (until <= System.currentTimeMillis()) return
        setRestUntil(c, maxOf(System.currentTimeMillis() + 1000, until + delta * 1000L))
        updateRest()
    }

    private fun clearRest() {
        val c = context ?: return
        setRestUntil(c, 0)
        if (::restCard.isInitialized) restCard.visibility = View.GONE
    }

    private fun updateRest() {
        val c = context ?: return
        val until = restUntil(c)
        if (until == 0L) { restCard.visibility = View.GONE; return }
        val left = ((until - System.currentTimeMillis()) / 1000).toInt()
        if (left <= 0) {
            setRestUntil(c, 0)
            restCard.visibility = View.GONE
            buzz(c)
            Toast.makeText(c, "Rest's over. Next set!", Toast.LENGTH_SHORT).show()
            return
        }
        restCard.visibility = View.VISIBLE
        restTime.text = String.format("%d:%02d", left / 60, left % 60)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        handler.removeCallbacks(tick)
        setsObservedFor = -1L
        structure = ""
    }

    // ═════════════════════════ helpers ═════════════════════════

    private fun daysAgo(time: Long): String {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return when {
            time >= start -> "Today"
            time >= start - 86_400_000L -> "1 day"
            else -> "${((start - time) / 86_400_000L) + 1} days"
        }
    }

    companion object {
        private const val PREF_REST = "gym_rest_until"

        fun restUntil(c: Context): Long = c.getSharedPreferences("forge_prefs", Context.MODE_PRIVATE).getLong(PREF_REST, 0L)

        fun setRestUntil(c: Context, at: Long) {
            c.getSharedPreferences("forge_prefs", Context.MODE_PRIVATE).edit().putLong(PREF_REST, at).apply()
        }

        fun buzz(c: Context) {
            try {
                val v = c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 120, 250), -1))
                else @Suppress("DEPRECATION") v.vibrate(500)
            } catch (_: Exception) {
            }
        }

        private fun restIntent(c: Context) = PendingIntent.getBroadcast(
            c, 7301, Intent(c, RestOverReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun scheduleRestAlarm(c: Context, inMs: Long) {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + inMs, restIntent(c))
        }

        fun cancelRestAlarm(c: Context) {
            (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(restIntent(c))
        }
    }
}
