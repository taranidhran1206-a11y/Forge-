package com.forge.app.focus

import android.content.Context
import kotlin.random.Random

/**
 * What a time nudge says. It changes every time, so it doesn't turn into wallpaper:
 * a headline (the pill's and the stop screen's big line) and a word from Hercules, which
 * leans on your own goals when you've written some down in Nudge settings.
 * The same line never comes twice in a row.
 */
object NudgeWords {

    private const val PREFS = "forge_nudge_words"

    /** Short enough for the pill. {app} is the app's name. */
    private val headlines = listOf(
        "{app} is taking over",
        "Still where you wanna be?",
        "Is this the plan?",
        "Scroll or build?",
        "Where were you going?",
        "Is {app} worth it right now?",
        "This isn't the work",
        "Time check",
        "Still scrolling?",
        "You came here for what?"
    )

    private val lines = listOf(
        "The feed will still be here later. Today won't.",
        "Nobody remembers the reels. They remember what you built.",
        "Every scroll is a rep you didn't do.",
        "Close it while it's still your idea.",
        "Discipline is choosing what you want most over what you want now.",
        "You're not tired. You're bored. Go do something hard.",
        "Win the next hour. That's all.",
        "Small wins, stacked. This isn't one of them.",
        "Your labors don't do themselves.",
        "Ten minutes of work beats an hour of this.",
        "The version of you that you want doesn't live in here.",
        "Get up. Drink water. Start the next thing."
    )

    /** {goal} is one of your goals, {app} the app. Quoted or up front, so any wording of a goal reads right. */
    private val goalLines = listOf(
        "{goal}. Is this getting you there?",
        "{goal}. Remember why you started.",
        "{goal}. It's built in hours like this one.",
        "{goal}. This scroll isn't part of the plan.",
        "You wrote down \"{goal}\". Act like it.",
        "\"{goal}\" won't happen in {app}.",
        "Would the person who gets \"{goal}\" still be scrolling?",
        "Every hour in here is an hour away from \"{goal}\"."
    )

    fun headline(context: Context, app: String): String =
        pick(context, "headline", headlines).replace("{app}", app)

    /**
     * Hercules' line. Your goals come up about half the time when you have some.
     * Deep into one sitting (the third nudge and on), he's blunter about the time.
     */
    fun line(context: Context, app: String, streakSeconds: Int, nudgesInStreak: Int): String {
        val goals = Distraction.goals(context)
        if (nudgesInStreak >= 3 && Random.nextInt(3) == 0) {
            return "$app has had ${Distraction.minutesText(streakSeconds)} straight. Close it."
        }
        if (goals.isNotEmpty() && Random.nextBoolean()) {
            val goal = goals[Random.nextInt(goals.size)]
            return pick(context, "goal_line", goalLines).replace("{goal}", goal).replace("{app}", app)
        }
        return pick(context, "line", lines).replace("{app}", app)
    }

    /** A random entry, never the one picked last time for this slot. */
    private fun pick(context: Context, slot: String, from: List<String>): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getInt(slot, -1)
        var i = Random.nextInt(from.size)
        if (i == last && from.size > 1) i = (i + 1 + Random.nextInt(from.size - 1)) % from.size
        prefs.edit().putInt(slot, i).apply()
        return from[i]
    }
}
