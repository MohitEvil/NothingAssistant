package com.demon.nothingassistant.agent

import android.content.Context
import android.provider.Settings
import com.demon.nothingassistant.action.AppControl
import com.demon.nothingassistant.intent.AppOp
import com.demon.nothingassistant.intent.Command
import com.demon.nothingassistant.intent.IntentEngine

/** A goal whose outcome can be read off the phone, so nobody has to guess whether it worked. */
object GoalCheck {
    class Check(val done: String, val reached: () -> Boolean)

    fun of(ctx: Context, goal: String): Check? {
        val cmd = IntentEngine.parse(goal)
        val app: Pair<String, Boolean>? = when {
            cmd is Command.AppAction && cmd.op == AppOp.ENABLE -> cmd.name to true
            cmd is Command.AppAction && cmd.op == AppOp.DISABLE -> cmd.name to false
            cmd is Command.UiSwitch && cmd.appVerb && cmd.on != null -> cmd.label to cmd.on
            else -> null
        }
        if (app != null) {
            val (name, on) = app
            val apps = AppControl(ctx)
            val found = apps.find(name, wantDisabled = on) ?: return null
            return Check("${found.label} is ${if (on) "enabled" else "disabled"}.") { apps.byPackage(found.pkg)?.enabled == on }
        }
        if (cmd is Command.Toggle && cmd.key == "dev" && cmd.on != null) {
            val want = if (cmd.on) 1 else 0
            return Check("Developer options are ${if (cmd.on) "on" else "off"}.") {
                Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == want
            }
        }
        return null
    }
}
