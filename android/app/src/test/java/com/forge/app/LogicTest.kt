package com.forge.app

import com.forge.app.alarm.AlarmStore
import com.forge.app.alarm.RepCounter
import com.forge.app.critique.Verdict
import com.forge.app.data.model.Labor
import com.forge.app.data.model.LaborTime
import com.forge.app.fuel.FoodItem
import com.forge.app.fuel.Fuel
import com.forge.app.ui.progress.Achievements
import com.forge.app.gym.Strength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class LogicTest {

    @Test
    fun repCounterNeedsAFullRep() {
        val c = RepCounter(RepCounter.Exercise.PUSHUPS)
        // Arms straight, down, back up: one rep (feed each angle a few times for the smoothing)
        listOf(170.0, 80.0, 170.0).forEach { a -> repeat(10) { c.feed(a) } }
        assertEquals(1, c.reps)
        // A half rep (only down to 120°) doesn't count
        listOf(120.0, 170.0).forEach { a -> repeat(10) { c.feed(a) } }
        assertEquals(1, c.reps)
        listOf(70.0, 175.0, 70.0, 175.0).forEach { a -> repeat(10) { c.feed(a) } }
        assertEquals(3, c.reps)
    }

    @Test
    fun repCounterWaitsForTheStartPosition() {
        val c = RepCounter(RepCounter.Exercise.SQUATS)
        // Starting already squatted and standing up isn't a rep
        listOf(90.0, 170.0).forEach { a -> repeat(10) { c.feed(a) } }
        assertEquals(0, c.reps)
        listOf(90.0, 170.0).forEach { a -> repeat(10) { c.feed(a) } }
        assertEquals(1, c.reps)
    }

    @Test
    fun angleAtJoint() {
        assertEquals(90.0, RepCounter.angleAt(0.0, 1.0, 0.0, 0.0, 1.0, 0.0), 0.001)
        assertEquals(180.0, RepCounter.angleAt(-1.0, 0.0, 0.0, 0.0, 1.0, 0.0), 0.001)
        assertEquals(45.0, RepCounter.angleAt(1.0, 1.0, 0.0, 0.0, 1.0, 0.0), 0.001)
    }

    private fun at(year: Int, month: Int, day: Int, h: Int, m: Int) = Calendar.getInstance().apply {
        set(year, month, day, h, m, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun alarmRingsNextMatchingDay() {
        // Friday 28 Nov 2025... use a fixed date: Wed 3 Dec 2025, 07:00
        val now = at(2025, Calendar.DECEMBER, 3, 7, 0)
        val weekdays = AlarmStore.Alarm(1, 6, 30, setOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY))
        // 06:30 already passed today, so Thursday 06:30
        assertEquals(at(2025, Calendar.DECEMBER, 4, 6, 30), AlarmStore.nextTrigger(weekdays, now))
        val later = weekdays.copy(hour = 8, minute = 0)
        assertEquals(at(2025, Calendar.DECEMBER, 3, 8, 0), AlarmStore.nextTrigger(later, now))
        // Weekend-only from a Wednesday → Saturday
        val weekend = weekdays.copy(days = setOf(Calendar.SATURDAY, Calendar.SUNDAY))
        assertEquals(at(2025, Calendar.DECEMBER, 6, 6, 30), AlarmStore.nextTrigger(weekend, now))
        // Once, and off
        assertEquals(at(2025, Calendar.DECEMBER, 4, 6, 30), AlarmStore.nextTrigger(weekdays.copy(days = emptySet()), now))
        assertEquals(null, AlarmStore.nextTrigger(weekdays.copy(enabled = false), now))
    }

    @Test
    fun verdictScoreSkipsPartsThatDidNotApply() {
        val parts = listOf(
            Verdict.Part("labors", "Labors", 100, ""),
            Verdict.Part("focus", "Focus", 50, ""),
            Verdict.Part("training", "Training", null, "Rest day"),
            Verdict.Part("fuel", "Fuel", null, ""),
            Verdict.Part("mind", "Reflection", 0, "")
        )
        // (100*30 + 50*25 + 0*10) / 65 = 65.4
        assertEquals(65, Verdict.overall(parts))
        assertEquals(0, Verdict.overall(emptyList()))
    }

    @Test
    fun verdictRoundTrips() {
        val r = Verdict.Result("2025-12-03", 72, "Solid.", listOf("Trained"), listOf("Start earlier"),
            listOf(Verdict.Part("labors", "Labors", 80, "4 of 5"), Verdict.Part("fuel", "Fuel", null, "Nothing logged")), 5L)
        val back = Verdict.Result.fromJson(r.toJson())!!
        assertEquals(r, back)
    }

    @Test
    fun strengthMaths() {
        assertEquals(100.0, Strength.e1rm(100.0, 1), 0.5)
        assertTrue(Strength.e1rm(80.0, 8) > 95.0)
    }

    @Test
    fun fuelGoalsAreSensible() {
        val g = Fuel.suggest(Fuel.Profile(male = true, age = 20, heightCm = 175, weightKg = 70.0, activity = 2, aim = 1))
        assertTrue(g.kcal in 2600..3300)
        assertEquals(126, g.protein)
        val cut = Fuel.suggest(Fuel.Profile(male = false, age = 30, heightCm = 150, weightKg = 45.0, activity = 0, aim = -1))
        assertTrue(cut.kcal >= 1200)
    }

    @Test
    fun laborTimeComesFromTheNameOrTheHour() {
        assertEquals(LaborTime.MORNING, LaborTime.fromName("Morning prep"))
        assertEquals(LaborTime.EVENING, LaborTime.fromName("Night walk"))
        assertEquals(LaborTime.AFTERNOON, LaborTime.fromName("Lunch with Naeem"))
        assertEquals(null, LaborTime.fromName("Gym"))
        assertEquals(LaborTime.MORNING, LaborTime.guess("Gym", 7))
        assertEquals(LaborTime.AFTERNOON, LaborTime.guess("Gym", 14))
        assertEquals(LaborTime.EVENING, LaborTime.guess("Gym", 21))
        assertEquals(LaborTime.MORNING, LaborTime.guess("Morning prep", 21))
    }

    @Test
    fun onlyLaborsFiledByTheOldDialogAreMoved() {
        // Added before 2.5: Afternoon at 12:00, whatever the name said
        assertEquals(LaborTime.MORNING, LaborTime.misfiled(Labor(name = "Morning prep", time = "12:00", timeOfDay = "AFTERNOON", date = "d")))
        assertEquals(null, LaborTime.misfiled(Labor(name = "Gym", time = "12:00", timeOfDay = "AFTERNOON", date = "d")))
        // Chosen on purpose, or from the starter list: left alone
        assertEquals(null, LaborTime.misfiled(Labor(name = "Morning prep", time = "13:00", timeOfDay = "AFTERNOON", date = "d")))
        assertEquals(null, LaborTime.misfiled(Labor(name = "Evening run", time = "08:00", timeOfDay = "MORNING", date = "d")))
    }

    @Test
    fun bestStreakIsTheLongestRunOfDays() {
        assertEquals(0, Achievements.bestStreak(emptyList()))
        assertEquals(1, Achievements.bestStreak(listOf("2026-12-01")))
        assertEquals(3, Achievements.bestStreak(listOf("2026-12-03", "2026-12-01", "2026-12-02", "2026-12-05")))
        // Across a month and a year end
        assertEquals(4, Achievements.bestStreak(listOf("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-04")))
        assertEquals(2, Achievements.bestStreak(listOf("2026-02-28", "2026-03-01")))
    }

    @Test
    fun questsAndBadgesFollowTheFacts() {
        val f = Achievements.Facts(laborsDone = 2, laborsTotal = 4, laborXp = 40, reflectedToday = true, bestStreak = 7, totalXp = 2100)
        val q = Achievements.quests(f)
        assertEquals(4, q.size) // no protein quest without a Fuel goal
        assertTrue(!q[0].done && q[0].reward == "+40 XP")
        assertTrue(q[1].done)
        assertEquals(5, Achievements.quests(f.copy(proteinGoal = 117, proteinEaten = 120)).size)
        val b = Achievements.badges(f).associateBy { it.name }
        assertTrue(b.getValue("Week warrior").unlocked)
        assertTrue(!b.getValue("Unbroken").unlocked)
        assertTrue(b.getValue("Golden").unlocked)
    }

    @Test
    fun aUsdaMatchIsTakenOnlyWhenItsCaloriesAreBelievable() {
        // Gemini: 150 g roti canai at 450 kcal (300 per 100 g)
        val roti = FoodItem("Roti canai", 150.0, 450.0, 9.0, 55.0, 20.0)
        assertTrue(Fuel.believable(roti, Fuel.Per100("Bread, paratha", 326.0, 6.4, 43.9, 14.7, 4.9)))
        // A search that found something else entirely (a 40 kcal soup) is ignored
        assertTrue(!Fuel.believable(roti, Fuel.Per100("Soup, vegetable", 40.0, 1.0, 6.0, 1.0, 1.0)))
        // Water is 0 either way; no grams means nothing to scale
        assertTrue(Fuel.believable(FoodItem("Water", 300.0, 0.0, 0.0, 0.0, 0.0), Fuel.Per100("Water, tap", 0.0, 0.0, 0.0, 0.0, 0.0)))
        assertTrue(!Fuel.believable(FoodItem("Rice", 0.0, 200.0, 4.0, 44.0, 0.4), Fuel.Per100("Rice, white, cooked", 130.0, 2.7, 28.0, 0.3, 0.4)))
    }

    @Test
    fun foodItemsKeepWhereTheirNumbersCameFrom() {
        val item = FoodItem("Rice", 200.0, 260.0, 5.4, 56.0, 0.6, 0.8, ref = "USDA · Rice, white, cooked")
        assertEquals("USDA · Rice, white, cooked", item.scaled(0.5).ref)
        val back = FoodItem.fromJson(item.toJson())
        assertEquals("USDA · Rice, white, cooked", back.ref)
        assertTrue(!FoodItem("Rice", 1.0, 1.0, 0.0, 0.0, 0.0).toJson().has("ref"))
    }

    @Test
    fun todayWidgetShowsOnlyWholeLines() {
        // 4x2 on a phone is about 200dp: three lines, not three and a half
        assertEquals(3, com.forge.app.widget.TodayPlanWidget.rowsFor(200))
        assertEquals(1, com.forge.app.widget.TodayPlanWidget.rowsFor(110))
        assertEquals(6, com.forge.app.widget.TodayPlanWidget.rowsFor(400))
        assertEquals(3, com.forge.app.widget.TodayPlanWidget.rowsFor(0))
        // Bigger text, fewer lines
        assertEquals(2, com.forge.app.widget.TodayPlanWidget.rowsFor(200, 1.3f))
    }

    @Test
    fun formCheckMatchesForgeExercisesToRepGrader() {
        val k = com.forge.app.gym.FormCheck::keyFor
        assertEquals("squat", k("Barbell Squat"))
        assertEquals("squat", k("Front Barbell Squat"))
        assertEquals(null, k("Jump Squat"))
        assertEquals("bench", k("Barbell Bench Press - Medium Grip"))
        assertEquals("press", k("Standing Military Press"))
        assertEquals("press", k("Dumbbell Standing Overhead Press"))
        assertEquals("pushup", k("Pushups"))
        assertEquals("pullup", k("Pullups"))
        assertEquals("pullup", k("Pull Up (neutral Grip)"))
        assertEquals(null, k("Band Assisted Pull-Up"))
        assertEquals("curl", k("Dumbbell Bicep Curl"))
        assertEquals(null, k("Lying Leg Curls"))
        assertEquals("row", k("Bent Over Barbell Row"))
        assertEquals(null, k("Upright Barbell Row"))
        assertEquals("deadlift", k("Barbell Deadlift"))
        assertEquals(null, k("Dumbbell Flyes"))
    }

    @Test
    fun formCheckResultBecomesOneNoteLine() {
        val json = """{"type":"repgrader:result","v":1,"ex":"squat","name":"Squat","reps":8,"score":82,"grade":"Solid form",
            "fixes":[{"label":"Knees cave in","cue":"Push the knees out","flag":3,"total":8}],"passed":[],"scores":[80,84],"summary":"x"}"""
        val r = com.forge.app.gym.FormCheck.parse(json)!!
        assertEquals(8, r.reps)
        val line = com.forge.app.gym.FormCheck.noteLine(r, java.time.LocalDate.of(2026, 12, 20))
        assertEquals("Form check 20 Dec · 8 reps · 82/100 Solid form · fix: Knees cave in", line)
        // An older form check line is replaced; the rest of the note stays
        val merged = com.forge.app.gym.FormCheck.merge("Seat on 4\nForm check 1 Dec · 5 reps · 60/100 D · fix: x", line)
        assertEquals("Seat on 4\n$line", merged)
        assertEquals(line, com.forge.app.gym.FormCheck.merge(null, line))
        assertEquals(null, com.forge.app.gym.FormCheck.parse("""{"type":"other"}"""))
        assertEquals(null, com.forge.app.gym.FormCheck.parse("not json"))
    }

    // ── Gemini: a stalled model doesn't hold a request up ──

    private val tiny = com.forge.app.util.Gemini.Budget(hedgeMs = 100, totalMs = 600)

    @Test
    fun geminiAsksTheNextModelWhenOneStalls() = kotlinx.coroutines.runBlocking {
        val g = com.forge.app.util.Gemini
        val t0 = System.currentTimeMillis()
        val w = g.race(listOf("a", "b", "c"), tiny) { m ->
            if (m == "a") kotlinx.coroutines.delay(5_000)
            kotlinx.coroutines.delay(20)
            com.forge.app.util.Gemini.Attempt.Answer(m, "from $m")
        }
        assertEquals("b", w.model)
        assertTrue(System.currentTimeMillis() - t0 < 1_000)
    }

    @Test
    fun geminiMovesOnAtOnceFromABusyModelAndStopsOnABadKey() = kotlinx.coroutines.runBlocking {
        val g = com.forge.app.util.Gemini
        val t0 = System.currentTimeMillis()
        val w = g.race(listOf("a", "b"), tiny) { m ->
            if (m == "a") g.judge(m, 503, """{"error":{"message":"overloaded"}}""") else g.judge(m, 200, """{"candidates":[{"content":{"parts":[{"text":"{}"}]}}]}""")
        }
        assertEquals("b", w.model)
        assertTrue(System.currentTimeMillis() - t0 < 90)
        val stopped = try { g.race(listOf("a", "b"), tiny) { m -> g.judge(m, 401, "") }; "no" } catch (e: com.forge.app.util.Gemini.Failure) { e.message }
        assertEquals("error 401", stopped)
    }

    @Test
    fun geminiGivesUpAtTheDeadline() = kotlinx.coroutines.runBlocking {
        val g = com.forge.app.util.Gemini
        val t0 = System.currentTimeMillis()
        val failed = try {
            g.race(listOf("a", "b"), tiny) { m -> kotlinx.coroutines.delay(5_000); com.forge.app.util.Gemini.Attempt.Answer(m, "late") }
            false
        } catch (e: com.forge.app.util.Gemini.Failure) { true }
        val took = System.currentTimeMillis() - t0
        assertTrue(failed)
        assertTrue("took $took ms", took in 550..1_200)
    }

    @Test
    fun geminiTreatsACutOffReplyAsAMiss() {
        val g = com.forge.app.util.Gemini
        assertTrue(g.judge("a", 200, """{"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[{"text":"{\"items\""}]}}]}""") is com.forge.app.util.Gemini.Attempt.Miss)
        val thought = g.judge("a", 200, """{"candidates":[{"content":{"parts":[{"thought":true,"text":"hmm"},{"text":"{}"}]}}]}""")
        assertEquals("{}", (thought as com.forge.app.util.Gemini.Attempt.Answer).text)
        assertTrue(g.judge("a", 404, "") is com.forge.app.util.Gemini.Attempt.Miss)
    }
}
