package com.demon.nothingassistant.action

import android.content.Context
import android.graphics.Rect
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.access.settle
import com.demon.nothingassistant.access.Ocr
import com.demon.nothingassistant.access.ScreenMemory
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.intent.Command
import com.demon.nothingassistant.intent.ScreenAct
import com.demon.nothingassistant.intent.TapKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/**
 * Careful screen control: finds the thing that was asked for (never "close enough" without asking), asks which one when
 * several match, understands "the second toggle", "the button in front of Telegram", "it", and remembers what it just saw.
 */
class SmartUi(private val ui: UiControl, context: Context) {
    companion object {
        /** Labels the user just said "no" to (lower case). They are skipped when looking again, so the next try finds something else. */
        val rejected = HashSet<String>()
    }
    private val app = context.applicationContext
    private val dm get() = app.resources.displayMetrics

    private sealed class Loc {
        class One(val c: NothingAccess.Cand) : Loc()
        class Many(val list: List<NothingAccess.Cand>) : Loc()
        class Weak(val label: String, val cand: NothingAccess.Cand, val score: Int, val margin: Int) : Loc()
        object None : Loc()
    }

    private class Anchor(val cand: NothingAccess.Cand?, val fail: ActionResult?)

    private val pronouns = setOf("it", "that", "this", "this one", "that one", "same", "same one", "them", "there")
    private val ordinals = listOf("first", "second", "third", "fourth", "fifth", "sixth")

