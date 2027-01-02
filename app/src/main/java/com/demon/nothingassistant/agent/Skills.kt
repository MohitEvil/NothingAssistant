package com.demon.nothingassistant.agent

import android.content.Context
import com.demon.nothingassistant.action.Matcher
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.intent.Command
import org.json.JSONArray
import org.json.JSONObject

/**
 * Self-learning memory of what worked. When Needle 3 or your cloud AI turns a sentence into a plan and the plan succeeds,
 * the plan is saved against that sentence. Next time the same (or nearly the same) sentence is replayed straight away,
 * offline, with no model. A saved plan that fails twice is forgotten. Nothing leaves the phone; "forget skills" clears it.
 */
object Skills {
    private class Skill(var pattern: String, var calls: String, var uses: Int, var fails: Int, var ts: Long)

    private var sp: android.content.SharedPreferences? = null
    private val list = ArrayList<Skill>()
    /** Sentences whose saved plan was dropped because the person asked again: not learned again for an hour. */
    private val banned = HashMap<String, Long>()
    private var lastPat: String? = null
    private var lastAt = 0L

    fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("skills", Context.MODE_PRIVATE)
        runCatching {
            val arr = JSONArray(sp!!.getString("v1", "[]"))
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { list.add(Skill(it.getString("p"), it.getString("c"), it.optInt("u", 1), it.optInt("f", 0), it.optLong("t"))) }
        }
        // Clean out shortcuts saved by an older build that don't match what the sentence says ("screen time out" -> timer).
        val before = list.size
        list.removeAll { s ->
            // (Saved wording loses Hindi vowel signs, so only plain Latin sentences are judged by their words.)
            (s.pattern.all { it.code < 128 } && !com.demon.nothingassistant.intent.Habits.looksLikeOrder(s.pattern)) ||
                runCatching { Tools.toPlan(JSONArray(s.calls))?.let { !PlanGuard.ok(s.pattern, it) || lostSteps(s.pattern, it) } ?: false }.getOrDefault(false)
        }
        if (list.size != before) { AppLog.d("skills", "removed ${before - list.size} saved shortcut(s) that didn't match their sentence"); save() }
    }

    @Synchronized private fun save() {
        val arr = JSONArray()
        for (s in list) arr.put(JSONObject().put("p", s.pattern).put("c", s.calls).put("u", s.uses).put("f", s.fails).put("t", s.ts))
        sp?.edit()?.putString("v1", arr.toString())?.apply()
    }

    private fun norm(t: String) = t.lowercase().replace(Regex("^(?:hey |ok |okay |please |can you |could you |would you )+"), "")
        .replace(Regex("[^\\p{L}\\p{N} ]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** "open youtube and play first video" saved as just "open youtube": the plan does less than was asked. */
    private fun lostSteps(text: String, plan: Command) =
        plan !is Command.Task && (if (plan is Command.Chain) plan.steps.size else 1) < com.demon.nothingassistant.intent.Chain.clauses(text)

    private fun numbers(t: String) = Regex("\\d+").findAll(t).map { it.value }.toList()

    /** A saved plan for this sentence, as JSON calls, or null. Needs the same numbers and a close wording. */
    @Synchronized fun find(text: String): Pair<String, JSONArray>? {
        val n = norm(text)
        if (n.length < 6) return null
        var best: Skill? = null
        var bestScore = 0.0
        for (s in list) {
            if (s.fails >= 2) continue
            if (numbers(s.pattern) != numbers(n)) continue
            val sc = if (s.pattern == n) 1.0 else Matcher.jaroWinkler(s.pattern, n) * 0.5 + Matcher.levenshteinRatio(s.pattern, n) * 0.5
            if (sc > bestScore) { best = s; bestScore = sc }
        }
        val b = best ?: return null
        if (bestScore < 0.93) return null
        val calls = runCatching { JSONArray(b.calls) }.getOrNull() ?: return null
        // A saved plan must still be backed by the words said now.
        if (runCatching { Tools.toPlan(calls)?.let { !PlanGuard.ok(text, it) } ?: false }.getOrDefault(false)) { list.remove(b); save(); return null }
        lastPat = b.pattern; lastAt = System.currentTimeMillis()
        return b.pattern to calls
    }

    /** Remember a plan that worked. Only multi-step or non-trivial plans are worth keeping. */
    @Synchronized fun learn(text: String, calls: JSONArray?) {
        if (calls == null || calls.length() == 0) return
        val n = norm(text)
        if (n.length < 6) return
        if ((banned[n] ?: 0L) > System.currentTimeMillis()) return
        // Only orders are worth replaying: not talk, not a mishearing, not a question whose answer changes by the hour.
        val habits = com.demon.nothingassistant.intent.Habits
        if (!habits.looksLikeOrder(text) || habits.topic(habits.plain(text)) != null) return
        // Only plans backed by what was said are worth keeping.
        if (runCatching { Tools.toPlan(calls)?.let { !PlanGuard.ok(text, it) || lostSteps(text, it) } ?: false }.getOrDefault(false)) return
        lastPat = n; lastAt = System.currentTimeMillis()
        val raw = calls.toString()
        val old = list.firstOrNull { it.pattern == n }
        if (old != null) { old.calls = raw; old.uses++; old.fails = 0; old.ts = System.currentTimeMillis() }
        else { list.add(Skill(n, raw, 1, 0, System.currentTimeMillis())); AppLog.d("skills", "learned '$n'") }
        while (list.size > 150) list.remove(list.minByOrNull { it.uses * 1_000_000_000L + it.ts })
        save()
    }

    @Synchronized fun failed(pattern: String) {
        list.firstOrNull { it.pattern == pattern }?.let { it.fails++; if (it.fails >= 2) list.remove(it); save() }
    }

    @Synchronized fun succeeded(pattern: String) { list.firstOrNull { it.pattern == pattern }?.let { it.uses++; it.fails = 0; it.ts = System.currentTimeMillis(); save() } }

    /**
     * Called for every sentence. Asking nearly the same thing again within a couple of minutes means the last attempt
     * didn't do what was wanted: its saved shortcut is dropped and not learned again for an hour.
     */
    @Synchronized fun noteUtterance(text: String) {
        val n = norm(text); val lp = lastPat ?: return
        if (n.length < 6 || System.currentTimeMillis() - lastAt > 150_000) return
        val sim = if (lp == n) 1.0 else Matcher.jaroWinkler(lp, n) * 0.5 + Matcher.levenshteinRatio(lp, n) * 0.5
        if (sim >= 0.72) {
            list.firstOrNull { it.pattern == lp }?.let { list.remove(it); save(); AppLog.d("skills", "dropped '$lp': asked again, so it wasn't right") }
            banned[lp] = System.currentTimeMillis() + 3_600_000L
            banned[n] = System.currentTimeMillis() + 3_600_000L
            lastPat = null
        }
    }

    @Synchronized fun clear() { list.clear(); save() }
    @Synchronized fun count() = list.size

    fun toCommand(calls: JSONArray): Command? = Tools.toPlan(calls)
}
