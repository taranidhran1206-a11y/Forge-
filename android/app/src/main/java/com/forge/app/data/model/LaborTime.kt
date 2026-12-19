package com.forge.app.data.model

/**
 * When in the day a labor belongs: Morning, Afternoon, Evening or Anytime. Today groups labors by it.
 * The web app follows the same rules (web/js/logic.js).
 */
object LaborTime {

    const val MORNING = "MORNING"
    const val AFTERNOON = "AFTERNOON"
    const val EVENING = "EVENING"
    const val ANYTIME = "ANYTIME"

    /** In the order Today shows them. */
    val ALL = listOf(MORNING, AFTERNOON, EVENING, ANYTIME)

    fun title(part: String) = when (part) {
        MORNING -> "Morning"
        AFTERNOON -> "Afternoon"
        EVENING -> "Evening"
        else -> "Anytime"
    }

    /** The clock time a labor gets when only its part of the day is chosen. */
    fun defaultTime(part: String) = when (part) {
        MORNING -> "08:00"
        AFTERNOON -> "13:00"
        EVENING -> "19:00"
        else -> ""
    }

    private val MORNING_WORDS = listOf("morning", "breakfast", "wake", "sunrise", "brief")
    private val AFTERNOON_WORDS = listOf("afternoon", "lunch")
    private val EVENING_WORDS = listOf("evening", "night", "dinner", "sleep", "bed", "wind down", "reflect", "journal")

    /** The part of the day a labor's name gives away ("Morning prep", "Night walk"), or null. */
    fun fromName(name: String): String? {
        val n = name.lowercase()
        return when {
            MORNING_WORDS.any { n.contains(it) } -> MORNING
            EVENING_WORDS.any { n.contains(it) } -> EVENING
            AFTERNOON_WORDS.any { n.contains(it) } -> AFTERNOON
            else -> null
        }
    }

    /** The part of the day it is at [hour]. */
    fun forHour(hour: Int) = when (hour) {
        in 4..11 -> MORNING
        in 12..16 -> AFTERNOON
        else -> EVENING
    }

    /** What the Add labor dialog starts on: the name's hint if it has one, else the part of the day it is now. */
    fun guess(name: String, hour: Int) = fromName(name) ?: forHour(hour)

    /**
     * Before 2.5 every labor added in the app was filed under Afternoon at 12:00, whatever it was. Those whose
     * name says otherwise ("Morning prep") are moved once; everything else is left as it is.
     */
    fun misfiled(labor: Labor): String? {
        if (labor.timeOfDay != AFTERNOON || labor.time != "12:00") return null
        val part = fromName(labor.name) ?: return null
        return if (part == AFTERNOON) null else part
    }
}
