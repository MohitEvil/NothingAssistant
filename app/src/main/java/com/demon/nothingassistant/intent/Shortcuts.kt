package com.demon.nothingassistant.intent

/** "When I say good night, turn off wifi and set an alarm for 7": the person's own short names for things. */
object Shortcuts {
    sealed class Ask {
        class Save(val name: String, val command: String) : Ask()
        class Delete(val name: String) : Ask()
        object Show : Ask()
    }

    private val I = RegexOption.IGNORE_CASE
    private const val VERBS = "(?:open|turn|switch|set|call|play|send|message|start|enable|disable|show|read|take|mute|unmute|book|order|increase|decrease|lower|raise|put|go|make|launch|navigate|search|remind)"
    private val whenSay = Regex("^(?:from now on[, ]+)?when(?:ever)? i say\\s+(.+?)(?:\\s*[,:]\\s*(?:then\\s+|you should\\s+|just\\s+)?|\\s+then\\s+|\\s+(?=$VERBS\\b))(.{3,})$", I)
    private val create = Regex("^(?:create|make|add|save)\\s+(?:a\\s+|an\\s+)?(?:new\\s+)?(?:routine|shortcut)\\s+(?:called\\s+|named\\s+|for\\s+)?(.+?)(?:\\s*[,:]\\s*|\\s+to\\s+|\\s+that\\s+(?:will\\s+)?)(.{3,})$", I)
    private val jab = Regex("^jab (?:main|mai|mein) (.+?) (?:bolu|bolun|boloon|kahu|kahun|kahoon)(?:\\s*[,:]\\s*|\\s+toh?\\s+|\\s+)(.{3,})$", I)
    private val delete = Regex("^(?:delete|remove|forget)\\s+(?:the |my )?(?:routine|shortcut)\\s+(.+)$", I)
    private val show = Regex("^(?:show|list|what are)(?: me)?(?: all)?(?: of)?(?: my| the)? (?:routines|shortcuts)$", I)
    private val run = Regex("^(?:run|start|do|activate) (?:my |the )?(.+?)(?: (?:routine|shortcut))?$")

    fun name(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun parse(raw: String): Ask? {
        val t = raw.trim().trimEnd('.', '!', '?')
        (whenSay.find(t) ?: create.find(t) ?: jab.find(t))?.let {
            val called = name(it.groupValues[1])
            val command = it.groupValues[2].trim()
            if (called.length in 2..40 && command.length >= 3) return Ask.Save(called, command)
        }
        delete.find(t)?.let { return Ask.Delete(name(it.groupValues[1])) }
        if (show.matches(t)) return Ask.Show
        return null
    }

    /** The command behind [raw] when it names one of the [saved] shortcuts. */
    fun match(raw: String, saved: Map<String, String>): String? {
        if (saved.isEmpty()) return null
        val said = name(raw)
        saved[said]?.let { return it }
        return run.find(said)?.let { saved[it.groupValues[1]] }
    }
}
