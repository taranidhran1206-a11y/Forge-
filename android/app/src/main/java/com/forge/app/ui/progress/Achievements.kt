package com.forge.app.ui.progress

import android.content.Context
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import com.forge.app.focus.NudgeStore
import com.forge.app.fuel.Fuel
import com.forge.app.fuel.FuelDatabase
import com.forge.app.gym.GymDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The game layer on Rank: today's quests and the badges, both worked out from what Forge already records.
 * Nothing here gives XP of its own; a quest's reward is the XP that action already earns (labors, the
 * reflection) or, for the rest, progress towards a badge. The website does the same (web/js/screens/rank.js).
 */
object Achievements {

    data class Quest(val title: String, val progress: String, val done: Boolean, val reward: String, val givesXp: Boolean)

    data class Badge(val name: String, val about: String, val mark: String, val have: Int, val need: Int) {
        val unlocked get() = have >= need
        val fraction get() = if (need <= 0) 1f else (have.toFloat() / need).coerceIn(0f, 1f)
    }

    /** What the quests and badges are worked out from. */
    data class Facts(
        val laborsDone: Int = 0,
        val laborsTotal: Int = 0,
        /** What today's labors pay in all, capped like the XP is */
        val laborXp: Int = 0,
        val reflectedToday: Boolean = false,
        val focusedToday: Boolean = false,
        val trainedToday: Boolean = false,
        val proteinEaten: Int = 0,
        /** 0 when no Fuel goal is set */
        val proteinGoal: Int = 0,
        val everDidALabor: Boolean = false,
        val bestStreak: Int = 0,
        val focusMinutes: Int = 0,
        val workouts: Int = 0,
        val fuelDays: Int = 0,
        val reflections: Int = 0,
        val totalXp: Int = 0
    )

    fun quests(f: Facts): List<Quest> {
        val list = mutableListOf(
            Quest(
                "Clear today's labors", "${f.laborsDone}/${f.laborsTotal}",
                f.laborsTotal > 0 && f.laborsDone == f.laborsTotal,
                "+${f.laborXp} XP", true
            ),
            Quest("Write today's reflection", if (f.reflectedToday) "done" else "tonight", f.reflectedToday, "+15 XP", true),
            Quest("Finish a focus session", if (f.focusedToday) "done" else "0/1", f.focusedToday, "Deep diver", false),
            Quest("Train", if (f.trainedToday) "logged" else "not yet", f.trainedToday, "Gym rat", false)
        )
        if (f.proteinGoal > 0) {
            list += Quest("Hit your protein", "${f.proteinEaten}/${f.proteinGoal} g", f.proteinEaten >= f.proteinGoal, "Fuelled", false)
        }
        return list
    }

    fun badges(f: Facts): List<Badge> = listOf(
        Badge("First blood", "Finish your first labor", "1", if (f.everDidALabor) 1 else 0, 1),
        Badge("Spark", "A 3-day streak", "3d", f.bestStreak, 3),
        Badge("Week warrior", "A 7-day streak", "7d", f.bestStreak, 7),
        Badge("Unbroken", "A 30-day streak", "30d", f.bestStreak, 30),
        Badge("Deep diver", "10 hours of focus", "10h", f.focusMinutes / 60, 10),
        Badge("Gym rat", "20 workouts logged", "20", f.workouts, 20),
        Badge("Fuelled", "Meals logged on 14 days", "14", f.fuelDays, 14),
        Badge("Philosopher", "30 reflections", "30", f.reflections, 30),
        Badge("Golden", "Reach Gold (2,000 XP)", "Au", f.totalXp, 2000)
    )

    /** The longest run of consecutive days in [dates] (yyyy-MM-dd, any order). */
    fun bestStreak(dates: Collection<String>): Int {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val days = dates.mapNotNull { d ->
            try { sdf.parse(d)?.let { Calendar.getInstance().apply { time = it }.let { c -> dayNumber(c) } } } catch (_: Exception) { null }
        }.distinct().sorted()
        var best = 0
        var run = 0
        var prev: Long? = null
        for (d in days) {
            run = if (prev != null && d == prev + 1) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }

    /** Days since the epoch in local time, so a daylight-saving change can't split a streak. */
    private fun dayNumber(c: Calendar): Long {
        val y = c.get(Calendar.YEAR)
        val doy = c.get(Calendar.DAY_OF_YEAR)
        var days = 0L
        for (year in 1970 until y) days += if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 366 else 365
        return days + doy
    }

    /** Reads everything the quests and badges need. */
    suspend fun facts(c: Context): Facts = withContext(Dispatchers.IO) {
        val app = c.applicationContext
        val repo = ForgeRepository(ForgeDatabase.getDatabase(app))
        val today = repo.getTodayDate()
        val labors = repo.getLaborsForDateSync(today)
        val stats = try { repo.getStatsForWeek("0000-01-01", "9999-12-31") } catch (_: Exception) { emptyList() }
        val gym = GymDatabase.get(app).gymDao()
        val workouts = try { gym.recentWorkouts(100_000).first() } catch (_: Exception) { emptyList() }
        val active = try { gym.activeWorkoutNow() } catch (_: Exception) { null }
        val fuel = FuelDatabase.get(app).dao()
        val fuelDays = try { fuel.totalsSinceNow("0000-01-01").count { it.kcal > 0 } } catch (_: Exception) { 0 }
        val eatenProtein = try { fuel.dayNow(today).sumOf { it.protein }.roundToInt() } catch (_: Exception) { 0 }
        Facts(
            laborsDone = labors.count { it.done },
            laborsTotal = labors.size,
            laborXp = labors.sumOf { it.xpReward }.coerceAtMost(ForgeRepository.DAILY_LABOR_XP_CAP),
            reflectedToday = try { repo.getReflectionForDate(today) != null } catch (_: Exception) { false },
            focusedToday = NudgeStore.today(app).sessions > 0 || (stats.firstOrNull { it.date == today }?.focusMinutes ?: 0) > 0,
            trainedToday = workouts.any { it.date == today } || active?.date == today,
            proteinEaten = eatenProtein,
            proteinGoal = if (Fuel.hasProfile(app)) Fuel.goals(app).protein else 0,
            everDidALabor = stats.any { it.laborsCompleted > 0 },
            bestStreak = bestStreak(stats.filter { it.laborsCompleted > 0 }.map { it.date }),
            focusMinutes = stats.sumOf { it.focusMinutes },
            workouts = workouts.size,
            fuelDays = fuelDays,
            reflections = try { repo.getReflectionCount().first() } catch (_: Exception) { 0 },
            totalXp = try { repo.getTotalXpSync() } catch (_: Exception) { 0 }
        )
    }
}
