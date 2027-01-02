package com.demon.nothingassistant.action

/** Reads what a weather app is showing from the words on its screen, top to bottom. */
object WeatherScreen {
    private val I = RegexOption.IGNORE_CASE
    // Descriptions spell the sign out: "18 degrees Celsius".
    private val alone = Regex("^(-?\\d{1,2})\\s*(?:°\\s*[CF]?|degrees?(?: celsius| fahrenheit)?)$", I)
    private val any = Regex("(-?\\d{1,2})\\s*(?:°|degrees?\\b)", I)
    private val sky = Regex("\\b(clear|sunny|partly|mostly|cloudy|clouds|overcast|rain|rainy|showers?|drizzle|thunder\\w*|storms?|snow|fog|foggy|mist|misty|haze|hazy|smoke|dust|windy|breezy|fair)\\b", I)
    private val highLow = Regex("(?:H|High|Max)[: ]*(-?\\d{1,2})°.{0,10}?(?:L|Low|Min)[: ]*(-?\\d{1,2})°", I)
    private val arrows = Regex("↑\\s*(-?\\d{1,2})°.{0,6}↓\\s*(-?\\d{1,2})°")

    private fun now(lines: List<String>): String? {
        for ((i, l) in lines.withIndex()) {
            alone.find(l.trim())?.let { return it.groupValues[1] }
            // Big numbers are sometimes drawn apart from their degree sign.
            if (Regex("^-?\\d{1,2}$").matches(l.trim()) && lines.getOrNull(i + 1)?.trim()?.startsWith("°") == true) return l.trim()
        }
        return lines.firstNotNullOfOrNull { any.find(it)?.groupValues?.get(1) }
    }

    /** One spoken sentence or two, or null when there is no temperature to be seen. */
    fun say(lines: List<String>): String? {
        val temp = now(lines) ?: return null
        val condition = lines.firstOrNull { it.length <= 40 && sky.containsMatchIn(it) && !any.containsMatchIn(it) }?.trim()?.lowercase()
        val feels = lines.indexOfFirst { it.contains("feels", true) }.let { i ->
            if (i < 0) null else any.find(lines[i])?.groupValues?.get(1) ?: lines.getOrNull(i + 1)?.let { any.find(it)?.groupValues?.get(1) }
        }
        val range = lines.firstNotNullOfOrNull { highLow.find(it) ?: arrows.find(it) }
        return buildString {
            append("Your weather app shows $temp°")
            if (condition != null) append(", $condition")
            append('.')
            if (feels != null) append(" Feels like $feels°.")
            if (range != null) append(" High ${range.groupValues[1]}°, low ${range.groupValues[2]}°.")
        }
    }
}
