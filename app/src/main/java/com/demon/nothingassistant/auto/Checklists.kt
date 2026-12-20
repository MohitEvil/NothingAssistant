package com.demon.nothingassistant.auto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The person's own lists ("Shopping", "To-do", "Trip"): names, items and which are ticked. Kept on the phone only. */
object Checklists {
    class Item(val text: String, val done: Boolean)
    class Lst(val name: String, val items: List<Item>)

    const val DEFAULT = "To-do"

    private fun prefs(c: Context) = c.getSharedPreferences("nothing_checklists", Context.MODE_PRIVATE)

    fun all(c: Context): List<Lst> = runCatching {
        val a = JSONArray(prefs(c).getString("lists", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val it = o.optJSONArray("items") ?: JSONArray()
            Lst(o.getString("name"), (0 until it.length()).map { k -> val x = it.getJSONObject(k); Item(x.getString("t"), x.optBoolean("d")) })
        }
    }.getOrDefault(emptyList())

    private fun save(c: Context, lists: List<Lst>) {
        val a = JSONArray()
        for (l in lists) a.put(JSONObject().put("name", l.name).put("items", JSONArray().also { arr -> l.items.forEach { arr.put(JSONObject().put("t", it.text).put("d", it.done)) } }))
        prefs(c).edit().putString("lists", a.toString()).apply()
    }

    /** "shopping list", "my to do", "Groceries" -> a comparable key. */
    fun key(name: String): String {
        var t = name.lowercase().replace(Regex("[^a-z0-9 ]"), " ")
        t = t.replace(Regex("\\b(?:my|the|our|a|an|new|check ?list|list|items?)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t in setOf("to do", "todo", "task", "tasks", "to dos", "todos")) return "todo"
        return t
    }

    fun display(name: String): String {
        val k = key(name)
        if (k == "todo") return DEFAULT
        return k.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    /** The list called [name] (exact, then partial); with a blank name the only list, else the To-do list. */
    fun find(c: Context, name: String): Lst? {
        val lists = all(c)
        if (name.isBlank()) return lists.singleOrNull() ?: lists.firstOrNull { key(it.name) == "todo" }
        val k = key(name)
        return lists.firstOrNull { key(it.name) == k }
            ?: lists.firstOrNull { key(it.name).contains(k) || k.contains(key(it.name)) }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ").trim()

    private fun matches(item: String, q: String): Boolean {
        val a = norm(item); val b = norm(q)
        if (b.isEmpty()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        val ws = b.split(' ').filter { it.length > 2 }
        return ws.isNotEmpty() && ws.all { a.contains(it) }
    }

    private fun put(c: Context, list: Lst) {
        val all = all(c)
        val k = key(list.name)
        save(c, if (all.any { key(it.name) == k }) all.map { if (key(it.name) == k) list else it } else all + list)
    }

    /** Creates the list if it does not exist, adds the new items (skipping ones already there). Returns (list, added, alreadyThere). */
    fun add(c: Context, name: String, items: List<String>): Triple<Lst, List<String>, List<String>> {
        val existing = find(c, name)?.takeIf { name.isNotBlank() && key(it.name) == key(name) || name.isBlank() || key(it.name).contains(key(name)) } ?: find(c, name)
        val base = existing ?: Lst(display(name.ifBlank { DEFAULT }), emptyList())
        val added = ArrayList<String>(); val dup = ArrayList<String>()
        val out = base.items.toMutableList()
        for (raw in items) {
            val t = raw.trim().trim(',', '.', ' ').replaceFirstChar { it.uppercase() }
            if (t.isEmpty()) continue
            if (out.any { norm(it.text) == norm(t) }) { dup.add(t); continue }
            out.add(Item(t, false)); added.add(t)
        }
        val l = Lst(base.name, out)
        put(c, l)
        return Triple(l, added, dup)
    }

    /** Ticks (or unticks) the items that match. [name] blank = search every list. Returns the lists changed and the item texts hit. */
    fun mark(c: Context, name: String, queries: List<String>, done: Boolean): Pair<Lst?, List<String>> {
        val targets = if (name.isBlank()) all(c) else listOfNotNull(find(c, name))
        val hit = ArrayList<String>()
        var last: Lst? = null
        for (l in targets) {
            var changed = false
            val items = l.items.map { it0 ->
                if (queries.any { q -> matches(it0.text, q) } && it0.done != done) { hit.add(it0.text); changed = true; Item(it0.text, done) } else it0
            }
            if (changed) { val nl = Lst(l.name, items); put(c, nl); last = nl }
        }
        return last to hit
    }

    fun remove(c: Context, name: String, queries: List<String>): Pair<Lst?, List<String>> {
        val targets = if (name.isBlank()) all(c) else listOfNotNull(find(c, name))
        val gone = ArrayList<String>()
        var last: Lst? = null
        for (l in targets) {
            val keep = l.items.filter { it0 -> if (queries.any { q -> matches(it0.text, q) }) { gone.add(it0.text); false } else true }
            if (keep.size != l.items.size) { val nl = Lst(l.name, keep); put(c, nl); last = nl }
        }
        return last to gone
    }

    fun clearDone(c: Context, name: String): Pair<Lst?, Int> {
        val l = find(c, name) ?: return null to 0
        val keep = l.items.filter { !it.done }
        val n = l.items.size - keep.size
        val nl = Lst(l.name, keep)
        if (n > 0) put(c, nl)
        return nl to n
    }

    fun delete(c: Context, name: String): Boolean {
        val l = find(c, name) ?: return false
        save(c, all(c).filter { key(it.name) != key(l.name) })
        return true
    }
}
