package com.demon.nothingassistant.intent

/** "Make a shopping list with milk, eggs and bread", "add rice to my shopping list", "tick off milk", "what's left on my to-do list". */
object ChecklistPhrases {
    private val I = RegexOption.IGNORE_CASE
    private const val LIST = "(?:check ?list|to-?do list|to do list|todo list|task list|shopping list|grocery list|groceries list|list)"

    /** Splits "milk, eggs and bread" into items. */
    fun items(raw: String): List<String> =
        raw.trim().trimEnd('.', '!', '?')
            .split(Regex("\\s*(?:,|;|\\band\\b|\\balso\\b|\\bplus\\b|\\bthen\\b)\\s*", I))
            .map { it.trim().trim('.', ' ') }
            .map { it.replace(Regex("^(?:the|some|a|an|my)\\s+", I), "").trim() }
            .filter { it.isNotEmpty() }

    /** "shopping list" -> "shopping"; "to-do list" -> "to-do". */
    private fun nameOf(whole: String?, pre: String?): String {
        val w = (whole ?: pre ?: "").trim()
        return w.replace(Regex("^(?:my|the|our|a|an)\\s+", I), "").replace(Regex("\\s+$"), "")
    }

    /** The word before "list" when the list keyword itself carries the name ("shopping list", "grocery list"). */
    private fun implied(kw: String): String {
        val k = kw.lowercase()
        return when {
            k.startsWith("shopping") -> "shopping"
            k.startsWith("grocer") -> "groceries"
            k.startsWith("to") -> "to-do"
            k.startsWith("task") -> "to-do"
            else -> ""
        }
    }

    fun parse(raw: String): Command? {
        val s = raw.trim().trimEnd('.', '!', '?').replace("’", "'").replace(Regex("\\s+"), " ")
        if (s.length < 6 || !Regex("\\b(?:check ?lists?|lists?|to-?do|todo)\\b|^(?:tick|check|cross|strike) off\\b", I).containsMatchIn(s)) return null
        val kwRe = "(check ?list|to-?do list|to do list|todo list|task list|shopping list|grocery list|groceries list|list)"

        // Show all lists.
        if (Regex("^(?:show|read|list|what are|open)\\s+(?:me\\s+)?(?:all\\s+)?(?:of\\s+)?(?:my|the)?\\s*(?:check ?lists|lists)$", I).matches(s)) return Command.Checklist("LISTS")

        // What is left / what is on a list.
        Regex("^what(?:'s| is)\\s+(left\\s+)?(?:on|in)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe$", I).find(s)?.let { m ->
            val name = nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3]))
            return Command.Checklist(if (m.groupValues[1].isNotBlank()) "LEFT" else "READ", name.ifBlank { implied(m.groupValues[3]) })
        }
        Regex("^(?:what do i still have to do|what(?:'s| is) left to do|what(?:'s| is) still left)(?:\\s+on\\s+(?:my|the)?\\s*(?:(.+?)\\s+)?$kwRe)?$", I).find(s)?.let { m ->
            if (m.groupValues[2].isNotBlank()) return Command.Checklist("LEFT", nameOf(m.groupValues[1].ifBlank { null }, implied(m.groupValues[2])))
        }
        Regex("^(?:show|read|display|check|tell me|give me)\\s+(?:me\\s+)?(?:out\\s+)?(?:what(?:'s| is) on\\s+)?(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe(?:\\s+(?:aloud|out loud|items))?$", I).find(s)?.let { m ->
            return Command.Checklist("READ", nameOf(m.groupValues[1].ifBlank { null }, implied(m.groupValues[2])))
        }

        // Make a list.
        Regex("^(?:make|create|start|set up|build|new)\\s+(?:me\\s+)?(?:a|an|my|the)?\\s*(?:new\\s+)?(?:(.+?)\\s+)?$kwRe(?:\\s+(?:called|named|for|of)\\s+(.+?))?(?:\\s*(?:with|including|containing|:)\\s+(.+))?$", I).find(s)?.let { m ->
            val name = nameOf(m.groupValues[3].ifBlank { null }, m.groupValues[1].ifBlank { null }).ifBlank { implied(m.groupValues[2]) }
            return Command.Checklist("CREATE", name, items(m.groupValues[4]))
        }

        // Add things.
        Regex("^(?:add|put|include|append|write down|note down)\\s+(.+?)\\s+(?:to|on|in|into)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe$", I).find(s)?.let { m ->
            val its = items(m.groupValues[1])
            if (its.isNotEmpty()) return Command.Checklist("ADD", nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3])), its)
        }

        // Tick off. "tick off / check off / cross off" works without naming a list; "mark … done" needs the list word.
        Regex("^(?:tick off|check off|cross off|strike off|tick|cross out)\\s+(.+?)(?:\\s+(?:as\\s+)?(?:done|complete|completed|finished))?(?:\\s+(?:on|from|in|off)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe)?$", I).find(s)?.let { m ->
            return Command.Checklist("TICK", nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3])), items(m.groupValues[1]))
        }
        Regex("^(?:mark|set|complete|finish)\\s+(.+?)\\s+(?:as\\s+)?(?:done|complete|completed|finished|ticked|checked)\\s+(?:on|from|in)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe$", I).find(s)?.let { m ->
            return Command.Checklist("TICK", nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3])), items(m.groupValues[1]))
        }
        Regex("^(?:untick|uncheck|un-?cross|mark)\\s+(.+?)\\s+(?:as\\s+)?(?:not done|undone|incomplete|unchecked|unticked)(?:\\s+(?:on|from|in)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe)?$", I).find(s)?.let { m ->
            return Command.Checklist("UNTICK", nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3])), items(m.groupValues[1]))
        }

        // Remove one thing / clear the done ones / delete the whole list.
        Regex("^(?:remove|delete|take|cross|scratch)\\s+(.+?)\\s+(?:from|off|off of|out of)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe$", I).find(s)?.let { m ->
            return Command.Checklist("REMOVE", nameOf(m.groupValues[2].ifBlank { null }, implied(m.groupValues[3])), items(m.groupValues[1]))
        }
        Regex("^(?:clear|remove|delete)\\s+(?:all\\s+)?(?:the\\s+)?(?:done|completed|finished|ticked|checked)(?:\\s+(?:items|tasks|ones))?(?:\\s+(?:from|on|in|off)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe)?$", I).find(s)?.let { m ->
            return Command.Checklist("CLEAR_DONE", nameOf(m.groupValues[1].ifBlank { null }, implied(m.groupValues[2])))
        }
        Regex("^(?:delete|remove|erase|scrap|get rid of)\\s+(?:my|the|our)?\\s*(?:(.+?)\\s+)?$kwRe$", I).find(s)?.let { m ->
            return Command.Checklist("DELETE", nameOf(m.groupValues[1].ifBlank { null }, implied(m.groupValues[2])))
        }
        return null
    }
}
