package net.ssync.app.player

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * the sidebar sky where this phone is, not home: a switch kept on this phone
 * only (Settings, This phone), and a rough fix of where it is. the town
 * level is all it asks for (coarse location) and the server rounds the point
 * again. a tv has no location, so it never asks.
 */
internal object WeatherHere {
    private const val PREFS = "soulsync_weather"
    private const val KEY = "follow_phone"

    /** the switch, observable: the sky's updater restarts when it flips */
    val on = mutableStateOf(false)

    fun load(context: Context) {
        on.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        on.value = value
    }

    fun allowed(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * where the phone is, roughly: a fresh fix from the network provider when
     * the phone can give one in a few seconds, else the newest one it already
     * has. null without permission or any fix (the sky then shows home)
     */
    @SuppressLint("MissingPermission")
    suspend fun spot(context: Context): Pair<Double, Double>? {
        if (!allowed(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val fresh = if (Build.VERSION.SDK_INT >= 30 && runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
            withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = android.os.CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    runCatching {
                        lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, context.mainExecutor) { cont.resume(it) }
                    }.onFailure { cont.resume(null) }
                }
            }
        } else null
        val best = fresh ?: runCatching {
            lm.getProviders(true).mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
        }.getOrNull()
        return best?.let { it.latitude to it.longitude }
    }
}
