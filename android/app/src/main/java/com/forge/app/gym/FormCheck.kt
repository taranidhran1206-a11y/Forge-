package com.forge.app.gym

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Form check: Tarani's Rep grader (taranidhran1206-a11y.github.io/rep-grader) running inside Forge.
 * It grades a set from a video; "Save to Forge" hands back the score and the top fixes, and Forge keeps them
 * as a "Form check …" line in that exercise's note.
 */
object FormCheck {

    const val SITE_HOST = "taranidhran1206-a11y.github.io"
    private const val PAGE = "https://$SITE_HOST/rep-grader/"

    /** Rep grader's eight lifts, how Forge's exercise names are matched to them, and the name used when nothing matches. */
    private data class Kind(val key: String, val match: Regex, val skip: Regex?, val fallback: String)

    private val KINDS = listOf(
        // Order matters: bench and push-ups before "press", pull-ups before rows
        Kind("bench", Regex("bench press|floor press"), null, "Barbell Bench Press - Medium Grip"),
        Kind("pushup", Regex("push-?\\s?ups?\\b|pushups?"), null, "Pushups"),
        Kind("pullup", Regex("pull-?\\s?ups?\\b|pullups?|chin-?\\s?ups?"), Regex("assisted|band"), "Pullups"),
        Kind("deadlift", Regex("deadlift"), null, "Barbell Deadlift"),
        Kind("squat", Regex("squat"), Regex("jump|sissy|pistol|hack|machine|smith|leg press"), "Barbell Squat"),
        Kind("press", Regex("military press|overhead press|shoulder press|push press"), Regex("machine|seated|band"), "Standing Military Press"),
        Kind("curl", Regex("curl"), Regex("leg|hamstring|wrist|nordic|lying|cable|machine|preacher|concentration"), "Barbell Curl"),
        Kind("row", Regex("\\brows?\\b"), Regex("upright|machine|cable|seated|inverted"), "Bent Over Barbell Row"),
    )

    /** Rep grader's lift for a Forge exercise, or null when it can't grade that one. */
    fun keyFor(exercise: String): String? {
        val n = exercise.lowercase(Locale.ROOT)
        return KINDS.firstOrNull { k -> k.match.containsMatchIn(n) && k.skip?.containsMatchIn(n) != true }?.key
    }

    fun url(key: String?): String = PAGE + "?embed=forge" + (key?.let { "&ex=$it" } ?: "")

    /** What Rep grader's Save to Forge sends. */
    data class Result(val key: String, val name: String, val reps: Int, val score: Int, val grade: String, val fixes: List<String>)

    fun parse(json: String): Result? = try {
        val o = JSONObject(json)
        if (o.optString("type") != "repgrader:result") null
        else {
            val fx = o.optJSONArray("fixes")
            Result(
                key = o.optString("ex"),
                name = o.optString("name"),
                reps = o.optInt("reps"),
                score = o.optInt("score"),
                grade = o.optString("grade"),
                fixes = (0 until (fx?.length() ?: 0)).mapNotNull { fx?.optJSONObject(it)?.optString("label")?.ifBlank { null } }
            ).takeIf { it.key.isNotBlank() && it.reps > 0 }
        }
    } catch (_: Exception) {
        null
    }

    /** "Form check 20 Dec · 8 reps · 82/100 B · fix: Knees cave in" */
    fun noteLine(r: Result, day: LocalDate): String {
        val date = day.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
        val grade = r.grade.trim().let { if (it.isEmpty()) "" else " $it" }
        val tail = r.fixes.firstOrNull()?.let { "fix: $it" } ?: "clean set"
        return "Form check $date · ${r.reps} rep${if (r.reps == 1) "" else "s"} · ${r.score}/100$grade · $tail"
    }

    /** The note with its form check line swapped for [line], or [line] added on its own line; the rest is kept. */
    fun merge(existing: String?, line: String): String {
        val kept = existing.orEmpty().lines().filter { it.isNotBlank() && !it.trimStart().startsWith("Form check") }
        return (kept + line).joinToString("\n")
    }

    /**
     * Saves [r] on [exercise] (or, without one, the last exercise trained that Rep grader's lift matches, else its
     * plain name). In a running workout it goes on that session's note; otherwise on the pinned note, so it shows
     * next time you do the lift. Returns what to tell the user.
     */
    suspend fun save(c: Context, r: Result, exercise: String?, workoutId: Long?): String {
        val dao = GymDatabase.get(c).gymDao()
        val name = exercise?.takeIf { keyFor(it) == r.key } ?: recentMatch(c, r.key) ?: KINDS.first { it.key == r.key }.fallback
        val running = workoutId?.let { dao.workout(it) }?.takeIf { it.endedAt == null } ?: dao.activeWorkoutNow()
        val line = noteLine(r, LocalDate.now())
        if (running != null) {
            val note = dao.sessionNote(name, running.id)
            if (note != null) dao.updateNote(note.copy(text = merge(note.text, line), updatedAt = System.currentTimeMillis()))
            else dao.insertNote(ExerciseNote(exercise = name, workoutId = running.id, text = line))
            return "Saved to $name in this workout"
        }
        val pinned = dao.pinnedNote(name)
        if (pinned != null) dao.updateNote(pinned.copy(text = merge(pinned.text, line), updatedAt = System.currentTimeMillis()))
        else dao.insertNote(ExerciseNote(exercise = name, workoutId = null, text = line))
        return "Saved to $name's notes"
    }

    private suspend fun recentMatch(c: Context, key: String): String? =
        GymDatabase.get(c).gymDao().recentExerciseNames(400).firstOrNull { keyFor(it) == key }
}
