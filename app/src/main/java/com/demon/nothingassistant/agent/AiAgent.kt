package com.demon.nothingassistant.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.access.settle
import com.demon.nothingassistant.access.Ocr
import com.demon.nothingassistant.action.ActionResult
import com.demon.nothingassistant.action.Targeting
import com.demon.nothingassistant.ai.Brain
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.intent.Command
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * The AI agent. It looks at the whole screen (a numbered map of everything on it, plus a screenshot when the AI can see pictures),
 * decides the best next move, does it, checks what happened, and carries on until the job is done. Wrong window? It sees that and
 * backs out, searches Settings, or takes another route. It never pays, and asks before anything that deletes or resets.
 */
class AiAgent(
    private val ctx: Context,
    private val exec: suspend (Command) -> ActionResult,
    private val brain: () -> Brain?
) {
    var progress: (String) -> Unit = {}
    var vision: () -> Boolean = { true }

    private val approved = HashSet<String>()
    private val pay = Regex("\\b(pay|payment|place (?:your )?order|confirm (?:order|booking|ride|payment|purchase)|book (?:now|ride|cab|table)|request (?:ride|cab)|buy(?: now)?|checkout|check out|proceed to pay|order now|purchase|subscribe|send money|transfer|donate)\\b", RegexOption.IGNORE_CASE)
    private val danger = Regex("\\b(delete|erase|wipe|reset|factory|uninstall|remove account|format|clear data|clear storage|sign out|log out|forget|deactivate)\\b", RegexOption.IGNORE_CASE)

    /** One thing on screen, with the numbers the AI refers to. */
    private class El(val id: Int, val kind: String, val label: String, val x: Int, val y: Int, val cand: NothingAccess.Cand?, val on: Boolean?)

    private class Seen(val text: String, val els: List<El>, val title: String, val pkg: String, val sig: Int)

    private suspend fun look(svc: NothingAccess?): Seen {
        if (svc == null) return Seen("Screen control is off, so the screen can't be read. Only open_app, open_settings, intent and shell actions work.", emptyList(), "", "", 0)
        val list = ArrayList<El>()
        val seen = HashSet<String>()
        val ordered = Targeting.reading(svc.candidates())
        for (c in ordered) {
            val isPw = runCatching { c.node.isPassword }.getOrDefault(false)
            var label = (if (isPw) "(password field)" else c.label).trim().replace(Regex("\\s+"), " ").take(50)
            // A switch usually has no words of its own: name it after the text on its row, so the AI knows which setting it belongs to.
            if (c.checkable && label.length < 2) {
                ordered.filter { !it.checkable && it.label.isNotBlank() && Math.abs(it.rect.centerY() - c.rect.centerY()) < Math.max(c.hit.height(), 60) * 0.6 && it.rect.centerX() < c.rect.centerX() }
                    .minByOrNull { Math.abs(it.rect.centerY() - c.rect.centerY()) }?.let { label = it.label.trim().replace(Regex("\\s+"), " ").take(46) }
            }
            val kind = when { c.editable -> "field"; c.checkable -> "switch"; c.clickable -> "button"; else -> "text" }
            if (kind == "text" && label.length < 2) continue
            if (label.isEmpty() && kind == "text") continue
            if (!seen.add(kind + "|" + label.lowercase() + "|" + c.hit.centerY() / 6)) continue
            val on = if (c.checkable) runCatching { c.node.isChecked }.getOrNull() else null
            list.add(El(list.size + 1, kind, label, c.hit.centerX(), c.hit.centerY(), c, on))
            if (list.size >= 70) break
        }
        // Games, web pages and custom views draw their own text: add what the screenshot reader finds.
        if (list.count { it.label.isNotEmpty() } < 7) {
            runCatching { Ocr.read(svc) }.getOrNull()?.take(40)?.forEach { l ->
                if (l.text.length >= 2) list.add(El(list.size + 1, "drawn", l.text.take(60), l.box.centerX(), l.box.centerY(), null, null))
            }
        }
        val dm = svc.resources.displayMetrics
        val pkg = svc.frontPackage()
        val title = svc.topTitle()
        val text = buildString {
            append("APP: ").append(pkg).append("   TITLE: ").append(title.ifBlank { "(none)" }).append("   SCREEN: ").append(dm.widthPixels).append("x").append(dm.heightPixels).append('\n')
            append("CAN SCROLL: ").append(if (svc.canScroll()) "yes" else "no").append('\n')
            append("ELEMENTS (id kind 'label' @x,y):\n")
            list.forEach { e ->
                append('[').append(e.id).append("] ").append(e.kind).append(" '").append(e.label).append("'")
                e.on?.let { append(if (it) " ON" else " OFF") }
                append(" @").append(e.x).append(',').append(e.y).append('\n')
            }
        }
        return Seen(text, list, title, pkg, svc.signature())
    }

    private fun system(): String =
        "You are the agent inside a voice assistant on an Android phone: ${com.demon.nothingassistant.ai.DeviceInfo.name}, ${com.demon.nothingassistant.ai.DeviceInfo.android}, Nothing OS, India. You complete the user's goal by operating the phone one step at a time. " +
            "Each turn you get GOAL, HISTORY (what you did and what happened) and the current SCREEN as a numbered list of elements, and usually a screenshot. " +
            "Think about where the thing the user wants lives, then choose ONE action. Reply with ONLY a JSON object: " +
            "{\"thought\":\"one short line\",\"action\":\"...\", ...arguments}. Be quick: keep thought under 12 words. " +
            "When the next moves do not depend on seeing the result of the previous one (for example open_app then tap a visible label, or type then submit), " +
            "you may send up to 4 in one reply as {\"steps\":[{\"action\":...},{\"action\":...}]}; inside steps use tap {text} (the label), never ids, because the screen changes between them.\n" +
            "Actions:\n" +
            "tap {id} - tap element by number (best), or {x,y} for a spot, or {text} to tap by visible label\n" +
            "long_press {id} | {x,y}\n" +
            "type {text, id?, submit?} - type into the focused field (or the field id); submit:true presses Enter/Search after\n" +
            "scroll {direction: up|down|left|right} - scroll the content\n" +
            "scroll_to_find {text} - keep scrolling until that text is visible\n" +
            "swipe {x1,y1,x2,y2}\n" +
            "system {name: back|home|recents|notifications|quick_settings|power_menu|lock|screenshot}\n" +
            "open_app {name}\n" +
            "open_settings {page} - open a Settings page by name, e.g. \"wifi\", \"default apps\", \"battery\", \"accessibility\"\n" +
            "settings_search {query} - open Settings and type the query into its search box (use when you don't know where an option is)\n" +
            "intent {intent_action, uri?, package?} - start any Android intent, e.g. {\"action\":\"intent\",\"intent_action\":\"android.settings.SOUND_SETTINGS\"}; intent_action is the Android action string\n" +
            "shell {command} - run a shell command with system access (Shizuku/root). Risky commands are confirmed with the user automatically.\n" +
            "wait {seconds} - up to 8\n" +
            "answer {text} - the goal was a question about the screen: say the answer and finish\n" +
            "done {summary} - the goal is complete (one short spoken sentence, in the user's language)\n" +
            "fail {reason} - it can't be done (one short spoken sentence)\n" +
            "Rules: if the user message lists KNOWN SETTINGS ROUTES, follow the best one first (open its first page, then tap down the labels), and for an option that is a control just bring it into view unless asked to change it. Prefer direct routes (open_settings, intent, shell, open_app) over long tapping. If an option is not where you expected, don't guess blindly: use settings_search or go back and look at the screen again. " +
            "After a tap look at whether the screen changed as expected; if you are on the wrong screen, press back or take another route. Never repeat the same failing action more than twice. " +
            "Turning something on/off: first work out what the control is. A switch or checkbox in the row: tap the SWITCH itself (the element marked checkable), not the text. A row with no switch usually opens a page (the switch is inside) or a list/dialog (pick On/Off, Enable/Disable). A round or square option: tap the option. Settings use different names for the same thing (dark mode = dark theme, screen timeout = display timeout = sleep, hotspot = tethering), so match by meaning. Never say done until the screen shows the new state. If the user taps the floating blob the job is stopped; do not restart it. " +
            "Check results: for a switch, make sure its state ended up ON/OFF as wanted. Never press pay, buy, order, confirm-payment or send-money buttons; finish with done and tell the user what is left. " +
            "Keep the user's language for done/fail/answer texts. Android tips: Settings has a search box at the top; Developer options are under System; quick toggles live in quick_settings; Nothing OS keeps Wi-Fi under Network & internet and default apps under Apps."

    private fun parse(reply: String): JSONObject? = runCatching {
        val a = reply.indexOf('{'); val b = reply.lastIndexOf('}')
        if (a < 0 || b <= a) null else JSONObject(reply.substring(a, b + 1))
    }.getOrNull()

    private fun describe(o: JSONObject): String = when (o.optString("action")) {
        "tap" -> "tap " + (o.opt("id")?.let { "#$it" } ?: o.optString("text").ifBlank { "${o.optInt("x")},${o.optInt("y")}" })
        "type" -> "type '" + o.optString("text").take(24) + "'"
        "scroll" -> "scroll " + o.optString("direction")
        "scroll_to_find" -> "scroll to find '" + o.optString("text") + "'"
        "open_app" -> "open " + o.optString("name")
        "open_settings" -> "open settings: " + o.optString("page")
        "settings_search" -> "search settings: " + o.optString("query")
        "system" -> o.optString("name")
        "shell" -> "run: " + o.optString("command").take(40)
        else -> o.optString("action")
    }

    private fun friendly(o: JSONObject, e: El?): String = when (o.optString("action")) {
        "tap" -> "Tapping " + (e?.label?.ifBlank { null } ?: o.optString("text").ifBlank { "the screen" }) + "…"
        "type" -> "Typing…"
        "scroll", "scroll_to_find" -> "Scrolling…"
        "open_app" -> "Opening " + o.optString("name") + "…"
        "open_settings", "settings_search" -> "Looking in Settings…"
        "system" -> "Going " + o.optString("name").replace('_', ' ') + "…"
        "shell" -> "Running a command…"
        else -> "Working on it…"
    }

    private val trail = ArrayList<String>()
    private var lastTitle = ""

    /** After an action: wait for the screen to react and go quiet (usually 150-350 ms), instead of a fixed sleep. */
    private suspend fun settleAfter(svc: NothingAccess, since: Long = svc.eventCount) {
        svc.awaitSettled(since = since, maxMs = 1600, quietMs = 140, firstEventMs = 450)
    }

    private fun doneText(e: com.demon.nothingassistant.action.SettingsMap.Entry): String =
        if (e.control && e.path.size > 1) "Here's ${e.name}, under ${e.path.dropLast(1).joinToString(" › ") { it.first() }}." else "Opened ${e.name}."

    /**
     * Follows the settings map with no AI: open the nearest page by intent, then tap down the labels. A control (switch, choice) is brought
     * into view, not pressed. Null when it couldn't be followed, and the AI takes over with the map as a hint.
     */
    private suspend fun followRoute(m: com.demon.nothingassistant.action.SettingsMap.Match): ActionResult? {
        val e = m.entry
        AppLog.d("aiagent", "settings route: ${e.crumbs} (score ${m.score})")
        com.demon.nothingassistant.service.WindowAnchor.hold(ctx, 60_000L)
        progress("Opening Settings…")
        val byIntent = e.action != null && e.depth > 0 && runCatching { ctx.also { com.demon.nothingassistant.access.markAction() }.startActivity(Intent(e.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!byIntent) runCatching { ctx.also { com.demon.nothingassistant.access.markAction() }.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
        settle(if (byIntent) 900L else 1100L)
        trail += "opening Settings"
        val from = if (byIntent) e.depth else 0
        val rest = e.path.drop(from)
        if (rest.isEmpty()) return ActionResult.Success(doneText(e))
        val svc = NothingAccess.instance
            ?: return ActionResult.Success("I opened " + (e.path.getOrNull(from - 1)?.first() ?: "Settings") + ". Screen control is off, so I can't go further. Look for " + rest.joinToString(" › ") { it.first() } + ".")
        for ((i, alts) in rest.withIndex()) {
            val last = i == rest.size - 1
            progress(if (last && e.control) "Finding ${alts.first()}…" else "Opening ${alts.first()}…")
            trail += (if (last && e.control) "finding " else "opening ") + alts.first()
            val node = svc.scrollToFind(alts, 10) ?: return searchRoute(svc, e)
            if (last && e.control) break
            val c0 = svc.eventCount
            if (!svc.clickSure(node)) return searchRoute(svc, e)
            settleAfter(svc, c0)
        }
        return ActionResult.Success(doneText(e))
    }

    /** The map's path didn't match this phone's menus: let Settings' own search find it. */
    private suspend fun searchRoute(svc: NothingAccess, e: com.demon.nothingassistant.action.SettingsMap.Entry): ActionResult? {
        progress("Searching Settings for ${e.name}…")
        trail += "searching Settings for ${e.name}"
        val o = JSONObject().put("action", "settings_search").put("query", e.name)
        val r = perform(o, "settings_search", null, Seen("", emptyList(), "", "", 0), svc)
        if (r.note.contains("no search box") || r.note.contains("couldn't")) return null
        val seen = look(svc)
        val hit = seen.els.filter { it.kind != "field" && !pay.containsMatchIn(it.label) }
            .map { it to Targeting.score(e.name, it.label) }.filter { it.second >= 64 }.maxByOrNull { it.second }?.first ?: return null
        val c1 = svc.eventCount
        val ok = if (hit.cand != null) svc.clickSure(hit.cand.node) else svc.tapAt(hit.x.toFloat(), hit.y.toFloat())
        if (!ok) return null
        settleAfter(svc, c1)
        return ActionResult.Success(doneText(e))
    }

    suspend fun run(goalRaw: String): ActionResult {
        var goal = goalRaw.trim()
        Regex("^\\[ok:(.+?)]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(goal)?.let { approved += it.groupValues[1].lowercase(); goal = it.groupValues[2].trim() }
        trail.clear(); lastTitle = ""
        // A known Settings option: go straight there by the map. No AI, no waiting.
        com.demon.nothingassistant.action.SettingsMap.navGoal(goal)?.let { m -> followRoute(m)?.let { return it } }
        val b = brain()
        if (b == null || !b.configured()) return ActionResult.Failure("To work through the screen I need the AI turned on. Kilo is free and needs no key: switch it on in AI settings.")
        val hist = ArrayList<String>()
        val started = System.currentTimeMillis()
        var sameCount = 0
        var lastKey = ""
        var noImage = false
        var lastSig = 0
        var lastChangedNot = false

        com.demon.nothingassistant.service.WindowAnchor.hold(ctx, 120_000L)
        val mapHint = com.demon.nothingassistant.action.SettingsMap.hints(goal)
        for (step in 1..22) {
            if (System.currentTimeMillis() - started > 150_000) return ActionResult.Failure("I worked on it for a while and stopped. " + recap(hist))
            val svc = NothingAccess.instance
            progress(if (step == 1) "Reading the screen…" else "Thinking about the next step…")
            val now = look(svc)
            lastTitle = now.title
            val needLook = step == 1 || now.els.size < 5 || lastChangedNot
            val img = if (!noImage && needLook && vision() && svc != null) runCatching { Ocr.screenJpeg(svc, 720) }.getOrNull() else null
            val q = "GOAL: $goal\nHISTORY:\n" + (if (hist.isEmpty()) "(nothing yet)" else hist.takeLast(8).joinToString("\n")) + "\n\nSCREEN NOW:\n" + now.text + mapHint + com.demon.nothingassistant.ai.Mem.systemBlock(goal)
            var reply: String? = null
            var lastErr = ""
            for (attempt in 1..4) {
                val useImg = if (attempt <= 2) img else null
                val r = b.ask(emptyList(), q, system(), useImg, big = true, fast = true)
                reply = r.getOrNull()
                if (reply != null) break
                lastErr = r.exceptionOrNull()?.message.orEmpty()
                if (useImg != null && attempt == 2) noImage = true
                AppLog.d("aiagent", "ask failed (attempt $attempt): $lastErr")
                if (lastErr.contains("key was rejected") || lastErr.contains("No AI provider") || lastErr.contains("limit is used up")) break
                progress(if (lastErr.contains("rate limited")) "The AI needs a breath…" else "Asking the AI again…")
                delay(if (lastErr.contains("rate limited")) 6000L else 1200L * attempt)
            }
            if (reply == null) return ActionResult.Failure(friendlyAiError(lastErr) + " " + recap(hist))
            val o0 = parse(reply)
            if (o0 == null) { hist += "$step. (your reply was not valid JSON, answer with one JSON object)"; continue }
            val batch: List<JSONObject> = o0.optJSONArray("steps")?.let { arr ->
                (0 until minOf(arr.length(), 4)).mapNotNull { arr.optJSONObject(it) }
            }?.takeIf { it.isNotEmpty() } ?: listOf(o0)

            for ((bi, o) in batch.withIndex()) {
                val here = if (bi == 0) now else look(NothingAccess.instance)
                val svcNow = NothingAccess.instance
                val action = o.optString("action")
                AppLog.d("aiagent", "step $step.${bi + 1}: ${describe(o)}  // ${o.optString("thought").take(80)}")

                val key = describe(o)
                if (key == lastKey && here.sig == lastSig) sameCount++ else sameCount = 0
                lastKey = key; lastSig = here.sig
                if (sameCount >= 2) { hist += "$step. ${describe(o)} -> REPEATED with no change. Use a different approach (scroll, settings_search, another element, back)."; if (sameCount >= 4) return ActionResult.Failure("I got stuck and stopped. " + recap(hist)); break }

                val el = if (action == "tap" || action == "long_press") o.opt("id")?.toString()?.toIntOrNull()?.let { id -> here.els.firstOrNull { it.id == id } } else null
                progress("$step · " + friendly(o, el))
                trail += friendly(o, el).removeSuffix("…").replaceFirstChar { it.lowercase() }

                when (action) {
                    "done" -> {
                        if (hist.isNotEmpty()) com.demon.nothingassistant.ai.Mem.learnHow("commands", "\"${goal.take(60)}\" was done by: " + hist.takeLast(4).joinToString(" > ") { it.substringAfter(". ").substringBefore(" ->").take(40) })
                        return ActionResult.Success(o.optString("summary").ifBlank { "Done." })
                    }
                    "answer" -> return ActionResult.Success(o.optString("text").ifBlank { "I couldn't tell." })
                    "fail" -> return ActionResult.Failure(o.optString("reason").ifBlank { "I couldn't do that." })
                }
                val out = perform(o, action, el, here, svcNow)
                if (out.terminal != null) return out.terminal
                // Let the screen settle (quick polling), then say what changed so the AI can judge.
                if (svcNow != null) svcNow.awaitSettled(svcNow.actMark, maxMs = 1100, quietMs = 100, firstEventMs = 300) else delay(220)
                val after = svcNow?.signature() ?: 0
                val title2 = svcNow?.topTitle().orEmpty()
                val changed = svcNow != null && after != here.sig
                lastChangedNot = svcNow != null && !changed
                hist += "$step. ${describe(o)}${if (o.optString("thought").isNotBlank()) " (" + o.optString("thought").take(60) + ")" else ""} -> ${out.note}; " +
                    (if (svcNow == null) "" else if (changed) "screen changed" + (if (title2 != here.title && title2.isNotBlank()) " to '$title2'" else "") else "screen did NOT change")
                // A step that failed or changed nothing ends the batch: the AI must look again before going on.
                if (out.note.contains("failed") || out.note.contains("no element") || out.note.contains("not found") || lastChangedNot) break
            }
        }
        return ActionResult.Failure("I couldn't finish that one. " + recap(hist))
    }

    private fun friendlyAiError(e: String): String = when {
        e.contains("rate limited") -> "The free AI is busy right now (rate limit). Give it a minute and ask again."
        e.contains("took too long") -> "The AI is responding too slowly on this network. Try again."
        e.contains("No internet") || e.contains("Network problem") -> "I couldn't reach the AI. Check the internet connection."
        e.contains("key was rejected") -> "The AI key was rejected. Check it in AI settings."
        e.contains("limit is used up") -> "The free AI limit is used up for now."
        e.isNotBlank() -> "The AI had a problem: " + e.take(90)
        else -> "The AI didn't answer."
    }

    private fun recap(h: List<String>): String {
        if (trail.isEmpty()) return ""
        return "I got as far as " + trail.takeLast(3).joinToString(", then ") + (if (lastTitle.isNotBlank()) ", and I'm on '$lastTitle' now." else ".")
    }

    private class Out(val note: String, val terminal: ActionResult? = null)

    private suspend fun perform(o: JSONObject, action: String, el: El?, now: Seen, svc: NothingAccess?): Out {
        suspend fun needSvc(): NothingAccess? = svc
        when (action) {
            "tap", "long_press" -> {
                val s = needSvc() ?: return Out("screen control is off")
                var target = el
                var x = o.optInt("x", -1); var y = o.optInt("y", -1)
                val txt = o.optString("text")
                if (target == null && txt.isNotBlank()) {
                    target = now.els.map { it to Targeting.score(txt, it.label) }.filter { it.second >= 64 }.maxByOrNull { it.second }?.first
                    if (target == null) return Out("no element matches '$txt'")
                }
                val label = target?.label.orEmpty()
                if (label.isNotBlank()) {
                    if (pay.containsMatchIn(label)) return Out("stopped before '$label'", ActionResult.Success("I got as far as the '$label' button and stopped. Press it yourself when you're ready."))
                    if (danger.containsMatchIn(label) && label.lowercase() !in approved) {
                        return Out("needs confirmation", ActionResult.Confirm("Press '$label'?", "This looks like it deletes or resets something.", "This will press $label. Is that okay?", Command.Task("[ok:$label] " + "continue the task and press $label"), "Okay, I won't."))
                    }
                }
                if (action == "long_press") {
                    val n = target?.cand?.node
                    val ok = if (n != null) s.longClick(n) else (x >= 0 && s.holdAt(x.toFloat(), y.toFloat(), 800))
                    return Out(if (ok) "long-pressed" else "long press failed")
                }
                if (target != null) {
                    val c = target.cand
                    val ok = if (c != null) s.clickSure(c.node) else s.tapAt(target.x.toFloat(), target.y.toFloat()).also { settle(300) }
                    return Out(if (ok) "tapped '${target.label}'" else "tap on '${target.label}' failed")
                }
                if (x >= 0 && y >= 0) { val ok = s.tapAt(x.toFloat(), y.toFloat()); settle(300); return Out(if (ok) "tapped $x,$y" else "tap failed") }
                return Out("tap needs an id, text or x,y")
            }
            "type" -> {
                val s = needSvc() ?: return Out("screen control is off")
                val text = o.optString("text")
                el?.let { }
                o.opt("id")?.toString()?.toIntOrNull()?.let { id -> now.els.firstOrNull { it.id == id }?.let { f -> f.cand?.let { s.click(it.node) } ?: s.tapAt(f.x.toFloat(), f.y.toFloat()); settle(350) } }
                val r = exec(Command.UiType(text))
                if (o.optBoolean("submit", false)) { settle(250); s.imeEnter() }
                return Out(if (r is ActionResult.Failure) "typing failed: ${r.message.take(60)}" else "typed '${text.take(24)}'")
            }
            "scroll" -> {
                val d = o.optString("direction", "down").lowercase()
                val r = exec(Command.UiScrollEx(d))
                return Out(if (r is ActionResult.Failure) "could not scroll $d (${r.message.take(50)})" else "scrolled $d")
            }
            "scroll_to_find" -> {
                val s = needSvc() ?: return Out("screen control is off")
                val t = o.optString("text")
                val n = s.scrollToFind(listOf(t), 14)
                return Out(if (n != null) "found '$t' on screen" else "'$t' not found after scrolling")
            }
            "swipe" -> {
                val s = needSvc() ?: return Out("screen control is off")
                val ok = s.swipeXY(o.optDouble("x1").toFloat(), o.optDouble("y1").toFloat(), o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat())
                return Out(if (ok) "swiped" else "swipe failed")
            }
            "system" -> {
                val s = needSvc() ?: return Out("screen control is off")
                val ok = s.globalByName(o.optString("name"))
                return Out(if (ok) "pressed ${o.optString("name")}" else "couldn't press ${o.optString("name")}")
            }
            "open_app" -> {
                val r = exec(Command.OpenApp(o.optString("name")))
                if (r is ActionResult.Confirm) return Out("needs the user to choose", r)
                if (r is ActionResult.Failure) return Out("could not open: ${r.message.take(60)}")
                settle(1200)
                return Out("opened ${o.optString("name")}")
            }
            "open_settings" -> {
                val r = exec(Command.OpenSetting(o.optString("page")))
                if (r is ActionResult.Confirm) return Out("needs the user to choose", r)
                if (r is ActionResult.Failure) return Out("no such settings page (${r.message.take(60)}); try settings_search")
                settle(900)
                return Out("opened settings page '${o.optString("page")}'")
            }
            "settings_search" -> {
                val s = needSvc() ?: return Out("screen control is off")
                runCatching { ctx.also { com.demon.nothingassistant.access.markAction() }.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
                settle(1100)
                val t = s.findSearchTrigger() ?: return Out("opened Settings but found no search box")
                if (!t.second) { s.click(t.first); settle(700) }
                val ok = s.setText(o.optString("query"))
                settle(900)
                return Out(if (ok) "typed '${o.optString("query")}' into the Settings search; results are listed" else "couldn't type into the search box")
            }
            "intent" -> {
                val act = o.optString("intent_action").ifBlank { o.optString("name") }.ifBlank { o.optString("intent") }
                if (act.isBlank()) return Out("intent needs an intent_action")
                val i = Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                o.optString("uri").takeIf { it.isNotBlank() }?.let { i.data = Uri.parse(it) }
                o.optString("package").takeIf { it.isNotBlank() }?.let { i.setPackage(it) }
                val ok = runCatching { ctx.also { com.demon.nothingassistant.access.markAction() }.startActivity(i) }.isSuccess
                settle(900)
                return Out(if (ok) "started $act" else "that intent isn't available")
            }
            "shell" -> {
                val r = exec(Command.Priv("SHELL", o.optString("command")))
                return when (r) {
                    is ActionResult.Confirm -> Out("needs confirmation", r)
                    is ActionResult.Failure -> Out("failed: ${r.message.take(120)}")
                    else -> Out("ok: " + ((r as? ActionResult.Success)?.message ?: "").take(160))
                }
            }
            "wait" -> { delay((o.optInt("seconds", 2).coerceIn(1, 8)) * 1000L); return Out("waited") }
        }
        return Out("unknown action '$action'")
    }
}
