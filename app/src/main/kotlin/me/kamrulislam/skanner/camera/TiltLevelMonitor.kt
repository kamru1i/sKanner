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

enum class ScanSurfaceMode(val label: String) {
    TABLE("Table"),
    WALL("Wall"),
}

data class TiltState(
    val surfaceMode: ScanSurfaceMode = ScanSurfaceMode.TABLE,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val wallRollDeg: Float = 0f,
    val totalTiltDeg: Float = 0f,
    val isLevel: Boolean = true,
    val hasSensor: Boolean = false,
)

/**
 * Pure-Kotlin orientation calculator supporting both flat horizontal documents (tables/desks)
 * and upright vertical documents (walls/notice boards) with hysteresis to avoid mode flicker.
 */
object TiltCalculator {

    private const val TABLE_TO_WALL_ABS_NZ = 0.56f
    private const val WALL_TO_TABLE_ABS_NZ = 0.68f

    fun compute(
        gx: Float,
        gy: Float,
        gz: Float,
        previousMode: ScanSurfaceMode = ScanSurfaceMode.TABLE,
        levelThresholdDeg: Float = 4.5f,
    ): TiltState {
        val mag = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-4f)
        val nx = gx / mag
        val ny = gy / mag
        val absNz = abs(gz / mag)

        val mode = when (previousMode) {
            ScanSurfaceMode.TABLE -> if (absNz < TABLE_TO_WALL_ABS_NZ) ScanSurfaceMode.WALL else ScanSurfaceMode.TABLE
            ScanSurfaceMode.WALL -> if (absNz > WALL_TO_TABLE_ABS_NZ) ScanSurfaceMode.TABLE else ScanSurfaceMode.WALL
        }

        val safeNz = absNz.coerceAtLeast(1e-4f)
        val rollDeg = Math.toDegrees(atan2(nx.toDouble(), safeNz.toDouble())).toFloat()
        val pitchDeg = Math.toDegrees(atan2(ny.toDouble(), safeNz.toDouble())).toFloat()
        val tableTotal = sqrt(pitchDeg * pitchDeg + rollDeg * rollDeg)

        val wallRollDeg = if (abs(ny) >= abs(nx)) {
            // Portrait upright wall shot
            Math.toDegrees(atan2(nx.toDouble(), abs(ny).coerceAtLeast(1e-4f).toDouble())).toFloat()
        } else {
            // Landscape upright wall shot
            Math.toDegrees(atan2(-ny.toDouble(), abs(nx).coerceAtLeast(1e-4f).toDouble())).toFloat()
        }

        val effectiveTilt = if (mode == ScanSurfaceMode.TABLE) tableTotal else abs(wallRollDeg)
        return TiltState(
            surfaceMode = mode,
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            wallRollDeg = wallRollDeg,
            totalTiltDeg = effectiveTilt,
            isLevel = effectiveTilt <= levelThresholdDeg,
            hasSensor = true,
        )
    }
}

/**
 * Monitors device level relative to either a horizontal table surface or an upright vertical wall
 * using TYPE_ROTATION_VECTOR (falling back to TYPE_GRAVITY).
 */
class TiltLevelMonitor(context: Context) {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    fun observeTilt(levelThresholdDeg: Float = 4.5f): Flow<TiltState> = callbackFlow {
        val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gravSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val activeSensor = rotSensor ?: gravSensor

        if (activeSensor == null) {
            trySend(TiltState(isLevel = true, hasSensor = false))
            awaitClose { }
            return@callbackFlow
        }

        val rotMatrix = FloatArray(9)
        var lastMode = ScanSurfaceMode.TABLE
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val state = if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                    TiltCalculator.compute(
                        gx = rotMatrix[6],
                        gy = rotMatrix[7],
                        gz = rotMatrix[8],
                        previousMode = lastMode,
                        levelThresholdDeg = levelThresholdDeg,
                    )
                } else {
                    TiltCalculator.compute(
                        gx = event.values[0],
                        gy = event.values[1],
                        gz = event.values[2],
                        previousMode = lastMode,
                        levelThresholdDeg = levelThresholdDeg,
                    )
                }
                lastMode = state.surfaceMode
                trySend(state)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }
}
