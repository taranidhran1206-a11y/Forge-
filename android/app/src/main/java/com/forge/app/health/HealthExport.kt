package com.forge.app.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.room.InvalidationTracker
import com.forge.app.fuel.FuelDatabase
import com.forge.app.gym.GymDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Sends Forge's meals (calories, protein, carbs, fat, fiber), finished workouts and body weight to
 * Health Connect, so other apps on this phone (Samsung Health, Google Health, a gym or coaching app)
 * can read them. Forge only writes; it reads nothing back.
 *
 * Each Forge row becomes one Health Connect record with its own client id, so a meal you edit is
 * updated there and a meal you delete is removed. Meals that came from another device through sync
 * are sent too, since Health Connect lives on each phone. The last [DAYS] days are kept in step.
 */
object HealthExport {

    private const val PREFS = "forge_health"
    private const val DAYS = 30L
    const val PROVIDER = "com.google.android.apps.healthdata"

    val PERMISSIONS: Set<String> = setOf(
        HealthPermission.getWritePermission(NutritionRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class)
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var pending: Job? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ── state ──

    /** HealthConnectClient's status: available, needs installing or updating, or not on this phone. */
    fun status(c: Context): Int = try {
        HealthConnectClient.getSdkStatus(c.applicationContext, PROVIDER)
    } catch (_: Exception) {
        HealthConnectClient.SDK_UNAVAILABLE
    }

    fun available(c: Context) = status(c) == HealthConnectClient.SDK_AVAILABLE

    fun enabled(c: Context) = prefs(c).getBoolean("on", false)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("on", on).apply()
        if (on) kick(c, 0) else pending?.cancel()
    }

    fun lastSent(c: Context): Long = prefs(c).getLong("last", 0)
    fun lastError(c: Context): String? = prefs(c).getString("error", null)

    suspend fun granted(c: Context): Set<String> = try {
        HealthConnectClient.getOrCreate(c.applicationContext).permissionController.getGrantedPermissions()
            .intersect(PERMISSIONS)
    } catch (_: Exception) {
        emptySet()
    }

    /** Play Store page to install or update Health Connect (Android 13 and older). */
    fun installIntent(): Intent = Intent(Intent.ACTION_VIEW,
        Uri.parse("market://details?id=$PROVIDER&url=healthconnect%3A%2F%2Fonboarding"))
        .setPackage("com.android.vending")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Health Connect's own screen, where you see what Forge wrote and change its permissions. */
    fun manageIntent(c: Context): Intent =
        HealthConnectClient.getHealthConnectManageDataIntent(c.applicationContext, PROVIDER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ── when to send ──

    /** Follows meals, workouts and body weight, and sends a few seconds after they change. */
    fun watch(c: Context) {
        val app = c.applicationContext
        fun observe(db: androidx.room.RoomDatabase, vararg tables: String) = try {
            db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(arrayOf(*tables)) {
                override fun onInvalidated(tables: Set<String>) = kick(app)
            })
        } catch (_: Exception) {
        }
        observe(FuelDatabase.get(app), "meals")
        observe(GymDatabase.get(app), "workouts", "gym_sets", "body_weights")
        kick(app) // catch up on anything that changed while Forge was closed
    }

    /** A send soon: one for a burst of changes. */
    fun kick(c: Context, delayMs: Long = 4_000) {
        val app = c.applicationContext
        if (!enabled(app)) return
        synchronized(this) {
            pending?.cancel()
            pending = scope.launch {
                delay(delayMs)
                withContext(NonCancellable) {
                    try {
                        export(app)
                    } catch (e: Exception) {
                        prefs(app).edit().putString("error", e.message ?: e.javaClass.simpleName).apply()
                    }
                }
            }
        }
    }

    // ── sending ──

    /** One Forge row as it goes to Health Connect. */
    internal class Item(val type: String, val id: String, val date: String, val hash: String, val record: (Long) -> Record)

    private class Sent(val hash: String, val date: String)

