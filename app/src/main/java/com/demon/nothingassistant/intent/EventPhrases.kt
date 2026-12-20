package com.demon.nothingassistant.intent

import com.demon.nothingassistant.auto.Macro
import com.demon.nothingassistant.auto.MacroScheduler
import java.util.Calendar

/** "Schedule a meeting with Rahul tomorrow at 4 pm", "add a reminder to call mom on Friday at 9": a calendar event or a timed reminder. */
object EventPhrases {
    private val I = RegexOption.IGNORE_CASE

    private fun titleOf(kind: String, raw: String): String {
        var t = raw.trim().trim(',', '.', ' ')
        t = t.replace(Regex("^(?:to|about|that|for)\\s+", I), "")
        if (t.isEmpty()) return ""
        t = t.replaceFirstChar { it.uppercase() }
        // "with Rahul" alone reads better as "Meeting with Rahul".
        if (Regex("^with\\b", I).containsMatchIn(t) && kind != "reminder") t = kind.replaceFirstChar { it.uppercase() } + " " + t.replaceFirstChar { it.lowercase() }
        return t
    }

    fun build(kind: String, rest: String): Command {
        val cleaned = rest.trim().trimEnd('.', '!', '?')
        // The same date and time grammar the scheduled tasks use ("tomorrow", "next Friday", "on 5 March", "in 2 hours", "at 4 pm").
        val parsed = (MacroPhrases.parse("do $cleaned") as? Command.AddMacro)?.macro
        if (parsed == null) return Command.AddEvent(titleOf(kind, cleaned))
        val at = if (parsed.onceAt > 0) parsed.onceAt else MacroScheduler.next(parsed)
        val title = titleOf(kind, parsed.text.removePrefix("do ").trim())
        if (kind == "reminder" && title.isNotEmpty()) {
            val c = Calendar.getInstance().apply { timeInMillis = at }
            return Command.AddMacro(Macro(parsed.id, "say Reminder: " + title.replaceFirstChar { it.lowercase() }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), emptySet(), at))
        }
        return Command.AddEvent(title, at)
    }
}
