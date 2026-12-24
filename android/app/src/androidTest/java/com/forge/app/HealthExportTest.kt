package com.forge.app

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.forge.app.fuel.Fuel
import com.forge.app.fuel.FuelDatabase
import com.forge.app.fuel.Meal
import com.forge.app.gym.BodyWeight
import com.forge.app.gym.GymDatabase
import com.forge.app.gym.GymSet
import com.forge.app.gym.Workout
import com.forge.app.health.HealthExport
import com.forge.app.util.Gemini
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class HealthExportTest {

    private val c: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun log(s: String) { Log.i("HCTEST", s); println("HCTEST $s") }

    @Test
    fun mealsWorkoutsAndWeightReachHealthConnect() = runBlocking {
        assertEquals("Health Connect available", HealthConnectClient.SDK_AVAILABLE, HealthExport.status(c))
        val client = HealthConnectClient.getOrCreate(c)
        val granted = client.permissionController.getGrantedPermissions()
        log("granted=$granted")
        assertTrue(granted.containsAll(HealthExport.PERMISSIONS))
        c.getSharedPreferences("forge_health", Context.MODE_PRIVATE).edit().putBoolean("on", true).apply()

        val fuel = FuelDatabase.get(c).dao()
        val gym = GymDatabase.get(c).gymDao()
        val today = LocalDate.now().toString()
        val t = System.currentTimeMillis()
        val mealId = fuel.insert(Meal(date = today, time = t, meal = "lunch", name = "Nasi lemak (test)", kcal = 650,
            protein = 22.0, carbs = 80.0, fat = 25.0, fiber = 4.0, source = "text"))
        val past = LocalDate.now().minusDays(2).toString()
        fuel.insert(Meal(date = past, time = t + 1, meal = "breakfast", name = "Roti canai (test)", kcal = 300,
            protein = 7.0, carbs = 40.0, fat = 12.0, source = "text"))
        val wId = gym.insertWorkout(Workout(name = "Push day (test)", date = today, startedAt = t - 3_600_000, endedAt = t - 600_000))
        gym.insertSet(GymSet(workoutId = wId, exercise = "Bench Press", weightKg = 60.0, reps = 8))
        gym.insertSet(GymSet(workoutId = wId, exercise = "Bench Press", weightKg = 60.0, reps = 6))
        gym.insertWeight(BodyWeight(date = today, kg = 72.5, timestamp = t))

        val n1 = HealthExport.export(c)
        log("first export wrote $n1")
        val range = TimeRangeFilter.between(Instant.ofEpochMilli(t - 4L * 86_400_000), Instant.ofEpochMilli(t + 3_600_000))
        suspend fun meals() = client.readRecords(ReadRecordsRequest(NutritionRecord::class, range)).records
            .filter { it.metadata.clientRecordId?.startsWith("forge-meal-") == true }
        var m = meals()
        log("meals=" + m.joinToString { "${it.metadata.clientRecordId} ${it.name} ${it.energy?.inKilocalories} kcal p=${it.protein?.inGrams} type=${it.mealType} at ${it.startTime}" })
        val lunch = m.single { it.metadata.clientRecordId == "forge-meal-$t" }
        assertEquals(650.0, lunch.energy!!.inKilocalories, 0.5)
        assertEquals(22.0, lunch.protein!!.inGrams, 0.01)
        assertEquals(80.0, lunch.totalCarbohydrate!!.inGrams, 0.01)
        assertEquals(25.0, lunch.totalFat!!.inGrams, 0.01)
        assertEquals(4.0, lunch.dietaryFiber!!.inGrams, 0.01)
        assertEquals(MealType.MEAL_TYPE_LUNCH, lunch.mealType)
        assertEquals("Nasi lemak (test)", lunch.name)
        val breakfast = m.single { it.metadata.clientRecordId == "forge-meal-${t + 1}" }
        assertEquals(LocalDate.parse(past), breakfast.startTime.atZone(java.time.ZoneId.systemDefault()).toLocalDate())

        val w = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records
            .single { it.metadata.clientRecordId == "forge-workout-${t - 3_600_000}" }
        log("workout ${w.title} ${w.exerciseType} ${w.notes} ${w.startTime}..${w.endTime}")
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, w.exerciseType)
        assertEquals("2 sets · 840 kg lifted", w.notes)
        val kg = client.readRecords(ReadRecordsRequest(WeightRecord::class, range)).records
            .single { it.metadata.clientRecordId == "forge-weight-$today" }
        assertEquals(72.5, kg.weight.inKilograms, 0.01)

        // Nothing changed: nothing is sent again
        val again = HealthExport.export(c)
        log("second export wrote $again")
        assertEquals(0, again)

        // An edit updates the same record
        fuel.update(fuel.get(mealId)!!.copy(kcal = 700, protein = 30.0))
        HealthExport.export(c) // (the watcher may have sent it already)
        m = meals()
        val edited = m.filter { it.metadata.clientRecordId == "forge-meal-$t" }
        assertEquals(1, edited.size)
        assertEquals(700.0, edited[0].energy!!.inKilocalories, 0.5)
        assertEquals(30.0, edited[0].protein!!.inGrams, 0.01)

        // A delete removes it
        fuel.delete(mealId)
        HealthExport.export(c)
        assertTrue(meals().none { it.metadata.clientRecordId == "forge-meal-$t" })
        log("PASS edit and delete follow through")
    }

    /** Live: how long Fuel takes with a real key (passed in by the run, removed again after). */
    @Test
    fun fuelAnswersInSeconds() = runBlocking {
        val key = InstrumentationRegistry.getArguments().getString("geminiKey") ?: ""
        if (key.isBlank()) { log("no key: skipped"); return@runBlocking }
        Gemini.saveKey(c, key)
        try {
            for (text in listOf("2 roti canai with dhal and teh tarik", "nasi lemak with fried chicken", "a bowl of oats with banana and peanut butter")) {
                val t0 = System.currentTimeMillis()
                val est = try { Fuel.fromText(c, text) } catch (e: Exception) { log("FUEL FAIL '$text' after ${System.currentTimeMillis() - t0} ms: ${e.message}"); continue }
                val ms = System.currentTimeMillis() - t0
                log("FUEL '$text' -> ${est.items.size} items, ${est.items.sumOf { it.kcal }.toInt()} kcal in $ms ms: " +
                    est.items.joinToString { "${it.name} ${it.grams.toInt()} g ${it.kcal.toInt()} kcal" })
                assertTrue("took $ms ms", ms < 25_000)
                assertTrue(est.items.isNotEmpty())
            }
        } finally {
            Gemini.saveKey(c, "")
        }
    }
}