    /** Sends what changed and removes what was deleted. Returns how many records were written or removed. */
    suspend fun export(c: Context): Int = withContext(Dispatchers.IO) { mutex.withLock {
        val app = c.applicationContext
        if (!enabled(app) || !available(app)) return@withLock 0
        val client = HealthConnectClient.getOrCreate(app)
        val granted = client.permissionController.getGrantedPermissions()
        val can = mapOf(
            "meal" to (HealthPermission.getWritePermission(NutritionRecord::class) in granted),
            "workout" to (HealthPermission.getWritePermission(ExerciseSessionRecord::class) in granted),
            "weight" to (HealthPermission.getWritePermission(WeightRecord::class) in granted)
        )
        if (can.values.none { it }) {
            prefs(app).edit().putString("error", "Forge isn't allowed to write to Health Connect. Turn it on again to allow it.").apply()
            return@withLock 0
        }

        val from = LocalDate.now().minusDays(DAYS).toString()
        val items = buildList {
            if (can["meal"] == true) addAll(meals(app, from))
            if (can["workout"] == true) addAll(workouts(app, from))
            if (can["weight"] == true) addAll(weights(app, from))
        }
        val sent = loadSent(app)
        val now = System.currentTimeMillis()

        // New or changed rows: a higher version replaces the record with the same client id
        val fresh = items.filter { sent[it.id]?.hash != it.hash }
        fresh.chunked(100).forEach { chunk -> client.insertRecords(chunk.map { it.record(now) }) }

        // Rows deleted in Forge (or no longer allowed) come out of Health Connect too
        val here = items.mapTo(HashSet()) { it.id }
        val gone = sent.filter { (id, s) -> s.date >= from && id !in here && can[typeOf(id)] == true }.keys
        gone.groupBy { typeOf(it) }.forEach { (type, ids) ->
            val cls: KClass<out Record> = when (type) {
                "meal" -> NutritionRecord::class
                "workout" -> ExerciseSessionRecord::class
                else -> WeightRecord::class
            }
            ids.chunked(100).forEach { client.deleteRecords(cls, emptyList(), it) }
        }

        val next = HashMap<String, Sent>()
        sent.forEach { (id, s) -> if (id !in gone && s.date >= from) next[id] = s }
        items.forEach { next[it.id] = Sent(it.hash, it.date) }
        saveSent(app, next)
        prefs(app).edit().putLong("last", now).remove("error").apply()
        fresh.size + gone.size
    } }

    private fun typeOf(id: String) = id.removePrefix("forge-").substringBefore('-')

    private fun loadSent(c: Context): MutableMap<String, Sent> {
        val out = HashMap<String, Sent>()
        try {
            val o = JSONObject(prefs(c).getString("sent", "{}") ?: "{}")
            o.keys().forEach { k -> val e = o.getJSONObject(k); out[k] = Sent(e.getString("h"), e.getString("d")) }
        } catch (_: Exception) {
        }
        return out
    }

    private fun saveSent(c: Context, m: Map<String, Sent>) {
        val o = JSONObject()
        m.forEach { (k, s) -> o.put(k, JSONObject().put("h", s.hash).put("d", s.date)) }
        prefs(c).edit().putString("sent", o.toString()).apply()
    }

    internal fun hash(vararg parts: Any?): String =
        MessageDigest.getInstance("SHA-1").digest(parts.joinToString("\u0001").toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)

    private fun zone(at: Instant) = ZoneId.systemDefault().rules.getOffset(at)

    /** When a meal was eaten: when it was logged, or for a meal logged on another day, a usual time for it. */
    internal fun mealStart(date: String, loggedAt: Long, meal: String, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val d = LocalDate.parse(date)
        val logged = Instant.ofEpochMilli(loggedAt)
        if (logged.atZone(zone).toLocalDate() == d) return logged
        val usual = when (meal) {
            "breakfast" -> LocalTime.of(8, 0)
            "lunch" -> LocalTime.of(13, 0)
            "dinner" -> LocalTime.of(19, 30)
            else -> LocalTime.of(16, 0)
        }
        return d.atTime(usual).atZone(zone).toInstant()
    }

    private fun mealType(meal: String) = when (meal) {
        "breakfast" -> MealType.MEAL_TYPE_BREAKFAST
        "lunch" -> MealType.MEAL_TYPE_LUNCH
        "dinner" -> MealType.MEAL_TYPE_DINNER
        "snack" -> MealType.MEAL_TYPE_SNACK
        else -> MealType.MEAL_TYPE_UNKNOWN
    }

    private fun ok(v: Double) = if (v.isNaN() || v < 0) 0.0 else minOf(v, 99_999.0)

