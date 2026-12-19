package com.forge.app.ui.today

import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asLiveData
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.forge.app.R
import com.forge.app.data.model.Labor
import com.forge.app.data.model.LaborTime
import com.forge.app.databinding.FragmentTodayBinding
import com.forge.app.focus.FocusState
import com.forge.app.ui.ForgeViewModelFactory
import com.forge.app.ui.adapters.LaborAdapter
import com.forge.app.util.WidgetHelper
import com.forge.app.util.XpToastHelper
import com.google.android.material.navigation.NavigationBarView
import java.text.SimpleDateFormat
import java.util.*

class TodayFragment : Fragment() {

    private var _binding: FragmentTodayBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: TodayViewModel
    private lateinit var laborAdapter: LaborAdapter
    private var tiles: Map<TodayTiles.Kind, TodayTiles.Tile> = emptyMap()
    private var activeWorkout: com.forge.app.gym.Workout? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTodayBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val factory = ForgeViewModelFactory(requireActivity().application)
        viewModel = ViewModelProvider(this, factory)[TodayViewModel::class.java]

        applyPanes()
        binding.tvDate.text = SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date())
        renderWeek(emptyList())
        setupLaborsRecycler()
        setupShieldWall()

        binding.btnAddLabor.setOnClickListener { showLaborDialog(null) }
        tiles = TodayTiles.build(binding.todayTiles) { kind ->
            when (kind) {
                TodayTiles.Kind.FOCUS -> openFocusTab()
                TodayTiles.Kind.GYM -> go(R.id.nav_gym)
                TodayTiles.Kind.FUEL -> go(R.id.nav_fuel)
                TodayTiles.Kind.PLAN -> go(R.id.nav_plan)
                TodayTiles.Kind.VERDICT ->
                    com.forge.app.ui.verdict.VerdictUi.open(requireContext(), viewLifecycleOwner.lifecycleScope) { refreshLinkCards() }
                TodayTiles.Kind.ALARM ->
                    com.forge.app.alarm.AlarmUi.open(requireContext(), viewLifecycleOwner.lifecycleScope) { refreshLinkCards() }
            }
        }
        tiles[TodayTiles.Kind.PLAN]?.show("Battle plan and weekly rules")
        com.forge.app.gym.GymDatabase.get(requireContext()).gymDao().activeWorkout().asLiveData()
            .observe(viewLifecycleOwner) { workout ->
                activeWorkout = workout
                refreshGymTile()
            }
        // The workout clock on the Gym tile moves while Today is open.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) {
                    kotlinx.coroutines.delay(30_000)
                    if (activeWorkout != null) refreshGymTile()
                }
            }
        }

        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        refreshLinkCards()
        bindAccount()
    }

    /** "tarani@forge:~/today $" over the date: your first name when signed in, plain "forge" when not. */
    private fun bindPrompt() {
        val b = _binding ?: return
        val c = requireContext()
        val who = if (com.forge.app.sync.Account.configured) com.forge.app.sync.Account.user(c)?.name
            ?.trim()?.split(" ")?.firstOrNull()?.lowercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } else null
        val host = if (who != null) "$who@forge:" else "forge:"
        val text = android.text.SpannableString("$host~/today $")
        text.setSpan(android.text.style.ForegroundColorSpan(0xFFFF5252.toInt()), host.length, host.length + "~/today".length, 0)
        b.tvPrompt.text = text
    }

    /** Your initial in a red ring when signed in; a person to tap when not. */
    private fun bindAccount() {
        bindPrompt()
        val b = _binding ?: return
        val c = requireContext()
        b.btnSettings.setOnClickListener { com.forge.app.ui.settings.SettingsUi.open(this) { bindAccount() } }
        if (!com.forge.app.sync.Account.configured) { b.btnAccount.visibility = View.GONE; return }
        b.btnAccount.visibility = View.VISIBLE
        val user = com.forge.app.sync.Account.user(c)
        if (user != null) {
            b.btnAccount.text = (user.name.ifBlank { user.email }).trim().take(1).uppercase()
            b.btnAccount.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
            b.btnAccount.setBackgroundResource(R.drawable.bg_chip_on)
            b.btnAccount.contentDescription = "Account: ${user.email}"
        } else {
            b.btnAccount.text = ""
            b.btnAccount.setBackgroundResource(R.drawable.bg_chip_neutral)
            b.btnAccount.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_account, 0, 0, 0)
            b.btnAccount.setPadding(com.forge.app.ui.kit.Kit.dp(c, 10), 0, 0, 0)
            b.btnAccount.contentDescription = "Sign in to sync"
        }
        b.btnAccount.setOnClickListener { com.forge.app.ui.settings.SettingsUi.open(this) { bindAccount() } }
    }

    private fun go(destination: Int) {
        try {
            findNavController().navigate(destination)
        } catch (_: Exception) {
        }
    }

    /** The live lines on the Fuel, Verdict, Alarm and Gym tiles. */
    private fun refreshLinkCards() {
        _binding ?: return
        val c = requireContext().applicationContext
        val verdict = com.forge.app.critique.Verdict.saved(c, com.forge.app.critique.Verdict.today())
        tiles[TodayTiles.Kind.VERDICT]?.apply {
            if (verdict != null) show(verdict.verdict, verdict.score.toString(), active = true)
            else show("Score today and get tomorrow's fixes")
        }
        tiles[TodayTiles.Kind.ALARM]?.apply {
            val next = com.forge.app.alarm.AlarmUi.tileLine(c)
            if (next != null) show(next.second, next.first, active = true)
            else show("Alarms you switch off with a mission")
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val left = com.forge.app.ui.fuel.FuelFragment.todaySummary(c)
            _binding ?: return@launch
            val tile = tiles[TodayTiles.Kind.FUEL] ?: return@launch
            if (left == null) {
                tile.show("Snap a meal to log calories")
            } else {
                val goal = com.forge.app.fuel.Fuel.goals(c).kcal
                val eaten = goal - left.first
                val line = if (left.first >= 0) "%,d kcal left · %dg protein to go".format(left.first, maxOf(0, left.second))
                else "%,d kcal over · %dg protein to go".format(-left.first, maxOf(0, left.second))
                tile.show(line, active = eaten > 0, fraction = if (goal > 0) eaten.toFloat() / goal else 0f)
            }
        }
        refreshGymTile()
    }

    /** Gym tile: the running workout's clock and sets, or the last workout. */
    private fun refreshGymTile() {
        val c = context?.applicationContext ?: return
        val workout = activeWorkout
        viewLifecycleOwner.lifecycleScope.launch {
            val dao = com.forge.app.gym.GymDatabase.get(c).gymDao()
            val tile = tiles[TodayTiles.Kind.GYM] ?: return@launch
            if (workout != null) {
                val sets = withContext(Dispatchers.IO) { dao.setsForNow(workout.id) }
                val minutes = ((System.currentTimeMillis() - workout.startedAt) / 60_000).toInt()
                val clock = if (minutes >= 60) "%d:%02d".format(minutes / 60, minutes % 60) else "${minutes}m"
                tile.show("Running · ${sets.count { it.done != 0 }} of ${sets.size} sets", clock, active = true)
            } else {
                val last = withContext(Dispatchers.IO) { dao.recentWorkouts(1).first().firstOrNull() }
                if (last == null) tile.show("Log today's workout")
                else tile.show("Last: ${last.name} · ${ago(last.startedAt)}")
            }
        }
    }

    private fun ago(at: Long): String {
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = if (at >= start) 0 else ((start - at) / 86_400_000L).toInt() + 1
        return when (days) {
            0 -> "today"
            1 -> "yesterday"
            else -> "$days days ago"
        }
    }

    /** Side by side in landscape and on tablets, stacked on a phone in portrait. */
    private fun applyPanes() {
        val twoPane = resources.getBoolean(R.bool.two_pane)
        val gap = resources.getDimensionPixelSize(R.dimen.pane_gap)
        binding.panes.orientation = if (twoPane) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        listOf(binding.paneLeft, binding.paneRight).forEachIndexed { index, pane ->
            val params = pane.layoutParams as LinearLayout.LayoutParams
            if (twoPane) {
                params.width = 0
                params.weight = 1f
                params.marginStart = if (index == 1) gap else 0
            } else {
                params.width = LinearLayout.LayoutParams.MATCH_PARENT
                params.weight = 0f
                params.marginStart = 0
            }
            pane.layoutParams = params
        }
    }

    private fun openFocusTab() {
        activity?.findViewById<NavigationBarView>(R.id.bottom_nav)?.selectedItemId = R.id.nav_focus
    }

    /** Hand the labor over to the Focus screen, which starts the session. */
    private fun startFocusFor(label: String) {
        if (FocusState.live.value?.active == true) {
            Toast.makeText(requireContext(), "A focus session is already running.", Toast.LENGTH_SHORT).show()
        } else {
            FocusState.pendingLabel = label
        }
        openFocusTab()
    }

    /** Week strip, Monday first. [days] marks which days had a labor completed. */
    private fun renderWeek(days: List<Boolean>) {
        val cells = listOf(
            binding.dayCell0, binding.dayCell1, binding.dayCell2, binding.dayCell3,
            binding.dayCell4, binding.dayCell5, binding.dayCell6
        )
        val letters = listOf(
            binding.dayLetter0, binding.dayLetter1, binding.dayLetter2, binding.dayLetter3,
            binding.dayLetter4, binding.dayLetter5, binding.dayLetter6
        )
        val rings = listOf(
            binding.dayRing0, binding.dayRing1, binding.dayRing2, binding.dayRing3,
            binding.dayRing4, binding.dayRing5, binding.dayRing6
        )
        // Calendar: Sunday = 1 ... Saturday = 7; strip index: Monday = 0 ... Sunday = 6
        val todayIndex = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7
        for (i in 0..6) {
            val isToday = i == todayIndex
            val active = days.getOrNull(i) == true
            if (isToday) cells[i].setBackgroundResource(R.drawable.bg_day_today_cell)
            else cells[i].background = null
            letters[i].setTextColor(Color.parseColor(if (isToday) "#F5F5F5" else "#9E9E9E"))
            rings[i].setImageResource(
                when {
                    active && !isToday -> R.drawable.ic_check_done
                    isToday -> R.drawable.bg_day_dot_today
                    else -> R.drawable.bg_day_dot
                }
            )
        }
    }

    private fun setupLaborsRecycler() {
        laborAdapter = LaborAdapter(
            onLaborClick = { labor -> viewModel.toggleLabor(labor) },
            onLaborLongClick = { labor -> showLaborOptionsDialog(labor) },
            onFocusClick = { labor -> startFocusFor(labor.name) }
        )
        binding.rvLabors.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = laborAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun dialogInput(hintText: String, value: String, marginTop: Int): EditText {
        return EditText(requireContext()).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.parseColor("#F5F5F5"))
            setHintTextColor(Color.parseColor("#9E9E9E"))
            setBackgroundResource(R.drawable.bg_input)
            setPadding(36, 28, 36, 28)
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.topMargin = marginTop
            layoutParams = params
        }
    }

    /** Add when [labor] is null, edit otherwise. Asks for the part of the day, so it lands under the right heading. */
    private fun showLaborDialog(labor: Labor?) {
        val context = requireContext()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val nameInput = dialogInput("Labor name", labor?.name ?: "", 0)
        val descInput = dialogInput("Description (optional)", labor?.description ?: "", 20)
        layout.addView(nameInput)
        layout.addView(descInput)

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        var part = labor?.timeOfDay?.uppercase()?.takeIf { it in LaborTime.ALL } ?: LaborTime.forHour(hour)
        var chosenByHand = labor != null
        layout.addView(com.forge.app.ui.kit.Kit.label(context, "When", bottom = 6).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = com.forge.app.ui.kit.Kit.dp(context, 18)
        })
        // Two rows of two, each chip half the width, so all four show in a narrow dialog
        val chips = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun drawChips() {
            chips.removeAllViews()
            LaborTime.ALL.chunked(2).forEachIndexed { r, pair ->
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEachIndexed { i, p ->
                    row.addView(com.forge.app.ui.kit.Kit.chip(context, LaborTime.title(p), p == part) {
                        part = p
                        chosenByHand = true
                        drawChips()
                    }.apply {
                        id = partChipId(p)
                        isSingleLine = true
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = if (i == 0) com.forge.app.ui.kit.Kit.dp(context, 8) else 0
                        }
                    })
                }
                chips.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (r == 0) 0 else com.forge.app.ui.kit.Kit.dp(context, 8)
                })
            }
        }
        drawChips()
        layout.addView(chips)
        // A new labor's name can give its time away ("Morning prep"), until you pick one yourself
        if (labor == null) nameInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (chosenByHand) return
                val guess = LaborTime.guess(s?.toString() ?: "", hour)
                if (guess != part) { part = guess; drawChips() }
            }
        })

        // Scrolls rather than squashing the choices when the keyboard is up
        val scroller = android.widget.ScrollView(context).apply { addView(layout) }
        val dialog = AlertDialog.Builder(context, R.style.TerminalDialogTheme)
            .setTitle(if (labor == null) "Add labor" else "Edit labor")
            .setView(scroller)
            .setPositiveButton(if (labor == null) "Add" else "Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                val desc = descInput.text.toString().trim()
                if (name.isNotEmpty()) {
                    if (labor == null) viewModel.addLabor(name, desc, part)
                    else viewModel.editLabor(labor, name, desc, part)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
        // Wide enough for the name and the four choices on a phone, not stretched across a tablet
        val screen = resources.displayMetrics.widthPixels
        dialog.window?.setLayout(minOf((screen * 0.9f).toInt(), com.forge.app.ui.kit.Kit.dp(context, 460)), ViewGroup.LayoutParams.WRAP_CONTENT)
        forgeButtons(dialog)
    }

    /** Forge red for the main button and grey for Cancel, instead of the system's purple. */
    private fun forgeButtons(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFFF5252.toInt())
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFF9E9E9E.toInt())
    }

    private fun partChipId(part: String) = when (part) {
        LaborTime.MORNING -> R.id.chip_part_morning
        LaborTime.AFTERNOON -> R.id.chip_part_afternoon
        LaborTime.EVENING -> R.id.chip_part_evening
        else -> R.id.chip_part_anytime
    }

    private fun showLaborOptionsDialog(labor: Labor) {
        val options = arrayOf("Start focus session", "Edit", "Delete")
        AlertDialog.Builder(requireContext(), R.style.TerminalDialogTheme)
            .setTitle(labor.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startFocusFor(labor.name)
                    1 -> showLaborDialog(labor)
                    2 -> forgeButtons(AlertDialog.Builder(requireContext(), R.style.TerminalDialogTheme)
                        .setTitle("Delete labor")
                        .setMessage("Remove \"${labor.name}\"?")
                        .setPositiveButton("Delete") { _, _ -> viewModel.deleteLabor(labor) }
                        .setNegativeButton("Cancel", null)
                        .show())
                }
            }
            .show()
    }

    private fun setupShieldWall() {
        val quotes = listOf(
            "The battlefield rewards those who show up.",
            "Discipline is choosing between what you want now and what you want most.",
            "Your enemies are comfort, distraction, and self-doubt.",
            "Every rep, every page, every line of code compounds.",
            "The shield wall holds when each warrior does their part.",
            "You're not tired. You're uninspired. Find the mission.",
            "Pain is temporary. Quitting lasts forever.",
            "The forge burns hottest before the blade is ready.",
            "Victory belongs to the most tenacious.",
            "Today's discipline is tomorrow's freedom."
        )
        val dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        binding.tvShieldText.text = quotes[dayOfYear % quotes.size]
    }

    private fun renderLaborSummary() {
        val labors = viewModel.todayLabors.value ?: emptyList()
        val done = labors.count { it.done }
        val total = labors.size
        binding.tvLaborCount.text = "$done/$total"
        binding.pbLabors.progress = if (total > 0) done * 100 / total else 0
        val earned = viewModel.todayXp.value ?: 0
        val open = labors.filter { !it.done }.sumOf { it.xpReward }
        binding.tvLaborSub.text = when {
            total == 0 -> "No labors yet. Add your first one below."
            done == total -> "All done. +$earned XP earned today."
            else -> "+$earned XP earned · +$open XP on the table"
        }
    }

    private fun observeViewModel() {
        viewModel.todayLabors.observe(viewLifecycleOwner) { labors ->
            laborAdapter.submitList(labors)
            renderLaborSummary()
            if (labors.isNotEmpty()) {
                viewModel.refileOldLabors(requireContext().getSharedPreferences("forge_prefs", android.content.Context.MODE_PRIVATE))
            }

            // Keep home screen widgets in step with the list
            val ctx = requireContext().applicationContext
            WidgetHelper.writeLaborsJson(ctx, labors)
            WidgetHelper.writeStreakData(
                ctx, viewModel.streakCount.value ?: 0, labors.count { it.done }, labors.size
            )
            com.forge.app.widget.TodayPlanWidget.triggerUpdate(ctx)
            com.forge.app.ForgeStreakWidgetProvider.triggerUpdate(ctx)
        }

        viewModel.todayXp.observe(viewLifecycleOwner) { renderLaborSummary() }

        viewModel.totalXp.observe(viewLifecycleOwner) { xp ->
            // Keep the rank widget current as XP changes
            val ctx = requireContext().applicationContext
            val rank = com.forge.app.data.model.RankSystem.getRank(xp)
            WidgetHelper.writeRankData(
                ctx, rank.title, xp, com.forge.app.data.model.RankSystem.getProgress(xp), rank.colorHex
            )
            com.forge.app.widget.RankWidget.triggerUpdate(ctx)
        }

        viewModel.streakCount.observe(viewLifecycleOwner) { streak ->
            binding.tvStreakCount.text = "$streak"
            val ctx = requireContext().applicationContext
            val labors = viewModel.todayLabors.value ?: emptyList()
            WidgetHelper.writeStreakData(ctx, streak, labors.count { it.done }, labors.size)
            com.forge.app.ForgeStreakWidgetProvider.triggerUpdate(ctx)
        }

        FocusState.live.observe(viewLifecycleOwner) { snapshot ->
            val state = snapshot ?: FocusState.Snapshot()
            val remaining = state.remainingSeconds.coerceAtLeast(0)
            tiles[TodayTiles.Kind.FOCUS]?.show(
                when {
                    !state.active -> "Ready when you are"
                    state.running && state.label.isNotBlank() -> state.label
                    state.running -> "Session running"
                    else -> "Paused"
                },
                String.format("%02d:%02d", remaining / 60, remaining % 60),
                active = state.active
            )
        }

        viewModel.xpToastEvent.observe(viewLifecycleOwner) { event ->
            if (event != null) {
                activity?.let { XpToastHelper.showXpToast(it, event.amount, event.source) }
                viewModel.clearXpToast()
            }
        }

        viewModel.rankUpEvent.observe(viewLifecycleOwner) { rank ->
            if (rank != null) {
                Toast.makeText(requireContext(), "Rank up: ${rank.title}", Toast.LENGTH_LONG).show()
                viewModel.clearRankUp()
            }
        }

        viewModel.weekDayActivity.observe(viewLifecycleOwner) { days ->
            renderWeek(days ?: emptyList())
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
