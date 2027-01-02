package com.demon.nothingassistant.action

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.priv.Priv

/**
 * Whole apps, disabled ones included. A disabled app has no launcher icon, so the ordinary app list can't see it.
 */
class AppControl(private val app: Context) {
    class Installed(val pkg: String, val label: String, val enabled: Boolean)

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun all(): List<Installed> {
        val pm = app.packageManager
        val apps = runCatching { pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrElse {
            AppLog.d("app", "couldn't list apps: ${it.javaClass.simpleName}")
            emptyList<ApplicationInfo>()
        }
        // One app whose name can't be read must not lose all the others.
        return apps.mapNotNull { i -> runCatching { Installed(i.packageName, pm.getApplicationLabel(i).toString(), i.enabled) }.getOrNull() }
    }

    /** Apps people name often, by package: found even when the list of apps leaves them out. */
    private val known = mapOf(
        "chrome" to "com.android.chrome", "googlechrome" to "com.android.chrome", "youtube" to "com.google.android.youtube",
        "youtubemusic" to "com.google.android.apps.youtube.music", "maps" to "com.google.android.apps.maps", "googlemaps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm", "playstore" to "com.android.vending", "whatsapp" to "com.whatsapp", "telegram" to "org.telegram.messenger",
        "instagram" to "com.instagram.android", "facebook" to "com.facebook.katana", "google" to "com.google.android.googlequicksearchbox",
        "photos" to "com.google.android.apps.photos", "drive" to "com.google.android.apps.docs", "firefox" to "org.mozilla.firefox"
    )

    fun byPackage(pkg: String): Installed? = runCatching {
        val pm = app.packageManager
        val i = pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
        Installed(pkg, pm.getApplicationLabel(i).toString(), i.enabled)
    }.getOrNull()

    /**
     * The app called [name]. With several of one name, the one in the state that can be changed wins.
     * [exactOnly] leaves out "maps" for "Google Maps".
     */
    fun find(name: String, wantDisabled: Boolean, exactOnly: Boolean = false): Installed? {
        val q = key(name.removeSuffix(" app"))
        if (q.length < 2) return null
        val apps = all()
        val exact = apps.filter { key(it.label) == q }
        if (exact.isEmpty()) known[q]?.let { pkg -> byPackage(pkg)?.let { return it } }
        if (exact.isNotEmpty()) return exact.firstOrNull { it.enabled != wantDisabled } ?: exact.first()
        // "Chrome browser" is Chrome.
        val shorter = name.replace(Regex("\\s+(?:app|application|browser)$", RegexOption.IGNORE_CASE), "")
        if (shorter != name && shorter.isNotBlank()) return find(shorter, wantDisabled, exactOnly)
        if (exactOnly) return null
        val word = apps.filter { a -> a.label.split(Regex("[^\\p{L}\\p{N}]+")).any { key(it) == q } }
        return word.firstOrNull { it.enabled != wantDisabled }?.takeIf { word.count { w -> w.enabled != wantDisabled } == 1 } ?: word.singleOrNull()
    }

    fun home(): String? = runCatching {
        app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()

    /** Apps the phone can't do without: the home screen, keyboard, settings and this assistant. */
    fun vital(pkg: String): Boolean {
        val home = home()
        val keyboard = runCatching {
            android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        }.getOrNull()
        return pkg == app.packageName || pkg == home || pkg == keyboard ||
            pkg in setOf("android", "com.android.systemui", "com.android.settings", "com.android.phone", "com.google.android.gms")
    }

    /** Switches the app with Shizuku or root. False when neither is there or it didn't take. */
    suspend fun setQuietly(pkg: String, on: Boolean): Boolean {
        if (!Priv.available()) return false
        Priv.sh(if (on) "pm enable $pkg" else "pm disable-user --user 0 $pkg")
        return byPackage(pkg)?.enabled == on
    }
}