    private fun meals(c: Context, from: String): List<Item> {
        val out = ArrayList<Item>()
        val seen = HashSet<String>()
        FuelDatabase.get(c).openHelper.readableDatabase.query(
            "SELECT id, date, time, meal, name, kcal, protein, carbs, fat, fiber FROM meals WHERE date >= ? ORDER BY id",
            arrayOf<Any?>(from)
        ).use { cur ->
            while (cur.moveToNext()) {
                val rowId = cur.getLong(0)
                val date = cur.getString(1)
                val time = cur.getLong(2)
                val meal = cur.getString(3) ?: "snack"
                val name = cur.getString(4) ?: ""
                val kcal = ok(cur.getDouble(5))
                val protein = ok(cur.getDouble(6))
                val carbs = ok(cur.getDouble(7))
                val fat = ok(cur.getDouble(8))
                val fiber = ok(cur.getDouble(9))
                // The logged time travels with the meal through sync, so it names the meal on every device
                var id = "forge-meal-$time"
                if (!seen.add(id)) id = "forge-meal-$time-$rowId"
                val start = try { mealStart(date, time, meal) } catch (_: Exception) { continue }
                out += Item("meal", id, date, hash(date, time, meal, name, kcal, protein, carbs, fat, fiber)) { version ->
                    NutritionRecord(
                        startTime = start,
                        startZoneOffset = zone(start),
                        endTime = start.plusSeconds(60),
                        endZoneOffset = zone(start),
                        metadata = Metadata.manualEntry(clientRecordId = id, clientRecordVersion = version),
                        energy = Energy.kilocalories(kcal),
                        protein = Mass.grams(protein),
                        totalCarbohydrate = Mass.grams(carbs),
                        totalFat = Mass.grams(fat),
                        dietaryFiber = Mass.grams(fiber),
                        name = name.take(100).ifBlank { null },
                        mealType = mealType(meal)
                    )
                }
            }
        }
        return out
    }

    private fun workouts(c: Context, from: String): List<Item> {
        val out = ArrayList<Item>()
        GymDatabase.get(c).openHelper.readableDatabase.query(
            "SELECT w.name, w.date, w.startedAt, w.endedAt, " +
                "(SELECT COUNT(*) FROM gym_sets s WHERE s.workoutId = w.id AND s.done = 1), " +
                "(SELECT COALESCE(SUM(s.weightKg * s.reps), 0) FROM gym_sets s WHERE s.workoutId = w.id AND s.done = 1) " +
                "FROM workouts w WHERE w.endedAt IS NOT NULL AND w.date >= ?",
            arrayOf<Any?>(from)
        ).use { cur ->
            while (cur.moveToNext()) {
                val name = cur.getString(0) ?: "Workout"
                val date = cur.getString(1)
                val startedAt = cur.getLong(2)
                val endedAt = cur.getLong(3)
                val sets = cur.getInt(4)
                val volume = cur.getDouble(5)
                val start = Instant.ofEpochMilli(startedAt)
                val end = Instant.ofEpochMilli(maxOf(endedAt, startedAt + 60_000))
                val id = "forge-workout-$startedAt"
                val notes = "$sets set${if (sets == 1) "" else "s"}" + if (volume > 0) " · ${volume.toLong()} kg lifted" else ""
                out += Item("workout", id, date, hash(name, date, startedAt, endedAt, sets, volume)) { version ->
                    ExerciseSessionRecord(
                        startTime = start,
                        startZoneOffset = zone(start),
                        endTime = end,
                        endZoneOffset = zone(end),
                        metadata = Metadata.manualEntry(clientRecordId = id, clientRecordVersion = version),
                        exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                        title = name.take(100),
                        notes = notes
                    )
                }
            }
        }
        return out
    }

    private fun weights(c: Context, from: String): List<Item> {
        val out = LinkedHashMap<String, Item>()
        GymDatabase.get(c).openHelper.readableDatabase.query(
            "SELECT date, kg, timestamp FROM body_weights WHERE date >= ? AND kg > 0",
            arrayOf<Any?>(from)
        ).use { cur ->
            while (cur.moveToNext()) {
                val date = cur.getString(0)
                val kg = minOf(cur.getDouble(1), 999.0)
                val at = try {
                    val t = Instant.ofEpochMilli(cur.getLong(2))
                    if (t.atZone(ZoneId.systemDefault()).toLocalDate().toString() == date) t
                    else LocalDate.parse(date).atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant()
                } catch (_: Exception) { continue }
                // One weight a day in Forge, so the day names it
                val id = "forge-weight-$date"
                out[id] = Item("weight", id, date, hash(date, kg, at.toEpochMilli())) { version ->
                    WeightRecord(
                        time = at,
                        zoneOffset = zone(at),
                        metadata = Metadata.manualEntry(clientRecordId = id, clientRecordVersion = version),
                        weight = Mass.kilograms(kg)
                    )
                }
            }
        }
        return out.values.toList()
    }
}
