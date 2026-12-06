package com.demon.nothingassistant.ai

import android.os.Build

/** Who the phone is, in one line, so the AI answers for THIS device and Android version (menu names, paths, shell commands). */
object DeviceInfo {
    private val marketing = mapOf(
        "A001" to "CMF Phone 1",
        "A063" to "Nothing Phone (1)",
        "A065" to "Nothing Phone (2)",
        "A142" to "Nothing Phone (2a)",
        "A142P" to "Nothing Phone (2a) Plus"
    )

    private fun prop(key: String): String = runCatching {
        val c = Class.forName("android.os.SystemProperties")
        c.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as String
    }.getOrDefault("")

    /** "CMF Phone 1", "Nothing Phone (2a)", or the raw maker and model. */
    val name: String by lazy {
        val m = Build.MODEL.orEmpty()
        marketing[m.uppercase()]
            ?: prop("ro.product.marketname").ifBlank { null }
            ?: (if (Build.MANUFACTURER.equals("nothing", true) && !m.startsWith("Nothing", true)) "Nothing $m" else if (m.startsWith(Build.MANUFACTURER.orEmpty(), true)) m else "${Build.MANUFACTURER} $m").trim()
    }

    val android: String get() = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    private val skin: String by lazy {
        val nothing = Build.MANUFACTURER.equals("nothing", true) || Build.BRAND.equals("nothing", true) || Build.BRAND.equals("cmf", true)
        if (nothing) "Nothing OS" else Build.BRAND.orEmpty().replaceFirstChar { it.uppercase() } + " software"
    }

    /** One line for any prompt. */
    val line: String by lazy {
        "DEVICE: $name (model ${Build.MODEL}), $skin on $android, build ${Build.DISPLAY}, region India. " +
            "Give menu names, settings paths and shell commands that exist on exactly this phone and Android version; if you are not sure a path exists here, say how to find it with Settings search instead of guessing."
    }
}
