package com.demon.nothingassistant.agent

/** One replayable move of a job that worked. [want] is the wanted switch state ("on" / "off") or the field typed into. */
class RouteStep(val act: String, val arg: String, val want: String = "")

/** Which jobs are safe to repeat later without asking the AI. */
object RouteRules {
    private val I = RegexOption.IGNORE_CASE
    private val question = Regex("^(?:what|who|when|where|how|why|which|is|are|does|do|can|could|check|tell|find out|read|compare)\\b|\\?", I)
    private val sensitive = Regex("\\b(send|message|msg|text|reply|email|mail|post|share|tweet|comment|forward|delete|remove|uninstall|erase|reset|clear|pay|order|buy|book|call|dial|transfer)\\b", I)
    private val toggling = Regex("\\b(?:turn|switch) (?:on|off)\\b|\\b(?:turn|switch) .+ (?:on|off)$|\\b(?:enable|disable|toggle)\\b", I)
    private val moves = setOf("tap", "long_press", "type", "submit", "open_app", "open_settings", "settings_search", "open_uri", "scroll", "scroll_to_find", "system", "wait_for")

    private val starts = setOf("open_app", "open_settings", "settings_search", "open_uri")

    fun keep(goal: String, steps: List<RouteStep>): Boolean {
        val g = goal.trim()
        if (steps.isEmpty() || steps.size > 25) return false
        // It must begin by going somewhere, so it works from wherever the phone happens to be.
        if (steps.first().act !in starts) return false
        if (question.containsMatchIn(g) || sensitive.containsMatchIn(g)) return false
        // Replaying a blind tap on a switch could flip it the wrong way, so the wanted state must be known.
        if (toggling.containsMatchIn(g) && steps.none { it.want == "on" || it.want == "off" }) return false
        return steps.all { s ->
            s.act in moves && s.arg.isNotBlank() &&
                (s.act != "tap" && s.act != "long_press" || s.arg.length <= 90) &&
                // Only words the user said may be typed again: never something read off a screen.
                (s.act != "type" || g.contains(s.arg, ignoreCase = true))
        }
    }
}
