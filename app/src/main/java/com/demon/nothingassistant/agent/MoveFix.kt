package com.demon.nothingassistant.agent

/**
 * Smaller models write moves in many shapes: "scroll_down", "scroll up", tap {text:"Search"}, {"direction":"down"}.
 * Read what was meant instead of throwing the turn away.
 */
object MoveFix {
    class Fixed(val action: String, val args: Map<String, String>)

    private val pair = Regex("[\"']?(\\w+)[\"']?\\s*:\\s*\\[?\\s*[\"']?([^\"',}\\]]+)")
    private val alias = mapOf(
        "press" to "tap", "click" to "tap", "touch" to "tap", "select" to "tap", "tap_element" to "tap",
        "long_tap" to "long_press", "longpress" to "long_press",
        "input" to "type", "input_text" to "type", "enter_text" to "type", "type_text" to "type",
        "open" to "open_app", "launch" to "open_app", "launch_app" to "open_app",
        "swipe_up" to "scroll_down", "swipe_down" to "scroll_up",
        "find" to "scroll_to_find", "search_settings" to "settings_search"
    )

    fun read(action: String, has: (String) -> Boolean): Fixed {
        val args = LinkedHashMap<String, String>()
        var a = action.trim()
        val brace = a.indexOf('{')
        if (brace >= 0) {
            for (m in pair.findAll(a.substring(brace))) args[m.groupValues[1]] = m.groupValues[2].trim()
            a = a.substring(0, brace)
        }
        a = a.trim().trim('"', '\'').lowercase().replace(Regex("[\\s-]+"), "_")
        a = alias[a] ?: a
        fun given(k: String) = k in args || has(k)
        Regex("^scroll_?(up|down|left|right)$").find(a)?.let { args["direction"] = it.groupValues[1]; a = "scroll" }
        if (a == "back" || a == "home" || a == "recents" || a == "go_back" || a == "go_home") { args["name"] = a.removePrefix("go_"); a = "system" }
        if (a.isEmpty()) a = when {
            given("direction") -> "scroll"
            given("id") || given("x") -> "tap"
            given("text") -> "tap"
            else -> ""
        }
        return Fixed(a, args)
    }
}
