package com.demon.nothingassistant.agent

import android.view.accessibility.AccessibilityNodeInfo
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.access.Ocr
import com.demon.nothingassistant.action.Targeting

/** The screen as a short numbered list: one line per thing that can be read or pressed. */
object ScreenMap {
    class Item(
        val id: Int,
        val kind: String,
        val label: String,
        val x: Int,
        val y: Int,
        val node: AccessibilityNodeInfo?,
        val on: Boolean?,
        val password: Boolean,
        val viewId: String,
        val flags: String
    ) {
        val key get() = ScreenMatch.Key(kind, label, viewId, x, y)
    }

    class View(
        val items: List<Item>,
        val text: String,
        val title: String,
        val pkg: String,
        val fp: Int,
        /** The screen event count when this was read: unchanged means the screen is still the same. */
        val events: Long,
        /** How many elements came from the app itself (not read from the picture). */
        val real: Int
    ) {
        fun find(query: String): Item? = ScreenMatch.find(query, items.map { it.key })?.let { items[it] }
        fun byId(id: Int): Item? = items.firstOrNull { it.id == id }
        fun same(item: Item): Item? = ScreenMatch.relocate(item.key, items.map { it.key })?.let { items[it] }
    }

    val blind = View(emptyList(), "Screen control is off, so the screen can't be read. Only open_app, open_settings, open_uri, intent and shell work.", "", "", 0, -1L, 0)

    private class Raw(val c: NothingAccess.Cand, var label: String)

    private fun clean(s: String) = s.trim().replace(Regex("\\s+"), " ")

    suspend fun read(svc: NothingAccess, ocr: Boolean): View {
        val events = svc.eventCount
        val screenHeight = svc.resources.displayMetrics.heightPixels
        val ordered = Targeting.reading(svc.candidates())
        // A row's title, subtitle and value are one thing to press: fold them into a single line.
        val rows = ArrayList<Raw>()
        val byArea = HashMap<String, Raw>()
        for (c in ordered) {
            val password = runCatching { c.node.isPassword }.getOrDefault(false)
            val label = if (password) "(password field)" else clean(c.label).take(60)
            val rowLike = c.clickable && !c.checkable && !c.editable && c.hit.height() < screenHeight * 0.22
            if (rowLike) {
                val area = c.hit.flattenToString()
                val first = byArea[area]
                if (first != null) {
                    if (label.isNotEmpty() && first.label.length < 90 && !first.label.contains(label)) first.label = if (first.label.isEmpty()) label else first.label + " · " + label
                    continue
                }
                val raw = Raw(c, label)
                byArea[area] = raw
                rows.add(raw)
            } else rows.add(Raw(c, label))
        }
        val items = ArrayList<Item>()
        val seen = HashSet<String>()
        for (raw in rows) {
            val c = raw.c
            var label = raw.label
            val password = runCatching { c.node.isPassword }.getOrDefault(false)
            // A switch usually has no words of its own: name it after the text on its row, so it is clear which setting it belongs to.
            if (c.checkable && label.length < 2) {
                rows.filter { !it.c.checkable && it.label.isNotBlank() && Math.abs(it.c.rect.centerY() - c.rect.centerY()) < Math.max(c.hit.height(), 60) * 0.7 && it.c.rect.centerX() < c.rect.centerX() }
                    .minByOrNull { Math.abs(it.c.rect.centerY() - c.rect.centerY()) }?.let { label = it.label.take(60) }
            }
            val kind = when { c.editable -> "field"; c.checkable -> "switch"; c.clickable -> "button"; else -> "text" }
            if (kind == "text" && label.length < 2) continue
            // A huge clickable area (a whole page) is not where its words are: aim at the words.
            val box = if (c.hit.height() >= screenHeight * 0.22) c.rect else c.hit
            if (!seen.add(kind + "|" + label.lowercase() + "|" + box.centerY() / 6 + "|" + box.centerX() / 40)) continue
            val on = if (c.checkable) runCatching { c.node.isChecked }.getOrNull() else null
            val flags = runCatching {
                buildString {
                    if (!c.node.isEnabled) append(" disabled")
                    if (c.node.isSelected) append(" selected")
                    if (c.editable && c.node.isFocused) append(" focused")
                }
            }.getOrDefault("")
            val viewId = runCatching { c.node.viewIdResourceName.orEmpty() }.getOrDefault("")
            items.add(Item(items.size + 1, kind, label, box.centerX(), box.centerY(), c.node, on, password, viewId, flags))
            if (items.size >= 100) break
        }
        val real = items.size
        // Games, web pages and custom views draw their own text: add what the screen reader can make out.
        if (ocr && items.count { it.label.isNotEmpty() } < 7) {
            runCatching { Ocr.read(svc) }.getOrNull()?.take(40)?.forEach { l ->
                if (l.text.length >= 2) items.add(Item(items.size + 1, "drawn", l.text.take(60), l.box.centerX(), l.box.centerY(), null, null, false, "", ""))
            }
        }
        val dm = svc.resources.displayMetrics
        val pkg = svc.frontPackage()
        val title = svc.topTitle()
        val fp = ScreenMatch.fingerprint(pkg, title, items.take(real).map { it.kind + it.label + (it.on?.toString() ?: "") + it.flags })
        val state = buildList {
            if (svc.dialogOpen()) add("a dialog or popup is open")
            if (svc.keyboardOpen()) add("keyboard is open")
            svc.scrollHints().takeIf { it.isNotEmpty() }?.let { add(it) }
            if (svc.isLoading()) add("still loading")
        }
        val text = buildString {
            append("APP: ").append(pkg).append("   TITLE: ").append(Privacy.mask(title).ifBlank { "(none)" }).append("   SIZE: ").append(dm.widthPixels).append('x').append(dm.heightPixels).append('\n')
            if (state.isNotEmpty()) append("STATE: ").append(state.joinToString(", ")).append('\n')
            append("ELEMENTS (id kind 'label' @x,y):\n")
            for (e in items) {
                append('[').append(e.id).append("] ").append(e.kind).append(" '").append(Privacy.mask(e.label)).append("'")
                e.on?.let { append(if (it) " ON" else " OFF") }
                append(e.flags).append(" @").append(e.x).append(',').append(e.y).append('\n')
            }
        }
        return View(items, text, title, pkg, fp, events, real)
    }
}
