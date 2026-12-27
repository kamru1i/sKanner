package me.kamrulislam.skanner.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

data class TiltState(
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val totalTiltDeg: Float = 0f,
    val isLevel: Boolean = true,
    val hasSensor: Boolean = false,
)

/**
 * Monitors device flatness relative to a horizontal document surface using
 * TYPE_ROTATION_VECTOR (falling back to TYPE_GRAVITY).
 */
class TiltLevelMonitor(context: Context) {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    fun observeTilt(levelThresholdDeg: Float = 4.0f): Flow<TiltState> = callbackFlow {
        val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gravSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val activeSensor = rotSensor ?: gravSensor

        if (activeSensor == null) {
            trySend(TiltState(isLevel = true, hasSensor = false))
            awaitClose { }
            return@callbackFlow
        }

        val rotMatrix = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (pitch, roll) = if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    val gx = rotMatrix[6]
                    val gy = rotMatrix[7]
                    val gz = rotMatrix[8]
                    gravityToTilt(gx, gy, gz)
                } else {
                    gravityToTilt(event.values[0], event.values[1], event.values[2])
                }
                val total = sqrt(pitch * pitch + roll * roll)
                trySend(
                    TiltState(
                        pitchDeg = pitch,
                        rollDeg = roll,
                        totalTiltDeg = total,
                        isLevel = total <= levelThresholdDeg,
                        hasSensor = true,
                    ),
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }

    private fun gravityToTilt(gx: Float, gy: Float, gz: Float): Pair<Float, Float> {
        val mag = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-4f)
        val nx = gx / mag
        val ny = gy / mag
        val nz = abs(gz / mag).coerceAtLeast(1e-4f)
        val rollDeg = Math.toDegrees(atan2(nx.toDouble(), nz.toDouble())).toFloat()
        val pitchDeg = Math.toDegrees(atan2(ny.toDouble(), nz.toDouble())).toFloat()
        return pitchDeg to rollDeg
    }
}
