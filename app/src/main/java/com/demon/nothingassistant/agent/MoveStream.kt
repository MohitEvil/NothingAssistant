package com.demon.nothingassistant.agent

/**
 * Picks each finished move out of a reply that is still being written, so the first tap can happen while the
 * rest of the answer is on its way. Only objects inside the top-level "steps" list are handed out early.
 */
class MoveStream {
    private var taken = 0

    /** [sofar] is everything received up to now. Returns the moves that were completed since the last call, as JSON text. */
    fun take(sofar: String): List<String> {
        val all = scan(sofar)
        if (all.size <= taken) return emptyList()
        val fresh = all.subList(taken, all.size).toList()
        taken = all.size
        return fresh
    }

    private fun scan(sofar: String): List<String> {
        // A model that thinks out loud first: nothing inside that counts.
        var text = sofar
        if (text.contains("<think>")) {
            val end = text.lastIndexOf("</think>")
            if (end < 0) return emptyList()
            text = text.substring(end + 8)
        }
        val start = text.indexOf('{')
        if (start < 0) return emptyList()
        val out = ArrayList<String>()
        val open = ArrayList<Char>()
        var inString = false
        var escaped = false
        var stringFrom = 0
        var lastString = ""
        var key = ""
        var inSteps = false
        var objectFrom = -1
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') { inString = false; lastString = text.substring(stringFrom, i) }
                continue
            }
            when (c) {
                '"' -> { inString = true; stringFrom = i + 1 }
                ':' -> if (open.size == 1) key = lastString
                '{', '[' -> {
                    if (c == '[' && open.size == 1 && key == "steps") inSteps = true
                    open.add(c)
                    if (c == '{' && inSteps && open.size == 3) objectFrom = i
                }
                '}', ']' -> {
                    if (open.isEmpty()) return out
                    if (c == '}' && inSteps && open.size == 3 && objectFrom >= 0) {
                        out.add(text.substring(objectFrom, i + 1))
                        objectFrom = -1
                    }
                    open.removeAt(open.size - 1)
                    if (inSteps && open.size == 1) return out
                    if (open.isEmpty()) return out
                }
            }
        }
        return out
    }
}
