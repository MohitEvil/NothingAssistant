package com.demon.nothingassistant.agent

/**
 * What a running job knows: the plan, facts picked up on the way, what was done and where it has been.
 * It keeps a long job on track after dozens of steps, and notices when it is going round in circles.
 */
class TaskMemory {
    private class Done(val n: Int, val action: String, val note: String, val ok: Boolean)

    private val done = ArrayList<Done>()
    private val plan = ArrayList<String>()
    private val notes = ArrayList<String>()
    private val extra = ArrayList<String>()
    private var collected = ""

    /** Screens in the order they were seen, without immediate repeats. */
    private val visited = ArrayList<Int>()
    private val firstSeen = HashMap<Int, Int>()

    /** "screen|move" -> [times tried, times it changed nothing]. */
    private val tries = HashMap<String, IntArray>()

    var refusals = 0
        private set
    var count = 0
        private set

    fun setPlan(items: List<String>) {
        val clean = items.map { it.trim().take(90) }.filter { it.isNotEmpty() }.take(12)
        if (clean.isEmpty()) return
        plan.clear(); plan.addAll(clean)
    }

    /** "2/5" while there is a plan with more than one part, else null. */
    fun planPosition(): String? {
        if (plan.size < 2) return null
        val finished = plan.count { isTicked(it) }
        return "${minOf(finished + 1, plan.size)}/${plan.size}"
    }

    private fun isTicked(item: String) = item.startsWith("[x]", ignoreCase = true) || item.startsWith("✓")

    fun note(s: String) {
        val t = s.trim().take(300)
        if (t.isEmpty() || t in notes) return
        notes.add(t)
        while (notes.size > 20 || notes.sumOf { it.length } > 2000) notes.removeAt(0)
    }

    fun collect(text: String) { collected = text.take(3000) }

    fun addInstruction(s: String) {
        val t = s.trim().take(300)
        if (t.isNotEmpty()) extra.add(t)
    }

    fun instructions(): List<String> = extra

    fun record(action: String, result: String, ok: Boolean) {
        count++
        done.add(Done(count, action.take(70), result.take(160), ok))
    }

    /** False when this exact move on this exact screen has already been tried enough without getting anywhere. */
    fun mayTry(screen: Int, move: String): Boolean {
        val t = tries["$screen|$move"] ?: return true
        val allowed = t[1] < 2 && t[0] < 3
        if (!allowed) refusals++
        return allowed
    }

    fun tried(screen: Int, move: String, changed: Boolean) {
        val t = tries.getOrPut("$screen|$move") { IntArray(2) }
        t[0]++
        if (!changed) t[1]++
    }

    /** Records the screen now in front; returns a warning for the AI when the job is looping or stalling. */
    fun see(screen: Int): String? {
        val cameBack = visited.lastOrNull() != screen && screen in visited
        if (visited.lastOrNull() != screen) {
            visited.add(screen)
            if (visited.size > 40) visited.removeAt(0)
        }
        val firstAt = firstSeen.getOrPut(screen) { count }
        val n = visited.size
        if (cameBack && n >= 4 && visited[n - 1] == visited[n - 3] && visited[n - 2] == visited[n - 4])
            return "You are going back and forth between two screens. Stop and take a different route (search, a direct link, another menu)."
        if (cameBack && n >= 12 && visited.takeLast(10).toSet().size <= 3)
            return "Very little progress lately. Rethink the approach."
        if (cameBack) {
            val did = done.firstOrNull { it.n == firstAt + 1 }?.action
            return "You have been on this screen before" + (did?.let { "; last time you did: $it" } ?: "") + "."
        }
        return null
    }

    fun history(): String {
        if (done.isEmpty()) return "(nothing yet)"
        val older = done.dropLast(8)
        return buildString {
            if (older.size > 24) append('(').append(older.size - 24).append(" earlier steps not shown)\n")
            older.takeLast(24).forEach { append(it.n).append(". ").append(it.action).append(if (it.ok) "" else " (failed)").append('\n') }
            done.takeLast(8).forEach { append(it.n).append(". ").append(it.action).append(" -> ").append(it.note).append('\n') }
        }.trimEnd()
    }

    /** The last few moves in words, for telling the user how far it got. */
    fun recent(k: Int = 3): List<String> = done.filter { it.ok }.takeLast(k).map { it.action }

    fun block(goal: String): String = buildString {
        append("GOAL: ").append(goal).append('\n')
        if (extra.isNotEmpty()) append("ALSO (added by the user while you were working; follow these too): ").append(extra.joinToString("; ")).append('\n')
        if (plan.isNotEmpty()) append("PLAN:\n").append(plan.joinToString("\n") { "- $it" }).append('\n')
        if (notes.isNotEmpty()) append("NOTES:\n").append(notes.joinToString("\n") { "- $it" }).append('\n')
        if (collected.isNotEmpty()) append("COLLECTED FROM THE LIST:\n").append(collected).append('\n')
        append("HISTORY:\n").append(history())
    }
}
