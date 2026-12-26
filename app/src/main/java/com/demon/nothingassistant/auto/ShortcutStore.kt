package com.demon.nothingassistant.auto

import android.content.Context

/** The saved shortcuts, name to command, kept on the phone. */
object ShortcutStore {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)

    fun all(ctx: Context): Map<String, String> = prefs(ctx).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun put(ctx: Context, name: String, command: String) { prefs(ctx).edit().putString(name, command).apply() }

    fun remove(ctx: Context, name: String): Boolean {
        val p = prefs(ctx)
        if (!p.contains(name)) return false
        p.edit().remove(name).apply()
        return true
    }
}
