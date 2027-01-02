package com.demon.nothingassistant.action

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Where the phone is. A real fix when Location is allowed (and remembered, since Android won't give one to an app in the
 * background); otherwise a guess from the internet connection, which is often the wrong town and is said to be a guess.
 */
object Whereabouts {
    class Spot(val name: String, val lat: Double, val lon: Double, val exact: Boolean)

    @Volatile private var asked = false

    fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Shows Android's own question, once per run, when there is a screen of ours to show it on. */
    private fun askOnce() {
        if (asked) return
        val screen = com.demon.nothingassistant.PanelActivity.current ?: return
        asked = true
        screen.runOnUiThread {
            runCatching { screen.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 902) }
        }
    }

    /** Call from a background thread. */
    suspend fun here(ctx: Context): Spot? {
        val prefs = ctx.getSharedPreferences("whereabouts", Context.MODE_PRIVATE)
        if (allowed(ctx)) {
            fix(ctx)?.let { l ->
                val name = town(ctx, l.latitude, l.longitude)
                prefs.edit().putString("name", name).putString("lat", l.latitude.toString()).putString("lon", l.longitude.toString())
                    .putLong("at", System.currentTimeMillis()).apply()
                return Spot(name, l.latitude, l.longitude, true)
            }
            val at = prefs.getLong("at", 0L)
            val lat = prefs.getString("lat", null)?.toDoubleOrNull()
            val lon = prefs.getString("lon", null)?.toDoubleOrNull()
            if (lat != null && lon != null && System.currentTimeMillis() - at < 3 * 3600_000L) return Spot(prefs.getString("name", "your area") ?: "your area", lat, lon, true)
        } else askOnce()
        return byNetwork()
    }

    @SuppressLint("MissingPermission")
    private suspend fun fix(ctx: Context): Location? = runCatching {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val known = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        val age = { l: Location -> System.currentTimeMillis() - l.time }
        known.filter { age(it) < 10 * 60_000L }.minByOrNull { it.accuracy }?.let { return@runCatching it }
        val fresh = if (Build.VERSION.SDK_INT >= 30) {
            val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .firstOrNull { it in lm.allProviders && runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            provider?.let { p ->
                withTimeoutOrNull(4_000L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val stop = CancellationSignal()
                        cont.invokeOnCancellation { stop.cancel() }
                        lm.getCurrentLocation(p, stop, { it.run() }) { if (cont.isActive) cont.resume(it) }
                    }
                }
            }
        } else null
        fresh ?: known.filter { age(it) < 3 * 3600_000L }.minByOrNull { age(it) }
    }.getOrNull()

    private fun town(ctx: Context, lat: Double, lon: Double): String = runCatching {
        @Suppress("DEPRECATION")
        val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
        a?.locality ?: a?.subAdminArea ?: a?.adminArea
    }.getOrNull() ?: "your area"

    private fun byNetwork(): Spot? {
        for (url in listOf("https://ipwho.is/", "https://ipapi.co/json/")) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 5000
                    c.readTimeout = 5000
                    c.setRequestProperty("User-Agent", "NothingAssistant/1.0")
                    val j = JSONObject(c.inputStream.bufferedReader().readText())
                    if (j.optBoolean("success", true) && j.has("latitude"))
                        return Spot(j.optString("city", "your area"), j.getDouble("latitude"), j.getDouble("longitude"), false)
                } finally {
                    c.disconnect()
                }
            }
        }
        return null
    }
}