    suspend fun run(c: Command.UiX): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext ui.needAccess("work with the screen")
        ui.clearWay(svc)
        try {
            when (c) {
                is Command.UiSmart -> smart(svc, c)
                is Command.UiScrollEx -> scrollEx(svc, c)
                is Command.UiSwitch -> switch(svc, c)
                is Command.UiMisc -> misc(svc, c.op)
                is Command.UiPlayRandom -> playRandom(svc, c)
                Command.UiRepeat -> ActionResult.Failure("I don't have anything to repeat yet.")
            }
        } catch (e: Exception) {
            AppLog.e("smartui", e.message ?: "failed")
            ActionResult.Failure("That didn't work on this screen.")
        }
    }

    /** "Tap X" from the plain grammar: unusual cases (search box, shutter, first result) keep their special handling. */
    suspend fun tap(label: String, kind: TapKind): ActionResult {
        val key = NothingAccess.norm(label)
        val special = label == "@first" || key in ui.shutterWords || key == "search" || ui.isSearchLabel(label)
        if (special) return ui.tap(label, kind)
        val act = when (kind) { TapKind.TAP -> ScreenAct.TAP; TapKind.LONG -> ScreenAct.LONG; TapKind.DOUBLE -> ScreenAct.DOUBLE }
        val r = run(Command.UiSmart(label, act))
        // Nothing even close in the accessibility tree: let the pixel reader try.
        return if (r is ActionResult.Failure && r.message.startsWith("I can't see")) ui.tap(label, kind) else r
    }

    /** "Can you see X": answers, and remembers X so "click on it" works next. */
    suspend fun find(label: String): ActionResult {
        val l = label.lowercase()
        if (ui.isSearchLabel(l) || l.contains("search") || l.contains("text box") || l.contains("text field")) return ui.find(label)
        val r = run(Command.UiSmart(label, ScreenAct.ASK))
        return if (r is ActionResult.Failure && r.message.startsWith("I can't see")) ui.find(label) else r
    }

    // ---------- tapping ----------

    private suspend fun smart(svc: NothingAccess, c: Command.UiSmart): ActionResult {
        val w = dm.widthPixels
        val h = dm.heightPixels
        val target = c.target.trim()
        val pronoun = target.lowercase() in pronouns
        val mem = ScreenMemory.last()

        if (c.rel == null && target.isBlank() && ScreenMemory.hasOptions() && (c.nth != null || c.region != null)) return fromOptions(svc, c)

        // Relative: "the stop button in front of Telegram", "what's right after that"
        if (c.rel != null) {
            val anchor = resolveAnchor(svc, c.anchor ?: "it")
            anchor.fail?.let { return it }
            val a = anchor.cand!!
            val (name, kind) = Targeting.split(c.target)
            val all = svc.candidates()
            var pool = when {
                name.isNotBlank() -> all.filter { Targeting.score(name, it.label) >= Targeting.WEAK }
                kind == Targeting.Kind.SWITCH -> all.filter { it.checkable }
                kind == Targeting.Kind.FIELD -> all.filter { it.editable }
                kind == Targeting.Kind.CLICK -> all.filter { it.clickable }
                else -> all.filter { it.label.isNotBlank() }
            }.filter { !it.label.equals(a.label, true) || it.hit != a.hit }.filter { it.node != a.node }
            if (kind == Targeting.Kind.CLICK && name.isNotBlank()) pool.filter { it.clickable }.takeIf { it.isNotEmpty() }?.let { pool = it }
            val hit = Targeting.relative(a.hit, c.rel, pool)
                ?: return ActionResult.Failure("I can't see ${if (target.isBlank()) "anything" else "a $target"} ${relWords(c.rel)} “${a.label}”.")
            return act(svc, hit, c.act, relNote = "${relWords(c.rel)} “${a.label}”")
        }

        if (pronoun && mem == null) return ActionResult.Failure("I'm not sure which one you mean. Tell me what to tap.")
        var (name, kind) = if (pronoun) mem!!.label to Targeting.Kind.ANY else Targeting.split(target)
        // "the third video": with a position, a content word only says what kind of thing, not which one.
        if (!pronoun && (c.nth != null || c.region != null) && target.isNotBlank() && Targeting.words(target).all { it in Targeting.kindWordSet }) name = ""
        if (!pronoun && c.rel == null && c.nth != null && target.lowercase() in ContentPick.nouns) content(svc, c, target.lowercase())?.let { return it }
        if (name.isBlank() && kind == Targeting.Kind.ANY && c.nth == null && c.region == null) return ActionResult.Failure("Which one should I ${verb(c.act)}?")
        AppLog.d("ui", "smart '$name' kind=$kind nth=${c.nth} region=${c.region} act=${c.act}")
        var found = locate(svc, name, kind, c.nth, c.region, if (pronoun) mem!!.rect else null)
        if (found is Loc.None) { svc.awaitChange(svc.eventCount, 700); found = locate(svc, name, kind, c.nth, c.region, if (pronoun) mem!!.rect else null) } // the screen may still be loading
        return when (val loc = found) {
            is Loc.One -> act(svc, loc.c, c.act, approved = c.approved)
            is Loc.Many -> ask(svc, loc.list, c, name.ifBlank { target }, -1)
            is Loc.Weak ->
                if (c.act == ScreenAct.ASK) ActionResult.Success("I can't see “$name” exactly, but I can see “${loc.label}”. Say tap it if that's what you mean.")
                else if (c.act != ScreenAct.DELETE && (loc.score >= 90 || (loc.score >= 80 && loc.margin >= 18))) {
                    // A clear closest match: just do it. Asking "did you mean?" and then not acting is the worst of both.
                    val r = act(svc, loc.cand, c.act, approved = c.approved)
                    if (r is ActionResult.Success) ActionResult.Success("I couldn't see “$name” exactly, so I used “${loc.label}”. " + r.message) else r
                } else ActionResult.Confirm(
                    title = "${verb(c.act).replaceFirstChar { it.uppercase() }} “${loc.label}”?",
                    detail = "I couldn't find “$name” exactly. The closest is “${loc.label}”.",
                    spoken = "I can't see “$name” exactly. Do you mean “${loc.label}”?",
                    command = Command.UiSmart(loc.label, c.act),
                    declineMessage = "Okay, I won't touch it.",
                    declineAsFailure = false
                )
            Loc.None -> {
                AppLog.d("ui", "not found '$name'; on screen: " + svc.candidates().map { it.label }.filter { it.isNotBlank() }.take(14).joinToString(" | "))
                if (name.isNotBlank()) ocrFallback(svc, name, c.act, c.approved)?.let { return it }
                notFound(svc, name.ifBlank { target })
            }
        }
    }


    /**
     * The nth video, result or post: waits for the page to fill, counts content only, and scrolls on when there
     * aren't enough yet. Null when the page has nothing that looks like content, so the ordinary way is tried.
     */
    private suspend fun content(svc: NothingAccess, c: Command.UiSmart, noun: String): ActionResult? {
        val nth = c.nth ?: return null
        fun look(): List<NothingAccess.Cand> {
            val all = svc.candidates().filter { it.clickable && !it.editable }
            val boxes = all.map { ContentPick.Box((listOf(it.label) + it.alts).joinToString(" "), it.hit.left, it.hit.top, it.hit.right, it.hit.bottom) }
            return ContentPick.pick(boxes, noun, dm.widthPixels, dm.heightPixels).map { all[it] }
        }
        // A page that has just opened fills in over a second or two.
        val end = System.currentTimeMillis() + 5000
        var list = look()
        while (list.isEmpty() && System.currentTimeMillis() < end) {
            svc.awaitChange(svc.eventCount, 250)
            list = look()
        }
        if (list.isEmpty()) return null
        if (nth < 0) return act(svc, list[(list.size + nth).coerceAtLeast(0)], c.act, approved = c.approved)
        fun id(x: NothingAccess.Cand) = x.label.ifBlank { x.hit.flattenToString() }
        val counted = LinkedHashSet<String>()
        var scrolls = 0
        while (true) {
            for (item in list) {
                if (counted.add(id(item)) && counted.size == nth) return act(svc, item, c.act, approved = c.approved)
            }
            if (scrolls++ >= 6 || !svc.canScroll()) break
            val before = svc.signature()
            svc.scrollDir("down")
            settle(450)
            if (svc.signature() == before) break
            list = look()
        }
        return ActionResult.Failure("I could only count ${counted.size} here, not $nth.")
    }

    /** The tree has nothing: read the pixels, and act where the words are. */
    private suspend fun ocrFallback(svc: NothingAccess, name: String, act: ScreenAct, approved: Boolean = false): ActionResult? {
        val lines = Ocr.read(svc) ?: return null
        val q = NothingAccess.norm(name)
        var best: com.demon.nothingassistant.access.OcrLine? = null
        var bestScore = 0
        for (l in lines) {
            var sc = Targeting.score(name, l.text)
            if (sc < 80 && q.length >= 3 && NothingAccess.norm(l.text).contains(q)) sc = 80
            if (sc > bestScore) { best = l; bestScore = sc }
        }
        val hit = best ?: return null
        if (bestScore < 80) return null
        val x = hit.box.exactCenterX()
        val y = hit.box.exactCenterY()
        val where = Targeting.whereWords(hit.box, dm.widthPixels, dm.heightPixels)
        if (act == ScreenAct.TAP && !approved && Guardian.isRisky(hit.text)) return Guardian.ask(svc, hit.text, Command.UiSmart(hit.text, act, approved = true))
        return when (act) {
            ScreenAct.ASK -> ActionResult.Success("Yes, I can see “${hit.text}” $where.")
            ScreenAct.LONG, ScreenAct.DELETE -> if (svc.holdAt(x, y, 800)) ActionResult.Success("Held “${hit.text}”.") else null
            ScreenAct.DOUBLE -> if (svc.doubleTapAt(x, y)) ActionResult.Success("Double tapped “${hit.text}”.") else null
            ScreenAct.TAP -> if (svc.tapAt(x, y)) ActionResult.Success("Tapped “${hit.text}”.") else null
        }
    }

    /** Says what it can see instead of just giving up, and lets the answer be a number or a name. */
    private fun notFound(svc: NothingAccess, wanted: String): ActionResult {
        val w = dm.widthPixels
        val h = dm.heightPixels
        val visible = Targeting.reading(svc.candidates().filter { it.label.isNotBlank() && (it.clickable || it.checkable) && !it.editable })
            .distinctBy { it.label.lowercase() }.take(6)
        if (visible.isEmpty()) return ActionResult.Failure("I can't see “$wanted” on this screen.")
        ScreenMemory.offer(visible.map { ScreenMemory.Opt(it.label.take(40), it.hit, Targeting.whereWords(it.hit, w, h)) })
        val list = visible.mapIndexed { i, c -> "${i + 1}, ${c.label.take(24)}" }.joinToString("; ")
        return ActionResult.Failure("I can't find “$wanted”. Here's what I can tap: $list. Say the number or the name.")
    }

    private fun verb(a: ScreenAct) = when (a) { ScreenAct.TAP -> "tap"; ScreenAct.LONG -> "press and hold"; ScreenAct.DOUBLE -> "double tap"; ScreenAct.DELETE -> "delete"; ScreenAct.ASK -> "look at" }

    private fun relWords(rel: String) = when (rel) {
        "front" -> "in front of"; "before" -> "before"; "after" -> "right after"; "below" -> "below"; "above" -> "above"
        "left" -> "to the left of"; "right" -> "to the right of"; else -> "near"
    }

    private suspend fun resolveAnchor(svc: NothingAccess, anchor: String): Anchor {
        val a = anchor.trim()
        if (a.lowercase() in pronouns || a.isBlank()) {
            val m = ScreenMemory.last() ?: return Anchor(null, ActionResult.Failure("I'm not sure what you mean by that. Name it and I'll look."))
            val near = svc.candidates().filter { it.label.equals(m.label, true) }
                .minByOrNull { abs(it.hit.centerY() - m.rect.centerY()) + abs(it.hit.centerX() - m.rect.centerX()) }
            if (near != null) return Anchor(near, null)
            return when (val loc = locate(svc, m.label, Targeting.Kind.ANY, null, null, m.rect)) {
                is Loc.One -> Anchor(loc.c, null)
                else -> Anchor(null, ActionResult.Failure("I can't see “${m.label}” any more."))
            }
        }
        val (name, kind) = Targeting.split(a)
        return when (val loc = locate(svc, name, kind, null, null, null)) {
            is Loc.One -> Anchor(loc.c, null)
            is Loc.Many -> Anchor(null, ask(svc, loc.list, Command.UiSmart(a), a, -1))
            is Loc.Weak -> Anchor(null, ActionResult.Failure("I can't see “$a” exactly. Did you mean “${loc.label}”? Say it with that name."))
            Loc.None -> Anchor(null, ActionResult.Failure("I can't see “$a” on this screen."))
        }
    }

    /**
     * Finds the node. Only an exact name is accepted straight away; anything weaker makes it look through the whole list first
     * (scrolling both ways) and, if there is still no exact match, hands back the closest label so the user can confirm it.
     */
    private suspend fun locate(svc: NothingAccess, name: String, kind: Targeting.Kind, nth: Int?, region: String?, hint: Rect?): Loc {
        val w = dm.widthPixels
        val h = dm.heightPixels
        var bestLabel: String? = null
        var bestCand: NothingAccess.Cand? = null
        var bestScore = 0
        var secondScore = 0

        fun choose(pool: List<NothingAccess.Cand>): Loc {
            val ordered = Targeting.reading(pool.distinctBy { it.hit.flattenToString() })
            if (nth != null) {
                val i = if (nth < 0) ordered.size + nth else nth - 1
                return ordered.getOrNull(i)?.let { Loc.One(it) } ?: Loc.None
            }
            if (region != null) return Targeting.pickRegion(ordered, region, w, h)?.let { Loc.One(it) } ?: Loc.None
            if (ordered.size == 1) return Loc.One(ordered[0])
            if (hint != null) return Loc.One(ordered.minByOrNull { abs(it.hit.centerY() - hint.centerY()) + abs(it.hit.centerX() - hint.centerX()) }!!)
            return Loc.Many(ordered)
        }

        fun look(): Loc? {
            val all = svc.candidates().filter { it.label.trim().lowercase() !in rejected }
            if (name.isBlank()) {
                var pool = when (kind) {
                    Targeting.Kind.SWITCH -> all.filter { it.checkable }
                    Targeting.Kind.FIELD -> all.filter { it.editable }
                    else -> all.filter { it.clickable && !it.editable }
                }
                if (kind == Targeting.Kind.ANY) {
                    // "the third video / photo / item": real content, not toolbar icons, and not a wrapper around another tappable thing.
                    val big = pool.filter { it.hit.width() >= w * 0.2f && it.hit.height() >= h * 0.06f }
                    if (big.isNotEmpty()) pool = big.filter { a -> big.none { b -> b !== a && a.hit != b.hit && a.hit.contains(b.hit) } }
                }
                return if (pool.isEmpty()) null else choose(pool)
            }
            val scored = all.filter { it.label.isNotEmpty() }.map { cd ->
                var b = Targeting.score(name, cd.label)
                for (a in cd.alts) b = max(b, (Targeting.score(name, a) * 0.97).toInt())
                cd to b
            }
            val exact = scored.filter { it.second >= 96 }.map { it.first }
            if (exact.isNotEmpty()) return choose(exact)
            for ((cand, s) in scored) {
                if (s > bestScore) { secondScore = if (bestCand != null && bestCand!!.label.equals(cand.label, true)) secondScore else bestScore; bestScore = s; bestLabel = cand.label; bestCand = cand }
                else if (s > secondScore && !cand.label.equals(bestLabel, true)) secondScore = s
            }
            return null
        }

        look()?.let { return it }
        if (svc.canScroll()) {
            for (dir in listOf("down", "up")) {
                var steps = if (dir == "down") 10 else 24
                while (steps-- > 0) {
                    val before = svc.signature()
                    svc.scrollDir(dir)
                    settle(150)
                    if (svc.signature() == before) break
                    look()?.let { return it }
                }
            }
        }
        val l = bestLabel
        val bc = bestCand
        return if (l != null && bc != null && bestScore >= Targeting.WEAK) Loc.Weak(l, bc, bestScore, bestScore - secondScore) else Loc.None
    }

    private fun rowLabel(all: List<NothingAccess.Cand>, c: NothingAccess.Cand): String {
        if (c.label.isNotBlank()) return c.label
        val mates = all.filter { it.node != c.node && it.label.isNotBlank() && !it.checkable && abs(it.rect.centerY() - c.rect.centerY()) < max(c.rect.height(), 40) * 1.2 }
        return mates.minByOrNull { abs(it.rect.centerX() - c.rect.centerX()) + if (it.rect.centerX() > c.rect.centerX()) 200 else 0 }?.label.orEmpty()
    }

    private fun ask(svc: NothingAccess, list: List<NothingAccess.Cand>, c: Command.UiSmart, name: String, switch: Int): ActionResult {
        val w = dm.widthPixels
        val h = dm.heightPixels
        val all = svc.candidates()
        val shown = Targeting.reading(list).take(6)
        val opts = shown.map { ScreenMemory.Opt(rowLabel(all, it).ifBlank { name.ifBlank { "item" } }, it.hit, Targeting.whereWords(it.hit, w, h)) }
        ScreenMemory.offer(opts, switch)
        val parts = opts.mapIndexed { i, o -> "${ordinals[i]}, ${o.label.take(26)} ${o.where}" }
        val lead = if (c.act == ScreenAct.ASK) "Yes, I can see ${opts.size} of them: " else "There are ${opts.size} matches for “${name.ifBlank { "that" }}”: "
        return ActionResult.Failure(lead + parts.joinToString("; ") + ". Which one?")
    }

    private suspend fun fromOptions(svc: NothingAccess, c: Command.UiSmart): ActionResult {
        val opts = ScreenMemory.options
        val sw = ScreenMemory.pendingSwitch
        val idx = when {
            c.nth != null -> if (c.nth < 0) opts.size + c.nth else c.nth - 1
            else -> Targeting.pickRegionRect(opts.map { it.rect }, c.region ?: "middle", dm.widthPixels, dm.heightPixels)
        }
        val o = opts.getOrNull(idx) ?: return ActionResult.Failure("There's no option number ${c.nth ?: ""}. Pick one of the ${opts.size}.".replace("  ", " "))
        ScreenMemory.clearOptions()
        val near = svc.candidates().filter { it.hit.flattenToString() == o.rect.flattenToString() || (it.label.equals(o.label, true) && abs(it.hit.centerY() - o.rect.centerY()) < 40) }
            .let { l -> l.firstOrNull { it.checkable } ?: l.firstOrNull() }
        val cand = near ?: (locate(svc, o.label, Targeting.Kind.ANY, null, null, o.rect) as? Loc.One)?.c
            ?: return ActionResult.Failure("I can't see that one any more. Ask me again.")
        return if (sw >= 0) toggleCand(svc, cand, when (sw) { 0 -> false; 1 -> true; else -> null }, o.label) else act(svc, cand, c.act)
    }

    /** For a row with a radio button: true = selected, false = not selected, null = no radio in this row. */
    private fun radioIn(svc: NothingAccess, band: Rect): Boolean? {
        val r = svc.candidates().firstOrNull { it.checkable && it.node.className?.contains("Radio") == true && abs(it.rect.centerY() - band.centerY()) < band.height() / 2 + 12 } ?: return null
        return runCatching { r.node.refresh(); r.node.isChecked }.getOrDefault(false)
    }

    /** A confirmation popup after a tap: pressed for you if harmless, asked about first if it sounds destructive. Null = no popup. */
    private suspend fun popup(svc: NothingAccess): ActionResult? {
        settle(350)
        val all = svc.candidates()
        val btns = all.filter { it.clickable }
        if (btns.none { NothingAccess.norm(it.label) == "cancel" }) return null
        val ok = btns.firstOrNull { NothingAccess.norm(it.label) in setOf("ok", "confirm", "yes", "change", "set", "allow", "accept", "agree", "continue") } ?: return null
        val text = all.joinToString(" ") { it.label }
        if (Guardian.isRisky(text) || Regex("reset|erase|wipe|format|uninstall|sign out|log out|forget|delete|remove|clear", RegexOption.IGNORE_CASE).containsMatchIn(text))
            return Guardian.ask(svc, ok.label, Command.UiSmart(ok.label, ScreenAct.TAP, approved = true))
        svc.click(ok.node)
        settle(500)
        return ActionResult.Success("")
    }

    private suspend fun act(svc: NothingAccess, c: NothingAccess.Cand, how: ScreenAct, relNote: String = "", approved: Boolean = false): ActionResult {
        val all = if (c.label.isBlank()) svc.candidates() else emptyList()
        val label = rowLabel(all, c).ifBlank { "that" }
        val where = Targeting.whereWords(c.hit, dm.widthPixels, dm.heightPixels)
        ScreenMemory.remember(label, c.hit, svc.frontPackage())
        val tail = if (relNote.isBlank()) "" else " $relNote"
        return when (how) {
            ScreenAct.ASK -> ActionResult.Success("Yes, “$label” is $where$tail. Say tap it, hold it, or ask what's next to it.")
            ScreenAct.TAP -> {
                if (!approved && Guardian.isRisky(label)) return Guardian.ask(svc, label, Command.UiSmart(label, how, approved = true))
                val before = svc.signature()
                val band = c.hit
                val radio = radioIn(svc, band)
                if (radio == true) return ActionResult.Success("“$label” is already selected.")
                val clicked = svc.click(c.node)
                settle(500)
                var ok: Boolean = if (radio == null) clicked else (radioIn(svc, band) == true)
                if (radio == false && !ok) {
                    // The click was accepted but the choice did not change: touch it the way a finger would.
                    svc.tapAt(band.exactCenterX(), band.exactCenterY())
                    settle(550)
                    ok = radioIn(svc, band) == true || svc.signature() != before
                    if (!ok) {
                        svc.candidates().firstOrNull { it.checkable && abs(it.rect.centerY() - band.centerY()) < band.height() / 2 + 12 && it.node.className?.contains("Radio") == true }
                            ?.let { r -> svc.tapAt(r.hit.exactCenterX(), r.hit.exactCenterY()); settle(550); ok = radioIn(svc, band) == true }
                    }
                }
                if (!ok) return ActionResult.Failure("I tapped “$label” but it didn't take effect. Tell me what to tap instead.")
                val pop = popup(svc)
                if (pop is ActionResult.Confirm) return pop
                val title = svc.topTitle()
                val sameish = title.isBlank() || NothingAccess.norm(title) == NothingAccess.norm(label)
                val changed = svc.signature() != before
                val extra = if (pop != null) " and confirmed the popup" else ""
                ActionResult.Success(if (radio == false) "Selected “$label”$extra." else if (changed && !sameish) "Tapped “$label”$extra. Now on $title." else "Tapped “$label”$extra.")
            }
            ScreenAct.LONG -> if (svc.longClick(c.node)) ActionResult.Success("Held “$label”.") else ActionResult.Failure("I couldn't hold “$label”.")
            ScreenAct.DOUBLE -> if (svc.centre(c.node)?.let { svc.doubleTapAt(it.first, it.second) } == true) ActionResult.Success("Double tapped “$label”.") else ActionResult.Failure("I couldn't double tap “$label”.")
            ScreenAct.DELETE -> {
                svc.longClick(c.node)
                settle(650)
                val del = svc.find(listOf("Delete", "Remove", "Delete chat", "Delete for me", "Move to trash", "Trash", "Delete message", "Clear chat"))
                if (del != null && svc.click(del)) ActionResult.Success("Pressed delete on “$label”. If the app asks, confirm there.")
                else ActionResult.Failure("I held “$label” but couldn't see a delete option. Tell me what to tap.")
            }
        }
    }

    // ---------- switches ----------

    private suspend fun switch(svc: NothingAccess, c: Command.UiSwitch): ActionResult {
        val w = dm.widthPixels
        val h = dm.heightPixels
        val sw = when (c.on) { true -> 1; false -> 0; null -> 2 }
        var label = c.label.trim()
        if (label.lowercase() in pronouns) label = ScreenMemory.last()?.label.orEmpty()
        val all = svc.candidates()
        val switches = all.filter { it.checkable }.filter { rowLabel(all, it).trim().lowercase() !in rejected }
        if (label.isBlank()) {
            return when {
                switches.isEmpty() -> ActionResult.Failure("I can't see a switch on this screen.")
                switches.size == 1 -> toggleCand(svc, switches[0], c.on, rowLabel(all, switches[0]))
                else -> ask(svc, switches, Command.UiSmart("switch"), "switch", sw)
            }
        }
        val (name, _) = Targeting.split(label)
        val q = name.ifBlank { label }
        // A switch whose row text matches?
        val rated = switches.map { it to max(Targeting.score(q, rowLabel(all, it)), Targeting.score(q, it.label)) }
        val top = rated.maxOfOrNull { it.second } ?: 0
        if (top >= 96) {
            val hits = rated.filter { it.second >= 96 }.map { it.first }
            return if (hits.size == 1) toggleCand(svc, hits[0], c.on, rowLabel(all, hits[0]))
            else ask(svc, hits, Command.UiSmart(label), label, sw)
        }
        // Not visible (or only a weak match): look for the label itself, scrolling if needed, then use the switch on its row.
        return when (val loc = locate(svc, q, Targeting.Kind.ANY, null, null, null)) {
            is Loc.One -> {
                val now = svc.candidates()
                val row = now.filter { it.checkable }.filter { abs(it.rect.centerY() - loc.c.rect.centerY()) < max(loc.c.hit.height(), 60) * 0.6 }
                    .minByOrNull { abs(it.rect.centerX() - loc.c.rect.centerX()) }
                toggleCand(svc, row ?: loc.c, c.on, loc.c.label)
            }
            is Loc.Many -> ask(svc, loc.list, Command.UiSmart(label), label, sw)
            is Loc.Weak -> {
                val now = svc.candidates()
                val row = now.filter { it.checkable }.filter { abs(it.rect.centerY() - loc.cand.rect.centerY()) < max(loc.cand.hit.height(), 60) * 0.6 }
                    .minByOrNull { abs(it.rect.centerX() - loc.cand.rect.centerX()) }
                if (row != null || loc.cand.checkable) toggleCand(svc, row ?: loc.cand, c.on, loc.label)
                else ActionResult.Confirm(
                    title = "Switch “${loc.label}”?",
                    detail = "I couldn't find “$q” exactly. The closest is “${loc.label}”.",
                    spoken = "I can't see “$q” exactly. Do you mean “${loc.label}”?",
                    command = Command.UiSwitch(loc.label, c.on),
                    declineMessage = "Okay, I won't touch it.",
                    declineAsFailure = false
                )
            }
            Loc.None -> ActionResult.Failure("I can't see a switch for “$q” on this screen.")
        }
    }

    /**
     * Turns something on or off, and only says so when it really happened. First finds what the control IS: a switch (or checkbox) in the row,
     * a row that opens another page with the switch, or a row that opens a menu with On / Off choices. Then checks the state afterwards.
     */
    private suspend fun toggleCand(svc: NothingAccess, c: NothingAccess.Cand, on: Boolean?, label: String): ActionResult {
        val name = label.ifBlank { "the switch" }
        fun sameRow(a: NothingAccess.Cand, b: NothingAccess.Cand) = abs(a.rect.centerY() - b.rect.centerY()) < max(b.hit.height(), 60) * 0.6
        val ctl: NothingAccess.Cand? = if (c.checkable) c else svc.candidates().filter { it.checkable && sameRow(it, c) }.minByOrNull { abs(it.rect.centerX() - c.rect.centerX()) }

        if (ctl != null) {
            val state = runCatching { ctl.node.isChecked }.getOrDefault(false)
            if (on != null && state == on) return ActionResult.Success("“$name” is already ${if (on) "on" else "off"}.")
            ScreenMemory.remember(name, c.hit, svc.frontPackage())
            if (!svc.click(ctl.node)) return ActionResult.Failure("I couldn't switch “$name”.")
            settle(320)
            fun now(): Boolean? { return if (runCatching { ctl.node.refresh() }.getOrDefault(false)) runCatching { ctl.node.isChecked }.getOrNull() else null }
            var cur = now()
            if (cur == state) {
                // The node action did nothing: press the real spot on the switch.
                svc.centre(ctl.node)?.let { svc.tapAt(it.first, it.second) }
                settle(360)
                cur = now()
            }
            if (cur == null) return ActionResult.Success("I switched “$name”, but I couldn't confirm the new state.")
            val want = on ?: !state
            if (cur != want) return ActionResult.Failure("I pressed “$name”, but it didn't turn ${if (want) "on" else "off"}. It may need a confirmation on screen.")
            com.demon.nothingassistant.ai.Mem.learnHow("settings", "“$name” is a ${if (ctl.node.className?.toString()?.contains("Check") == true) "checkbox" else "switch"} in ${svc.frontPackage()}; press the switch itself.")
            return ActionResult.Success("“$name” is now ${if (cur) "on" else "off"}.")
        }

        // No switch beside the label: the row opens something. Press it and see what appeared.
        val sigBefore = svc.signature()
        val titleBefore = svc.topTitle()
        ScreenMemory.remember(name, c.hit, svc.frontPackage())
        if (!svc.click(c.node)) return ActionResult.Failure("I couldn't press “$name”.")
        settle(480)
        val onWords = listOf("on", "enable", "enabled", "turn on", "allow", "always", "yes", "ok")
        val offWords = listOf("off", "disable", "disabled", "turn off", "don't allow", "never", "no")
        fun option(words: List<String>): NothingAccess.Cand? = svc.candidates().firstOrNull { it.label.trim().trim('.', '!').lowercase() in words && (it.clickable || it.checkable) }
        // a) a menu or dialog with explicit choices
        if (on != null) {
            val opt = option(if (on) onWords else offWords)
            if (opt != null && svc.click(opt.node)) {
                settle(380)
                com.demon.nothingassistant.ai.Mem.learnHow("settings", "“$name” opens a list; choose ${if (on) "On" else "Off"}.")
                return ActionResult.Success("“$name” is now ${if (on) "on" else "off"}.")
            }
        }
        // b) a new page with a switch on it
        val sw = svc.candidates().filter { it.checkable }.let { l -> l.firstOrNull { it.rect.top < dm.heightPixels * 0.45 } ?: l.firstOrNull() }
        if (sw != null && svc.signature() != sigBefore) {
            val st = runCatching { sw.node.isChecked }.getOrDefault(false)
            val want = on ?: !st
            if (st != want) {
                svc.click(sw.node); settle(320)
                runCatching { sw.node.refresh() }
                if (runCatching { sw.node.isChecked }.getOrDefault(st) == st) { svc.centre(sw.node)?.let { svc.tapAt(it.first, it.second) }; settle(340); runCatching { sw.node.refresh() } }
            }
            val fin = runCatching { sw.node.isChecked }.getOrDefault(st)
            svc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); settle(250)
            if (fin != want) return ActionResult.Failure("I opened “$name” but couldn't change its switch.")
            com.demon.nothingassistant.ai.Mem.learnHow("settings", "“$name” opens its own page; the switch is at the top of it.")
            return ActionResult.Success("“$name” is now ${if (fin) "on" else "off"}.")
        }
        // c) nothing recognisable happened
        return if (svc.signature() != sigBefore || svc.topTitle() != titleBefore)
            ActionResult.Success("I opened “$name”. I couldn't tell which part switches it, so it's open for you.")
        else ActionResult.Failure("I pressed “$name” but nothing changed, so I can't say it's ${if (on == true) "on" else if (on == false) "off" else "switched"}.")
    }

    // ---------- scrolling and small actions ----------

    private suspend fun scrollEx(svc: NothingAccess, c: Command.UiScrollEx): ActionResult {
        val limit = if (c.keep) 40 else c.times.coerceIn(1, 30)
        var moved = 0
        var stuck = 0
        var edge = false
        for (i in 0 until limit) {
            val before = svc.signature()
            var did = svc.scrollDirNode(c.dir)
            if (!did) {
                // Nothing reports itself scrollable here: drag the page and see whether it moved.
                svc.scrollDirGesture(c.dir)
                settle(450)
                did = svc.signature() != before
                if (!did) { edge = true; break }
            } else {
                settle(if (c.keep) 260 else 200)
                // The action said yes: only stop if the page really did not change twice in a row.
                if (svc.signature() == before) { if (++stuck >= 2) { edge = true; break } } else stuck = 0
            }
            moved++
        }
        return when {
            moved == 0 -> ActionResult.Failure("I can't scroll any further ${c.dir} here.")
            c.keep || edge -> ActionResult.Success("Scrolled ${c.dir} to the end.")
            c.times > 1 -> ActionResult.Success("Scrolled ${c.dir} ${c.times} times.")
            else -> ActionResult.Success("Scrolled ${c.dir}.")
        }
    }

    private suspend fun misc(svc: NothingAccess, op: String): ActionResult = when (op) {
        "hidekeyboard" -> if (svc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) ActionResult.Success("Keyboard hidden.") else ActionResult.Failure("I couldn't hide the keyboard.")
        "refresh" -> if (svc.swipe("down")) ActionResult.Success("Refreshing.") else ActionResult.Failure("I couldn't refresh here.")
        "next" -> if (svc.swipe("left")) ActionResult.Success("Next.") else ActionResult.Failure("I couldn't go to the next page.")
        else -> if (svc.swipe("right")) ActionResult.Success("Previous.") else ActionResult.Failure("I couldn't go back a page.")
    }

    /** Exact-label click from a prioritised list, waiting up to [ms] for the app to show it. */
    private suspend fun clickFirstOf(svc: NothingAccess, names: List<String>, ms: Long): String? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            val all = svc.candidates()
            for (n in names) {
                val hit = all.firstOrNull { it.clickable && Targeting.score(n, it.label) >= 96 }
                if (hit != null && svc.click(hit.node)) return n
            }
            settle(150)
        }
        return null
    }

    private suspend fun playRandom(svc: NothingAccess, c: Command.UiPlayRandom): ActionResult {
        settle(600)
        if (!c.video) {
            // Some players open on another tab: go to the songs first, then shuffle.
            clickFirstOf(svc, listOf("Songs", "Tracks", "All songs", "Library"), 700)?.let { settle(450) }
            val did = clickFirstOf(svc, listOf("Shuffle all", "Shuffle play", "Shuffle songs", "Shuffle", "Play all", "Play random", "Random", "Play"), 2200)
            if (did != null) return ActionResult.Success("Playing something for you.")
        }
        val end = System.currentTimeMillis() + 3200
        var row: android.view.accessibility.AccessibilityNodeInfo? = null
        while (System.currentTimeMillis() < end && row == null) { val seen = svc.eventCount; row = svc.firstBigResult(); if (row == null) svc.awaitChange(seen, 200) }
        val r = row ?: return ActionResult.Failure("I opened the app but couldn't find something to play. Tell me what to tap.")
        return if (svc.click(r)) ActionResult.Success(if (c.video) "Playing a video." else "Playing a song.") else ActionResult.Failure("I couldn't start anything. Tell me what to tap.")
    }

    /** Opens the Play Store on [name], opens the matching app page and presses Install. */
    suspend fun installApp(name: String): ActionResult = withContext(Dispatchers.Default) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=${android.net.Uri.encode(name)}&c=apps"))
            .setPackage("com.android.vending").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val svc = NothingAccess.instance
        if (svc == null) {
            return@withContext ActionResult.Success("Opening the Play Store for $name. Tap Install.") { runCatching { app.startActivity(intent) } }
        }
        ui.clearWay(svc)
        if (runCatching { app.also { com.demon.nothingassistant.access.markAction() }.startActivity(intent) }.isFailure) return@withContext ActionResult.Failure("I couldn't open the Play Store.")
        settle(1800)
        // The app's card in the results.
        var hit: NothingAccess.Cand? = null
        val end = System.currentTimeMillis() + 4500
        while (System.currentTimeMillis() < end && hit == null) {
            hit = svc.candidates().filter { it.clickable && !it.editable && Targeting.score(name, it.label) >= 70 }.maxByOrNull { Targeting.score(name, it.label) }
            if (hit == null) svc.awaitChange(svc.eventCount, 250)
        }
        val node = hit?.node ?: svc.firstBigResult() ?: return@withContext ActionResult.Failure("I opened the Play Store but couldn't see $name. Tell me which result to tap.")
        svc.click(node)
        settle(1500)
        val done = clickFirstOf(svc, listOf("Install", "Get"), 5000)
        if (done != null) return@withContext ActionResult.Success("Installing $name.")
        if (svc.candidates().any { it.clickable && Targeting.score("Open", it.label) >= 96 }) return@withContext ActionResult.Success("$name is already installed.")
        ActionResult.Failure("I opened $name on the Play Store but couldn't find the Install button. Tap it, or tell me what to tap.")
    }
}
