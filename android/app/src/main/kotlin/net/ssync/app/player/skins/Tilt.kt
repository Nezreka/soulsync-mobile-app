package net.ssync.app.player.skins

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlin.math.hypot

/** how the phone is held: where down is on the screen, and a shake */
@Stable
internal class Tilt {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(1f)
}

/**
 * listens only while the page is on the screen: a sensor left on in the
 * background eats the battery. a device without one (a tv) stays upright.
 */
@Composable
internal fun rememberTilt(on: Boolean, onShake: (Float, Float) -> Unit = { _, _ -> }): Tilt {
    val tilt = remember { Tilt() }
    val shaken by rememberUpdatedState(onShake)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(on, owner) {
        if (!on) return@LaunchedEffect
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return@LaunchedEffect
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@LaunchedEffect
        val listener = object : SensorEventListener {
            private var gx = 0f
            private var gy = SensorManager.GRAVITY_EARTH

            override fun onSensorChanged(event: SensorEvent) {
                val ax = -event.values[0]
                val ay = event.values[1]
                // what's left after the slow part is the hand
                gx += (ax - gx) * 0.12f
                gy += (ay - gy) * 0.12f
                tilt.x = (gx / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                tilt.y = (gy / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                val hx = ax - gx
                val hy = ay - gy
                if (hypot(hx, hy) > SHAKE) shaken(hx / 60f, hy / 60f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            try {
                awaitCancellation()
            } finally {
                sensors.unregisterListener(listener)
            }
        }
    }
    return tilt
}

/** m/s2 on top of gravity: walking stays under it */
private const val SHAKE = 7f
