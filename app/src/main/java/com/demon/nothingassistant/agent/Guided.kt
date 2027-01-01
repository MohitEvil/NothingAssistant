package com.demon.nothingassistant.agent

import android.content.Context
import com.demon.nothingassistant.NothingApp
import com.demon.nothingassistant.action.ActionResult
import com.demon.nothingassistant.action.WebInfo
import com.demon.nothingassistant.ai.Brain
import com.demon.nothingassistant.ai.DeviceInfo
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.intent.GuidePhrases
import com.demon.nothingassistant.service.WindowAnchor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A phone task done from written instructions: ask for the steps for this exact phone, then follow them.
 * The user's own AI (when it is on), the free keyless one and a web search are asked at the same time.
 * Only the request and the phone model are sent: never the screen, the chat history or saved memory.
 */
class Guided(
    private val ctx: Context,
    private val brain: () -> Brain?,
    private val openApp: suspend (String) -> Boolean,
    private val progress: (String) -> Unit
) {
    /** [result] is final when not null. Otherwise [path] is what was found, for the agent to lean on. */
    class Outcome(val result: ActionResult?, val path: String? = null, val note: String? = null)

    private class Found(val steps: List<Step>, val from: String)

    private val saved by lazy { ctx.getSharedPreferences("guides", Context.MODE_PRIVATE) }
    private val settings get() = (ctx.applicationContext as NothingApp).settings

    fun applies(goal: String): Boolean = settings.guideOnline && GuidePhrases.task(goal)

    suspend fun run(goal: String): Outcome {
        val check = GoalCheck.of(ctx, goal)
        if (check?.reached?.invoke() == true) return Outcome(ActionResult.Success(check.done))
        val key = key(goal)
        progress("Looking up the steps…")
        val found = saved.getString(key, null)?.let { Steps.decode(it) }?.takeIf { it.isNotEmpty() }?.let { Found(it, "saved") }
            ?: fetch(goal)
            ?: return Outcome(null, note = "I couldn't get the steps for that. Check the internet, or tell me where to tap.")
        val path = Steps.show(found.steps)
        AppLog.d("guide", "from ${found.from}: $path")
        WindowAnchor.hold(ctx, 60_000L)
        return when (val end = PathRunner(ctx, openApp, progress).run(goal, found.steps, check?.reached)) {
            is PathRunner.End.Done -> {
                if (end.checked) saved.edit().putString(key, Steps.encode(found.steps)).apply()
                // Without a way to read the result off the phone, say what was done, not that it worked.
                Outcome(ActionResult.Success(check?.done?.takeIf { end.checked } ?: "I went through $path. Have a look that it's how you wanted."))
            }
            is PathRunner.End.Risky -> {
                saved.edit().remove(key).apply()
                Outcome(ActionResult.Success("I stopped before “${end.label.take(40)}”. ${end.why} Press it yourself if that's what you want."))
            }
            is PathRunner.End.Stuck -> {
                saved.edit().remove(key).apply()
                AppLog.d("guide", "stuck at ${end.at + 1}: ${end.why}")
                Outcome(null, path, "${end.why} The steps are: $path.")
            }
        }
    }

    private fun key(goal: String) = goal.lowercase().replace(Regex("^(?:(?:please|hey|can you|could you)\\s+)+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private val filler = setOf("the", "a", "my", "turn", "switch", "on", "off", "enable", "disable", "set", "change", "to", "please", "phone", "settings", "setting", "add", "remove")

    private fun usable(goal: String, text: String, fromWeb: Boolean): List<Step>? {
        val steps = Steps.parse(text)
        if (steps.size < 2 || !Steps.safe(goal, steps)) return null
        // A path picked off a web page must at least be about the thing asked for.
        if (fromWeb) {
            val path = Steps.show(steps).lowercase()
            if (key(goal).split(' ').filter { it.length > 2 && it !in filler }.none { it.removeSuffix("s") in path }) return null
        }
        return steps
    }

    private suspend fun fetch(goal: String): Found? {
        val phone = "${DeviceInfo.name}, ${DeviceInfo.android}" + if (android.os.Build.MANUFACTURER.equals("nothing", true)) ", Nothing OS" else ""
        val system = "You give tap-by-tap instructions for one exact phone. Reply with only a numbered list, one action per line, using the labels " +
            "shown on screen. Begin with 'Open Settings' or 'Open <app name>'. Use only 'Tap X', 'Turn on X' and 'Turn off X'. No explanations, warnings or other text."
        val question = "On $phone: $goal"
        val b = brain()
        val asks = ArrayList<Pair<String, suspend () -> List<Step>?>>()
        if (b != null && b.configured()) asks.add("your AI" to suspend { b.ask(emptyList(), question, system, fast = true).getOrNull()?.let { usable(goal, it, false) } })
        if (b != null) asks.add("free AI" to suspend { b.askFree(question, system).getOrNull()?.let { usable(goal, it, false) } })
        asks.add("web" to suspend {
            WebInfo.instructions("how to $goal ${DeviceInfo.name} Android ${android.os.Build.VERSION.RELEASE}").firstNotNullOfOrNull { usable(goal, it, true) }
        })

        // A scope of its own: a slow request that lost the race is left to finish by itself, never waited for.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val answers = Channel<Pair<String, List<Step>?>>(asks.size)
        for ((name, ask) in asks) scope.launch { answers.send(name to runCatching { ask() }.getOrNull()) }
        var won: Found? = null
        var web: Found? = null
        withTimeoutOrNull(9_000L) {
            var left = asks.size
            while (left-- > 0 && won == null) {
                val (name, steps) = answers.receive()
                if (steps == null) continue
                if (name == "web") web = Found(steps, name) else won = Found(steps, name)
            }
        }
        scope.cancel()
        return won ?: web
    }
}
