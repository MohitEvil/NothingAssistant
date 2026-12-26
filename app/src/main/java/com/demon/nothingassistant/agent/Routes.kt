package com.demon.nothingassistant.agent

import android.content.Context
import com.demon.nothingassistant.action.Matcher
import com.demon.nothingassistant.debug.AppLog
import org.json.JSONArray
import org.json.JSONObject

/**
 * Screen jobs that worked, kept on the phone so the next time they run straight away, with no AI and no thinking time.
 * Every replayed tap still has to find its button by name; if the app has changed, the route is dropped and the AI takes over.
 */
object Routes {
    class Route(val goal: String, val steps: List<RouteStep>, val pkg: String, val title: String, val summary: String, var ts: Long)

    private var sp: android.content.SharedPreferences? = null
    private val list = ArrayList<Route>()
    private val banned = HashMap<String, Long>()
    private var lastGoal: String? = null
    private var lastAt = 0L

    @Synchronized fun init(ctx: Context) {
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("routes", Context.MODE_PRIVATE)
        runCatching {
            val arr = JSONArray(sp!!.getString("v1", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val s = o.getJSONArray("s")
                val steps = (0 until s.length()).map { k -> s.getJSONObject(k).let { RouteStep(it.getString("a"), it.getString("v"), it.optString("w")) } }
                list.add(Route(o.getString("g"), steps, o.optString("p"), o.optString("t"), o.optString("m"), o.optLong("ts")))
            }
        }
    }

    private fun save() {
        val arr = JSONArray()
        for (r in list) {
            val s = JSONArray()
            for (step in r.steps) s.put(JSONObject().put("a", step.act).put("v", step.arg).put("w", step.want))
            arr.put(JSONObject().put("g", r.goal).put("s", s).put("p", r.pkg).put("t", r.title).put("m", r.summary).put("ts", r.ts))
        }
        sp?.edit()?.putString("v1", arr.toString())?.apply()
    }

    private fun norm(t: String) = t.lowercase().replace(Regex("^(?:hey |ok |okay |please |can you |could you |would you )+"), "")
        .replace(Regex("[^\\p{L}\\p{M}\\p{N} ]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun numbers(t: String) = Regex("\\d+").findAll(t).map { it.value }.toList()

    private fun alike(a: String, b: String) = if (a == b) 1.0 else Matcher.jaroWinkler(a, b) * 0.5 + Matcher.levenshteinRatio(a, b) * 0.5

    /** A saved route for this job: same numbers and very nearly the same words. */
    @Synchronized fun find(goal: String): Route? {
        val n = norm(goal)
        if (n.length < 6 || (banned[n] ?: 0L) > System.currentTimeMillis()) return null
        val best = list.filter { numbers(it.goal) == numbers(n) }.map { it to alike(it.goal, n) }.maxByOrNull { it.second } ?: return null
        if (best.second < 0.95) return null
        lastGoal = best.first.goal; lastAt = System.currentTimeMillis()
        return best.first
    }

    @Synchronized fun learn(goal: String, steps: List<RouteStep>, pkg: String, title: String, summary: String) {
        val n = norm(goal)
        if (n.length < 6 || (banned[n] ?: 0L) > System.currentTimeMillis()) return
        if (!RouteRules.keep(goal, steps)) return
        // A summary with numbers in it describes that one moment, so it is not repeated.
        val say = if (summary.any { it.isDigit() }) "Done." else summary.take(160)
        list.removeAll { it.goal == n }
        list.add(Route(n, steps.toList(), pkg, title, say, System.currentTimeMillis()))
        while (list.size > 80) list.remove(list.minByOrNull { it.ts })
        lastGoal = n; lastAt = System.currentTimeMillis()
        AppLog.d("routes", "saved '$n' (${steps.size} steps)")
        save()
    }

    @Synchronized fun drop(goal: String) {
        if (list.removeAll { it.goal == goal }) save()
    }

    /** Asking for the same thing again right away means it didn't work: forget it for an hour. */
    @Synchronized fun noteUtterance(text: String) {
        val n = norm(text)
        val last = lastGoal ?: return
        if (n.length < 6 || System.currentTimeMillis() - lastAt > 150_000) return
        if (alike(last, n) >= 0.8) {
            drop(last)
            banned[last] = System.currentTimeMillis() + 3_600_000L
            banned[n] = System.currentTimeMillis() + 3_600_000L
            lastGoal = null
        }
    }

    @Synchronized fun clear() { list.clear(); save() }
}
