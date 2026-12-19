package com.forge.app.ui.progress

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.forge.app.R
import com.forge.app.data.model.RankSystem
import com.forge.app.databinding.FragmentProgressBinding
import com.forge.app.ui.ForgeViewModelFactory
import com.forge.app.ui.kit.Kit
import com.forge.app.ui.kit.SegmentBar
import kotlinx.coroutines.launch

/**
 * Rank, game style: the badge glowing in your rank's colour with a block XP bar, three stats, today's
 * quests and the road through every rank; then badges, the week's XP as columns, where XP came from,
 * and the account and app cards.
 */
class ProgressFragment : Fragment() {

    private var _binding: FragmentProgressBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ProgressViewModel
    private var bar: SegmentBar? = null
    private var currentXp = 0

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProgressBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val factory = ForgeViewModelFactory(requireActivity().application)
        viewModel = ViewModelProvider(this, factory)[ProgressViewModel::class.java]
        applyPanes()
        bar = SegmentBar(requireContext()).also {
            binding.flRankBar.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        observeViewModel()
        com.forge.app.sync.AccountUi.bind(this, binding.tvAccountLabel, binding.cardAccount)
        com.forge.app.update.AppCard.bind(this, binding.tvAppLabel, binding.cardApp)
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

    private fun pretty(rank: RankSystem.Rank): String =
        rank.title.lowercase().replaceFirstChar { it.uppercase() }

    private fun colorOf(rank: RankSystem.Rank): Int =
        try { Color.parseColor(rank.colorHex) } catch (_: Exception) { Color.WHITE }

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    // ── hero ──

    private fun renderHero(xp: Int) {
        val c = requireContext()
        val rank = RankSystem.getRank(xp)
        val color = colorOf(rank)
        val next = RankSystem.getNextRank(rank)
        val ranks = RankSystem.Rank.values().size

        binding.tvXpCurrent.text = formatXp(xp)
        binding.tvRankTitle.text = rank.title
        binding.tvRankTitle.setTextColor(color)
        binding.tvRankLevel.text = "Level ${rank.ordinal + 1} of $ranks"
        binding.ivRankHex.setColorFilter(color)

        // The card wears your rank's colour, and the badge glows in it
        binding.cardRank.background = GradientDrawable().apply {
            setColor(Kit.CARD)
            cornerRadius = Kit.dpf(c, 22f)
            setStroke(Kit.dp(c, 1), withAlpha(color, 0x66))
        }
        binding.vRankGlow.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = resources.getDimension(R.dimen.badge_size) / 2f
            colors = intArrayOf(withAlpha(color, 0x55), withAlpha(color, 0x00))
        }

        val progress = RankSystem.getProgress(xp)
        bar?.set(progress, color)
        binding.tvRankPct.text = "${(progress * 100).toInt()}%"
        binding.tvRankPct.setTextColor(color)
        if (next != null) {
            binding.tvRankXpLine.text = "${String.format("%,d", xp - rank.minXp)} / ${String.format("%,d", next.minXp - rank.minXp)} XP"
            binding.tvXpNext.text = "${String.format("%,d", RankSystem.getXpToNext(xp))} XP to ${pretty(next)}"
        } else {
            binding.tvRankXpLine.text = "${String.format("%,d", xp)} XP"
            binding.tvXpNext.text = "Top rank reached. Legend."
        }
        renderRoad(rank, xp)
    }

    // ── the road through every rank ──

