package app.lawnchair.gestures

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.lifecycle.lifecycleScope
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import kotlin.math.sqrt
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Detects deliberate device shakes on the home screen using [Sensor.TYPE_ACCELEROMETER] with a
 * gravity high-pass filter and multi-peak validation so it works reliably across diverse hardware
 * (including devices without a gyroscope) with zero idle battery drain.
 */
class ShakeGestureController(
    private val launcher: LawnchairLauncher,
    private val gestureController: GestureController,
) : SensorEventListener {

    private val prefs = PreferenceManager2.getInstance(launcher)
    private val sensorManager = launcher.getSystemService(SensorManager::class.java)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var enabled = false
    private var sensitivity = 0.5f
    private var isResumed = false
    private var isRegistered = false

    private var gravityInitialized = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f

    private var peakCount = 0
    private var firstPeakMs = 0L
    private var lastPeakMs = 0L
    private var lastTriggerMs = 0L

    init {
        launcher.lifecycleScope.launch {
            prefs.shakeGestureHandler.get()
                .onEach { config ->
                    enabled = config !is GestureHandlerConfig.NoOp
                    updateRegistration()
                }
                .launchIn(this)
            prefs.shakeGestureSensitivity.get()
                .onEach { value ->
                    sensitivity = value.coerceIn(0f, 1f)
                }
                .launchIn(this)
        }
    }

    fun onResume() {
        isResumed = true
        updateRegistration()
    }

    fun onPause() {
        isResumed = false
        updateRegistration()
    }

    private fun updateRegistration() {
        val shouldRegister = isResumed && enabled && accelerometer != null && sensorManager != null
        if (shouldRegister == isRegistered) return

        if (shouldRegister) {
            resetDetectorState()
            isRegistered = sensorManager?.registerListener(
                this,
                accelerometer,
                SensorManager.SENSOR_DELAY_UI,
            ) == true
        } else {
            sensorManager?.unregisterListener(this)
            isRegistered = false
            resetDetectorState()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!enabled || !isResumed || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (event.values.size < 3) return

        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]

        if (!gravityInitialized) {
            gravityX = ax
            gravityY = ay
            gravityZ = az
            gravityInitialized = true
            return
        }

        // Low-pass filter isolates gravity; subtracting it yields linear acceleration on all devices.
        gravityX = GRAVITY_ALPHA * gravityX + (1f - GRAVITY_ALPHA) * ax
        gravityY = GRAVITY_ALPHA * gravityY + (1f - GRAVITY_ALPHA) * ay
        gravityZ = GRAVITY_ALPHA * gravityZ + (1f - GRAVITY_ALPHA) * az

        val lx = ax - gravityX
        val ly = ay - gravityY
        val lz = az - gravityZ
        val gForce = sqrt(lx * lx + ly * ly + lz * lz) / SensorManager.GRAVITY_EARTH

        val thresholdG = MAX_THRESHOLD_G - sensitivity * (MAX_THRESHOLD_G - MIN_THRESHOLD_G)
        if (gForce < thresholdG) return

        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastTriggerMs < COOLDOWN_MS) return

        if (peakCount > 0 && nowMs - firstPeakMs > SHAKE_WINDOW_MS) {
            peakCount = 0
        }

        if (peakCount == 0) {
            peakCount = 1
            firstPeakMs = nowMs
            lastPeakMs = nowMs
            return
        }

        // Enforce a minimum gap so one sustained bump or table drop doesn't count as multiple peaks.
        if (nowMs - lastPeakMs < MIN_PEAK_GAP_MS) return

        peakCount++
        lastPeakMs = nowMs

        if (peakCount >= REQUIRED_PEAKS) {
            peakCount = 0
            if (canTriggerNow()) {
                lastTriggerMs = nowMs
                gestureController.onShake()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun canTriggerNow(): Boolean {
        if (!isResumed || !enabled) return false
        if (launcher.dragController?.isDragging == true) return false
        return AbstractFloatingView.getTopOpenView(launcher) == null &&
            launcher.isInState(LauncherState.NORMAL)
    }

    private fun resetDetectorState() {
        gravityInitialized = false
        gravityX = 0f
        gravityY = 0f
        gravityZ = 0f
        peakCount = 0
        firstPeakMs = 0L
        lastPeakMs = 0L
    }

    companion object {
        private const val GRAVITY_ALPHA = 0.8f
        private const val MIN_THRESHOLD_G = 1.05f
        private const val MAX_THRESHOLD_G = 2.25f
        private const val SHAKE_WINDOW_MS = 500L
        private const val MIN_PEAK_GAP_MS = 100L
        private const val REQUIRED_PEAKS = 2
        private const val COOLDOWN_MS = 900L
    }
}
