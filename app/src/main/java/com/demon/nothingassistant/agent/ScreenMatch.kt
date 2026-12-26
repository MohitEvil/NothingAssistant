package com.demon.nothingassistant.agent

/** Finding the right element by its words, and finding it again after the screen has moved. */
object ScreenMatch {
    class Key(val kind: String, val label: String, val viewId: String, val x: Int, val y: Int)

    fun norm(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()

    /** How well an element's label answers to [query], 0..100. A row's label may hold several parts joined by " · ". */
    fun score(query: String, label: String): Int {
        val q = norm(query)
        val whole = norm(label)
        if (q.isEmpty() || whole.isEmpty()) return 0
        if (whole == q) return 100
        val parts = label.split(" · ").map { norm(it) }
        if (parts.any { it == q }) return 95
        if (q.replace(" ", "") == whole.replace(" ", "")) return 90
        if (parts.first().startsWith("$q ")) return 85
        if (" $whole ".contains(" $q ")) return 75
        val words = q.split(' ')
        if (words.size >= 2 && whole.split(' ').toSet().containsAll(words)) return 70
        if (q.length >= 4 && whole.contains(q)) return 65
        return 0
    }

    /** Index of the element that best answers to [query] (pressable ones win ties), or null when nothing is close. */
    fun find(query: String, keys: List<Key>): Int? {
        var best = -1
        var bestRank = 0
        for ((i, k) in keys.withIndex()) {
            val s = score(query, k.label)
            if (s < 60) continue
            val rank = s * 1000 + (if (k.kind != "text" && k.kind != "drawn") 500 else 0) - minOf(k.label.length, 400)
            if (rank > bestRank) { best = i; bestRank = rank }
        }
        return best.takeIf { it >= 0 }
    }

    /** The same element on a newer look at the screen: same kind and words, nearest to where it was. */
    fun relocate(old: Key, fresh: List<Key>): Int? {
        val same = fresh.indices.filter { i ->
            val f = fresh[i]
            f.kind == old.kind && f.label == old.label &&
                (old.label.isNotEmpty() || (old.viewId.isNotEmpty() && f.viewId == old.viewId && Math.abs(f.y - old.y) < 90))
        }
        return same.minByOrNull { Math.abs(fresh[it].x - old.x) + Math.abs(fresh[it].y - old.y) }
    }

    private val ticking = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b|\\b\\d{1,3}\\s?%|\\b\\d+\\s?(?:s|sec|secs|seconds?|min|mins|minutes?|hours?) (?:ago|left)\\b", RegexOption.IGNORE_CASE)

    /** Identity of a screen that ignores clocks, percentages and countdowns, which change by themselves. */
    fun fingerprint(pkg: String, title: String, parts: List<String>): Int {
        var h = pkg.hashCode() * 31 + ticking.replace(title, "#").hashCode()
        for (p in parts) h = h * 31 + ticking.replace(p, "#").hashCode()
        return h
    }
}