    private fun renderRoad(current: RankSystem.Rank, xp: Int) {
        val c = requireContext()
        val box = binding.llRankLadder
        box.removeAllViews()
        val ranks = RankSystem.Rank.values()
        ranks.forEachIndexed { i, rank ->
            val reached = rank.ordinal <= current.ordinal
            val here = rank == current
            val color = colorOf(rank)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Kit.dp(c, 52)
                contentDescription = "${pretty(rank)}, " + when {
                    here -> "your rank"
                    reached -> "cleared"
                    else -> "${String.format("%,d", rank.minXp)} XP"
                }
            }
            // The road: a line through a gem for each rank, lit up to where you are
            val lit = withAlpha(color, 0xAA)
            val rail = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            rail.addView(View(c).apply {
                setBackgroundColor(if (reached) lit else 0xFF262626.toInt())
                visibility = if (i == 0) View.INVISIBLE else View.VISIBLE
            }, LinearLayout.LayoutParams(Kit.dp(c, 2), 0, 1f))
            rail.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_rank_hex_small)
                imageTintList = ColorStateList.valueOf(if (reached) color else 0xFF3A3A3A.toInt())
                contentDescription = null
            }, LinearLayout.LayoutParams(Kit.dp(c, if (here) 26 else 20), Kit.dp(c, if (here) 28 else 22)))
            rail.addView(View(c).apply {
                setBackgroundColor(if (rank.ordinal < current.ordinal) lit else 0xFF262626.toInt())
                visibility = if (i == ranks.size - 1) View.INVISIBLE else View.VISIBLE
            }, LinearLayout.LayoutParams(Kit.dp(c, 2), 0, 1f))
            row.addView(rail, LinearLayout.LayoutParams(Kit.dp(c, 30), ViewGroup.LayoutParams.MATCH_PARENT))

            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 12), Kit.dp(c, 6), 0, Kit.dp(c, 6)) }
            col.addView(TextView(c).apply {
                text = pretty(rank)
                setTextColor(if (reached) (if (here) color else Kit.FG) else 0xFF808080.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_row))
                setTypeface(typeface, Typeface.BOLD)
            })
            col.addView(TextView(c).apply {
                text = when {
                    here -> {
                        val next = RankSystem.getNextRank(rank)
                        if (next == null) "you are here · top rank" else "you are here · ${(RankSystem.getProgress(xp) * 100).toInt()}%"
                    }
                    reached -> "cleared"
                    else -> "${String.format("%,d", (rank.minXp - xp).coerceAtLeast(0))} XP to go"
                }
                typeface = Typeface.MONOSPACE
                setTextColor(when { here -> color; reached -> 0xFF4CC38A.toInt(); else -> 0xFF808080.toInt() })
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            })
            row.addView(col, Kit.weight())
            row.addView(TextView(c).apply {
                text = String.format("%,d", rank.minXp)
                typeface = Typeface.MONOSPACE
                setTextColor(if (reached) Kit.FG2 else 0xFF808080.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
            })
            if (here) row.background = GradientDrawable().apply { setColor(withAlpha(color, 0x14)); cornerRadius = Kit.dpf(c, 12f) }
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    // ── quests and badges ──

    private fun refreshGame() {
        val c = context?.applicationContext ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val facts = try { Achievements.facts(c) } catch (_: Exception) { return@launch }
            if (_binding == null) return@launch
            renderQuests(Achievements.quests(facts))
            renderBadges(Achievements.badges(facts))
            binding.tvStreakBest.text = if (facts.bestStreak > 0) "best ${facts.bestStreak}d" else ""
        }
    }

    private fun renderQuests(quests: List<Achievements.Quest>) {
        val c = requireContext()
        val box = binding.llQuests
        box.removeAllViews()
        binding.tvQuestsCount.text = "${quests.count { it.done }}/${quests.size} done"
        quests.forEachIndexed { i, q ->
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Kit.dp(c, 52)
                contentDescription = "${q.title}, ${if (q.done) "done" else q.progress}, ${if (q.givesXp) "reward ${q.reward}" else "counts toward the ${q.reward} badge"}"
            }
            row.addView(ImageView(c).apply {
                setImageResource(if (q.done) R.drawable.ic_check_done else R.drawable.ic_check_pending)
                contentDescription = null
            }, LinearLayout.LayoutParams(Kit.dp(c, 22), Kit.dp(c, 22)))
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 12), 0, Kit.dp(c, 8), 0) }
            col.addView(TextView(c).apply {
                text = q.title
                setTextColor(if (q.done) Kit.FG2 else Kit.FG)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_body))
                setTypeface(typeface, Typeface.BOLD)
            })
            col.addView(TextView(c).apply {
                text = q.progress
                typeface = Typeface.MONOSPACE
                setTextColor(Kit.FG2)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            })
            row.addView(col, Kit.weight())
            row.addView(TextView(c).apply {
                text = q.reward.uppercase()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                val tint = if (q.givesXp) 0xFF4CAF50.toInt() else 0xFFFFB300.toInt()
                setTextColor(if (q.done) Kit.FG2 else tint)
                background = GradientDrawable().apply {
                    setColor(if (q.done) 0xFF171717.toInt() else withAlpha(tint, 0x22))
                    cornerRadius = Kit.dpf(c, 8f)
                }
                setPadding(Kit.dp(c, 8), Kit.dp(c, 4), Kit.dp(c, 8), Kit.dp(c, 4))
            })
            box.addView(row)
            if (i < quests.size - 1) box.addView(View(c).apply { setBackgroundColor(Kit.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
    }

    private fun renderBadges(badges: List<Achievements.Badge>) {
        val c = requireContext()
        val box = binding.llBadges
        box.removeAllViews()
        binding.tvBadgesCount.text = "${badges.count { it.unlocked }}/${badges.size}"
        val gap = Kit.dp(c, 8)
        badges.chunked(3).forEach { three ->
            val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            three.forEachIndexed { i, b -> line.addView(badgeTile(b), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = gap }) }
            repeat(3 - three.size) { line.addView(Space(c), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = gap }) }
            box.addView(line, Kit.lp(bottom = gap))
        }
    }

    private fun badgeTile(b: Achievements.Badge): View {
        val c = requireContext()
        val gold = 0xFFFFD54F.toInt()
        val tile = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Kit.dp(c, 8), Kit.dp(c, 12), Kit.dp(c, 8), Kit.dp(c, 10))
            background = GradientDrawable().apply {
                setColor(if (b.unlocked) 0xFF15130C.toInt() else Kit.CARD)
                cornerRadius = Kit.dpf(c, 16f)
                setStroke(Kit.dp(c, 1), if (b.unlocked) withAlpha(gold, 0x66) else 0xFF1E1E1E.toInt())
            }
            contentDescription = "${b.name}: ${b.about}. " + if (b.unlocked) "Unlocked" else "${b.have} of ${b.need}"
        }
        val hex = FrameLayout(c)
        hex.addView(ImageView(c).apply { setImageResource(R.drawable.ic_rank_hex_fill); contentDescription = null },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        hex.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_rank_hex)
            imageTintList = ColorStateList.valueOf(if (b.unlocked) gold else 0xFF3A3A3A.toInt())
            contentDescription = null
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        hex.addView(TextView(c).apply {
            text = b.mark
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (b.unlocked) gold else 0xFF808080.toInt())
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        tile.addView(hex, LinearLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 48)))
        tile.addView(TextView(c).apply {
            text = b.name
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(if (b.unlocked) Kit.FG else Kit.FG2)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, Kit.dp(c, 8), 0, 0)
        })
        tile.addView(TextView(c).apply {
            text = b.about
            gravity = Gravity.CENTER
            maxLines = 2
            setTextColor(0xFF808080.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, Kit.dp(c, 2), 0, Kit.dp(c, 6))
        })
        // Push the bar or UNLOCKED to the bottom, so they line up across a row whatever the text above
        tile.addView(Space(c), LinearLayout.LayoutParams(1, 0, 1f))
        if (b.unlocked) {
            tile.addView(TextView(c).apply {
                text = "UNLOCKED"
                gravity = Gravity.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(gold)
            })
        } else {
            tile.addView(Kit.bar(c, b.fraction, 0xFF808080.toInt(), 4), Kit.lp(h = Kit.dp(c, 4), top = Kit.dp(c, 2)))
            tile.addView(TextView(c).apply {
                text = "${minOf(b.have, b.need)}/${b.need}"
                gravity = Gravity.CENTER
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(Kit.FG2)
                setPadding(0, Kit.dp(c, 4), 0, 0)
            })
        }
        return tile
    }

    // ── the week as columns ──

    private fun renderWeek(stats: List<com.forge.app.data.model.DailyStats>) {
        val c = requireContext()
        val box = binding.llWeeklyStats
        box.removeAllViews()
        binding.tvWeekXp.text = "+${formatXp(stats.sumOf { it.totalXp })}"
        val max = (stats.maxOfOrNull { it.totalXp } ?: 0).coerceAtLeast(1)
        val letters = listOf("S", "M", "T", "W", "T", "F", "S")
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        stats.forEachIndexed { i, stat ->
            val letter = try {
                val parsed = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(stat.date)
                val cal = java.util.Calendar.getInstance()
                if (parsed != null) cal.time = parsed
                letters[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
            } catch (_: Exception) { "" }
            val isToday = stat.date == today
            val col = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = "$letter: ${stat.totalXp} XP"
            }
            col.addView(TextView(c).apply {
                text = if (stat.totalXp > 0) "${stat.totalXp}" else ""
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(Kit.FG2)
                gravity = Gravity.CENTER
            })
            // Empty space above, the column below, in proportion to the best day
            val inner = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val v = stat.totalXp.coerceAtLeast(0)
            inner.addView(Space(c), LinearLayout.LayoutParams(1, 0, (max - v).toFloat().coerceAtLeast(0.0001f)))
            inner.addView(View(c).apply {
                background = GradientDrawable().apply {
                    setColor(if (isToday) Kit.RED else if (v > 0) 0xFF00C853.toInt() else Kit.TRACK)
                    cornerRadius = Kit.dpf(c, 5f)
                }
            }, LinearLayout.LayoutParams(Kit.dp(c, 18), if (v > 0) 0 else Kit.dp(c, 4), if (v > 0) v.toFloat() else 0f))
            col.addView(inner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = Kit.dp(c, 4) })
            col.addView(TextView(c).apply {
                text = letter
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isToday) Kit.FG else Kit.FG2)
                setPadding(0, Kit.dp(c, 6), 0, 0)
            })
            box.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun barRow(parent: LinearLayout, name: String, value: String, progress: Int, max: Int, bar: Int) {
        val row = layoutInflater.inflate(R.layout.item_bar_row, parent, false)
        row.findViewById<TextView>(R.id.tv_bar_name).text = name
        row.findViewById<TextView>(R.id.tv_bar_value).text = value
        row.findViewById<ProgressBar>(R.id.pb_bar).apply {
            progressDrawable = ContextCompat.getDrawable(requireContext(), bar)
            this.max = max.coerceAtLeast(1)
            this.progress = progress
        }
        parent.addView(row)
    }

    private fun emptyRow(parent: LinearLayout, message: String) {
        parent.addView(TextView(requireContext()).apply {
            text = message
            setTextColor(Color.parseColor("#9E9E9E"))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
            setPadding(0, 16, 0, 16)
        })
    }

    private fun observeViewModel() {
        viewModel.totalXp.observe(viewLifecycleOwner) { xp ->
            currentXp = xp
            renderHero(xp)
            refreshGame()
        }

        viewModel.weeklyStats.observe(viewLifecycleOwner) { stats -> renderWeek(stats) }

        viewModel.streak.observe(viewLifecycleOwner) { streak -> binding.tvStreakNow.text = "$streak" }

        viewModel.xpBySource.observe(viewLifecycleOwner) { sources ->
            binding.llXpBreakdown.removeAllViews()
            val total = sources.sumOf { it.total }
            if (sources.isEmpty()) emptyRow(binding.llXpBreakdown, "No XP yet. Complete a labor to start.")
            sources.forEach { source ->
                barRow(
                    binding.llXpBreakdown,
                    formatSourceName(source.source), "${source.total} XP",
                    source.total, total, R.drawable.bg_xp_progress
                )
            }
        }

        viewModel.todayTimeByCategory.observe(viewLifecycleOwner) { categories ->
            binding.llTimeAllocation.removeAllViews()
            // Only worth a card when something was tracked
            val any = categories.isNotEmpty()
            binding.tvTimeLabel.visibility = if (any) View.VISIBLE else View.GONE
            binding.llTimeAllocation.visibility = if (any) View.VISIBLE else View.GONE
            val total = categories.sumOf { it.minutes }
            categories.forEach { cat ->
                val text = if (cat.minutes >= 60) "${cat.minutes / 60}h ${cat.minutes % 60}m" else "${cat.minutes}m"
                barRow(
                    binding.llTimeAllocation,
                    formatCategoryName(cat.category), text,
                    cat.minutes, total, R.drawable.bg_bar_rank
                )
            }
        }

        viewModel.levelUpEvent.observe(viewLifecycleOwner) { rank ->
            if (rank != null) {
                showLevelUpAnimation(rank)
                viewModel.clearLevelUp()
            }
        }
    }

    private fun showLevelUpAnimation(rank: RankSystem.Rank) {
        binding.flLevelUpOverlay.visibility = View.VISIBLE
        binding.tvLevelUpRank.text = rank.title
        binding.tvLevelUpRank.setTextColor(colorOf(rank))

        val scaleX = ObjectAnimator.ofFloat(binding.tvLevelUpRank, View.SCALE_X, 0.3f, 1.2f, 1f)
        val scaleY = ObjectAnimator.ofFloat(binding.tvLevelUpRank, View.SCALE_Y, 0.3f, 1.2f, 1f)
        val alpha = ObjectAnimator.ofFloat(binding.flLevelUpOverlay, View.ALPHA, 0f, 1f)
        AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            duration = 800
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }

        binding.flLevelUpOverlay.postDelayed({
            val overlay = _binding?.flLevelUpOverlay ?: return@postDelayed
            val fadeOut = ObjectAnimator.ofFloat(overlay, View.ALPHA, 1f, 0f)
            fadeOut.duration = 500
            fadeOut.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    _binding?.flLevelUpOverlay?.visibility = View.GONE
                }
            })
            fadeOut.start()
        }, 2500)
    }

    private fun formatXp(xp: Int): String = when {
        xp >= 1000000 -> String.format("%.1fM", xp / 1000000.0)
        xp >= 100000 -> String.format("%.1fk", xp / 1000.0)
        else -> String.format("%,d", xp)
    }

    private fun formatSourceName(source: String): String = when (source) {
        "labor" -> "Labors"
        "focus" -> "Focus sessions"
        "time_track" -> "Time tracking"
        "reflection" -> "Reflections"
        else -> source.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    private fun formatCategoryName(category: String): String = when (category) {
        "general" -> "Tracked time"
        "deep_work" -> "Deep work"
        "social_media" -> "Social media"
        "youtube" -> "YouTube"
        else -> category.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStats()
        if (_binding != null && currentXp >= 0) refreshGame()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bar = null
        _binding = null
    }
}
