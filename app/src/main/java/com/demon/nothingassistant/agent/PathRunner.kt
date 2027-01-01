package com.demon.nothingassistant.agent

import android.content.Context
import android.content.Intent
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.access.settle
import com.demon.nothingassistant.action.Targeting
import com.demon.nothingassistant.debug.AppLog
import kotlinx.coroutines.delay

/**
 * Walks a written path through the screen: find the name, scroll if need be, press it, next. No model is asked on the way,
 * so a five step job takes a few seconds. A level the phone doesn't have is skipped when the one after it is already there.
 */
class PathRunner(
    private val ctx: Context,
    private val openApp: suspend (String) -> Boolean,
    private val progress: (String) -> Unit
) {
    sealed class End {
        /** Every step was pressed, or the goal was reached on the way. */
        class Done(val checked: Boolean) : End()
        class Stuck(val why: String, val at: Int) : End()
        /** A button that spends, deletes or sends: the person decides. */
        class Risky(val label: String, val why: String) : End()
    }

    suspend fun run(goal: String, steps: List<Step>, reached: (() -> Boolean)?): End {
        val svc = NothingAccess.instance ?: return End.Stuck("Screen control is off.", 0)
        if (reached?.invoke() == true) return End.Done(true)
        if (steps.firstOrNull()?.kind.let { it != Step.Kind.SETTINGS && it != Step.Kind.APP }) openSettings()
        var i = 0
        while (i < steps.size) {
            if (reached?.invoke() == true) return End.Done(true)
            val step = steps[i]
            when (step.kind) {
                Step.Kind.SETTINGS -> { openSettings(); i++; continue }
                Step.Kind.APP -> {
                    progress("Opening ${step.target}…")
                    if (!openApp(step.target)) return End.Stuck("I couldn't open ${step.target}.", i)
                    settle(900); i++; continue
                }
                Step.Kind.USER -> return End.Stuck("The next part needs your PIN or password.", i)
                else -> Unit
            }
            progress(if (step.kind == Step.Kind.TAP) "Tapping ${step.target}…" else "Switching ${step.target}…")
            val hit = seek(svc, step.target)
            if (hit == null) {
                // Guides often name a level that this phone leaves out.
                val later = (i + 1..minOf(i + 2, steps.lastIndex)).firstOrNull { steps[it].target.isNotEmpty() && look(svc, steps[it].target) != null }
                AppLog.d("guide", "'${step.target}' not found" + if (later != null) ", carrying on at '${steps[later].target}'" else "")
                if (later != null) { i = later; continue }
                return End.Stuck("I couldn't find “${step.target}” on this screen.", i)
            }
            val verdict = RiskGate.judge(hit.label, "", goal, emptySet(), svc.frontPackage(), "")
            if (verdict is RiskGate.Verdict.Stop) return End.Risky(hit.label, verdict.why)
            if (verdict is RiskGate.Verdict.Ask) return End.Risky(hit.label, verdict.why)
            AppLog.d("guide", "step ${i + 1}: ${step.kind} '${hit.label.take(30)}'" + if (step.times > 1) " ×${step.times}" else "")
            when {
                step.kind == Step.Kind.ON || step.kind == Step.Kind.OFF -> {
                    val want = step.kind == Step.Kind.ON
                    val state = svc.switchState(hit.node)
                    if (state != want) {
                        svc.clickSure(hit.node)
                        // A page of its own holds the switch: the row only opened it.
                        if (state == null) svc.waitFind(listOf("Use ${step.target}"), 700)?.let { if (svc.switchState(it) != want) svc.clickSure(it) }
                        if (want) svc.waitFind(listOf("OK", "Allow"), 500)?.let { svc.click(it) }
                        settle(300)
                    }
                }
                step.times > 1 -> repeat(step.times) { svc.click(hit.node); delay(120) }
                else -> svc.clickSure(hit.node)
            }
            settle(250)
            // Android asks once more before it disables an app.
            if (step.kind == Step.Kind.TAP && step.target.startsWith("Disable", true) && disabling.containsMatchIn(goal)) {
                svc.waitFind(listOf("Disable app"), 700)?.let { svc.click(it); settle(400) }
            }
            if (svc.focusedPassword()) return End.Stuck("Enter your PIN, then say continue.", i)
            i++
        }
        if (reached == null) return End.Done(false)
        repeat(12) { if (reached()) return End.Done(true); delay(150) }
        return End.Stuck("I went through the steps, but it hasn't changed.", steps.size)
    }

    private val disabling = Regex("\\bdisabl|\\b(?:turn|switch) off\\b|\\bband\\b", RegexOption.IGNORE_CASE)

    private suspend fun openSettings() {
        runCatching {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        settle(900)
    }

    /** The best thing on screen with this name, or null. A single word must match it whole. */
    private fun look(svc: NothingAccess, target: String): NothingAccess.Cand? {
        val need = if (target.trim().contains(' ')) 86 else 96
        var best: NothingAccess.Cand? = null
        var top = 0
        for (c in svc.candidates()) {
            if (c.editable) continue
            val name = c.label.substringBefore(" · ")
            var score = Steps.match(target, name)
            if (score < need && need == 86) Targeting.score(target, name).let { if (it >= 92) score = it }
            if (score < need) continue
            // Among equals, the one that can be pressed: a row, not the page title that says the same.
            val weight = score * 2 + if (c.clickable) 1 else 0
            if (weight > top) { top = weight; best = c }
        }
        return best
    }

    private suspend fun seek(svc: NothingAccess, target: String): NothingAccess.Cand? {
        // A page that has just opened fills in over a moment.
        val end = System.currentTimeMillis() + 1500
        while (true) {
            look(svc, target)?.let { return it }
            if (System.currentTimeMillis() >= end) break
            svc.awaitChange(svc.eventCount, 200)
        }
        for (dir in listOf("down", "up")) {
            var scrolls = 0
            while (scrolls++ < 24 && svc.canScroll()) {
                val before = svc.signature()
                svc.scrollDir(dir)
                settle(280)
                look(svc, target)?.let { return it }
                if (svc.signature() == before) break
            }
        }
        return null
    }
}
