package com.demon.nothingassistant.auto

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The last tasks that ran through other apps, with their steps. Kept in the app's private storage only. */
object ActivityStore {
    const val DONE = "done"
    const val FAILED = "failed"
    const val STOPPED = "stopped"
    const val WAITING = "waiting"
    private const val MAX = 40

    class Step(val text: String, val ms: Long)
    class Entry(val at: Long, val goal: String, val outcome: String, val ms: Long, val steps: List<Step>)

    /** Bumped on every change so an open screen refreshes. */
    var version by mutableIntStateOf(0)
        private set

    private var cache: List<Entry>? = null
    private val disk = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun file(ctx: Context) = File(ctx.filesDir, "activity.json")

    /** Newest first. */
    @Synchronized
    fun all(ctx: Context): List<Entry> = cache ?: read(ctx).also { cache = it }

    @Synchronized
    fun add(ctx: Context, entry: Entry) {
        save(ctx, (listOf(entry) + all(ctx)).take(MAX))
    }

    @Synchronized
    fun clear(ctx: Context) = save(ctx, emptyList())

    private fun save(ctx: Context, list: List<Entry>) {
        cache = list
        val app = ctx.applicationContext
        disk.execute { runCatching { file(app).writeText(encode(list)) } }
        version++
    }

    private fun read(ctx: Context): List<Entry> = runCatching {
        val f = file(ctx)
        if (!f.exists()) return@runCatching emptyList<Entry>()
        val a = JSONArray(f.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val s = o.optJSONArray("steps") ?: JSONArray()
            Entry(
                o.optLong("at"), o.optString("goal"), o.optString("outcome", DONE), o.optLong("ms"),
                (0 until s.length()).map { k -> s.getJSONObject(k).let { Step(it.optString("s"), it.optLong("ms")) } }
            )
        }
    }.getOrDefault(emptyList())

    private fun encode(list: List<Entry>): String = JSONArray().apply {
        list.forEach { e ->
            put(
                JSONObject().put("at", e.at).put("goal", e.goal).put("outcome", e.outcome).put("ms", e.ms)
                    .put("steps", JSONArray().apply { e.steps.forEach { put(JSONObject().put("s", it.text).put("ms", it.ms)) } })
            )
        }
    }.toString()
}
