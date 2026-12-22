package app.lawnchair.gestures

import android.view.MotionEvent
import androidx.lifecycle.lifecycleScope
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import com.android.launcher3.Utilities
import com.android.launcher3.util.TouchController
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Unified multitouch [TouchController] for all two-finger home screen gestures:
 * - Two-finger swipe up / down
 * - Pinch in / out
 * - Two-finger rotation (clockwise / counterclockwise)
 *
 * Intercepts exclusively on [MotionEvent.ACTION_POINTER_DOWN] when exactly two fingers are active
 * in [LauncherState.NORMAL], preventing races with single-finger controllers and workspace paging.
 * Aborts cleanly if a third finger touches down (e.g. OEM three-finger screenshot) or if an icon
 * drag is in progress.
 */
class TwoFingerGestureTouchController(
    private val launcher: LawnchairLauncher,
    private val gestureController: GestureController,
) : TouchController {

    private val prefs = PreferenceManager2.getInstance(launcher)
    private val density = launcher.resources.displayMetrics.density
    private val swipeThresholdPx = SWIPE_THRESHOLD_DP * density
    private val swipeMinSingleFingerPx = SWIPE_MIN_SINGLE_FINGER_DP * density
    private val pinchThresholdPx = PINCH_THRESHOLD_DP * density
    private val minSpanForRotationPx = MIN_SPAN_FOR_ROTATION_DP * density

    private var overrideTwoFingerSwipeUp = false
    private var overrideTwoFingerSwipeDown = false
    private var overridePinchIn = false
    private var overridePinchOut = false
    private var overrideRotateCcw = false
    private var overrideRotateCw = false

    private var canIntercept = false
    private var isIntercepting = false
    private var trackingTwoFinger = false
    private var triggered = false
    private var aborted = false

    private var pointerId0 = MotionEvent.INVALID_POINTER_ID
    private var pointerId1 = MotionEvent.INVALID_POINTER_ID
    private var initialY0 = 0f
    private var initialY1 = 0f
    private var initialMidX = 0f
    private var initialMidY = 0f
    private var initialSpan = 0f
    private var lastAngleRad = 0f
    private var accumulatedRotationRad = 0f

    init {
        launcher.lifecycleScope.launch {
            prefs.twoFingerSwipeUpGestureHandler.get()
                .onEach { overrideTwoFingerSwipeUp = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.twoFingerSwipeDownGestureHandler.get()
                .onEach { overrideTwoFingerSwipeDown = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.pinchInGestureHandler.get()
                .onEach { overridePinchIn = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.pinchOutGestureHandler.get()
                .onEach { overridePinchOut = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.twoFingerRotateCounterClockwiseGestureHandler.get()
                .onEach { overrideRotateCcw = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
            prefs.twoFingerRotateClockwiseGestureHandler.get()
                .onEach { overrideRotateCw = it !is GestureHandlerConfig.NoOp }
                .launchIn(this)
        }
    }

    private fun hasAnyTwoFingerGestureEnabled(): Boolean = overrideTwoFingerSwipeUp ||
        overrideTwoFingerSwipeDown ||
        overridePinchIn ||
        overridePinchOut ||
        overrideRotateCcw ||
        overrideRotateCw

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                canIntercept = canInterceptOnDown(ev)
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!canIntercept || aborted) {
                    return false
                }
                if (ev.pointerCount > 2) {
                    aborted = true
                    trackingTwoFinger = false
                    return false
                }
                if (ev.pointerCount == 2) {
                    if (!canInterceptNow()) {
                        canIntercept = false
                        return false
                    }
                    startTrackingTwoFinger(ev)
                    isIntercepting = true
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                reset()
                return false
            }
        }
        return isIntercepting
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (!isIntercepting) {
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount > 2) {
                    // Abort on 3+ fingers so OEM multi-finger gestures don't misfire a 2-finger action.
                    aborted = true
                    trackingTwoFinger = false
                } else if (ev.pointerCount == 2 && !triggered && !aborted && !trackingTwoFinger) {
                    startTrackingTwoFinger(ev)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (trackingTwoFinger && !triggered && !aborted && ev.pointerCount == 2) {
                    processTwoFingerMove(ev)
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = ev.getPointerId(ev.actionIndex)
                if (liftedId == pointerId0 || liftedId == pointerId1 || ev.pointerCount - 1 < 2) {
                    trackingTwoFinger = false
                    pointerId0 = MotionEvent.INVALID_POINTER_ID
                    pointerId1 = MotionEvent.INVALID_POINTER_ID
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                reset()
            }
        }
        return true
    }

    private fun canInterceptOnDown(ev: MotionEvent): Boolean {
        if (!hasAnyTwoFingerGestureEnabled()) {
            return false
        }
        if ((ev.edgeFlags and Utilities.EDGE_NAV_BAR) != 0) {
            return false
        }
        return canInterceptNow()
    }

    private fun canInterceptNow(): Boolean {
        if (!hasAnyTwoFingerGestureEnabled()) {
            return false
        }
        if (launcher.dragController?.isDragging == true) {
            return false
        }
        return AbstractFloatingView.getTopOpenView(launcher) == null &&
            launcher.isInState(LauncherState.NORMAL)
    }

    private fun startTrackingTwoFinger(ev: MotionEvent) {
        pointerId0 = ev.getPointerId(0)
        pointerId1 = ev.getPointerId(1)
        val x0 = ev.getX(0)
        val y0 = ev.getY(0)
        val x1 = ev.getX(1)
        val y1 = ev.getY(1)

        initialY0 = y0
        initialY1 = y1
        initialMidX = (x0 + x1) * 0.5f
        initialMidY = (y0 + y1) * 0.5f
        initialSpan = hypot(x1 - x0, y1 - y0)
        lastAngleRad = atan2(y1 - y0, x1 - x0)
        accumulatedRotationRad = 0f
        trackingTwoFinger = true
    }

    private fun processTwoFingerMove(ev: MotionEvent) {
        val idx0 = ev.findPointerIndex(pointerId0)
        val idx1 = ev.findPointerIndex(pointerId1)
        if (idx0 == -1 || idx1 == -1) {
            trackingTwoFinger = false
            return
        }

        val x0 = ev.getX(idx0)
        val y0 = ev.getY(idx0)
        val x1 = ev.getX(idx1)
        val y1 = ev.getY(idx1)

        val dx = x1 - x0
        val dy = y1 - y0
        val currentSpan = hypot(dx, dy)
        val deltaSpan = currentSpan - initialSpan

        val midX = (x0 + x1) * 0.5f
        val midY = (y0 + y1) * 0.5f
        val deltaMidX = midX - initialMidX
        val deltaMidY = midY - initialMidY
        val dy0 = y0 - initialY0
        val dy1 = y1 - initialY1

        if (currentSpan >= minSpanForRotationPx) {
            val currentAngle = atan2(dy, dx)
            var deltaAngle = currentAngle - lastAngleRad
            while (deltaAngle > PI) deltaAngle -= TWO_PI
            while (deltaAngle < -PI) deltaAngle += TWO_PI
            accumulatedRotationRad += deltaAngle
            lastAngleRad = currentAngle
        }

        val rotationDeg = Math.toDegrees(accumulatedRotationRad.toDouble()).toFloat()

        val bothMovingUp = dy0 < -swipeMinSingleFingerPx && dy1 < -swipeMinSingleFingerPx
        val bothMovingDown = dy0 > swipeMinSingleFingerPx && dy1 > swipeMinSingleFingerPx
        val isVerticalTwoFingerSwipe =
            (bothMovingUp || bothMovingDown) && abs(deltaMidY) > abs(deltaMidX) * SWIPE_DIRECTION_RATIO

        val swipeProgress = if (isVerticalTwoFingerSwipe) abs(deltaMidY) / swipeThresholdPx else 0f
        val pinchProgress = abs(deltaSpan) / pinchThresholdPx
        val rotateProgress = abs(rotationDeg) / ROTATION_THRESHOLD_DEG

        when {
            swipeProgress >= 1f && swipeProgress >= pinchProgress && swipeProgress >= rotateProgress -> {
                if (deltaMidY < 0f && bothMovingUp && overrideTwoFingerSwipeUp) {
                    triggered = true
                    gestureController.onTwoFingerSwipeUp()
                } else if (deltaMidY > 0f && bothMovingDown && overrideTwoFingerSwipeDown) {
                    triggered = true
                    gestureController.onTwoFingerSwipeDown()
                }
            }

            pinchProgress >= 1f && pinchProgress >= swipeProgress && pinchProgress >= rotateProgress -> {
                if (deltaSpan < 0f && overridePinchIn) {
                    triggered = true
                    gestureController.onPinchIn()
                } else if (deltaSpan > 0f && overridePinchOut) {
                    triggered = true
                    gestureController.onPinchOut()
                }
            }

            rotateProgress >= 1f && rotateProgress >= pinchProgress && rotateProgress >= swipeProgress -> {
                // In Android screen coordinates (+X right, +Y down), positive angle delta is clockwise.
                if (rotationDeg > 0f && overrideRotateCw) {
                    triggered = true
                    gestureController.onTwoFingerRotateClockwise()
                } else if (rotationDeg < 0f && overrideRotateCcw) {
                    triggered = true
                    gestureController.onTwoFingerRotateCounterClockwise()
                }
            }
        }
    }

    private fun reset() {
        canIntercept = false
        isIntercepting = false
        trackingTwoFinger = false
        triggered = false
        aborted = false
        pointerId0 = MotionEvent.INVALID_POINTER_ID
        pointerId1 = MotionEvent.INVALID_POINTER_ID
        initialY0 = 0f
        initialY1 = 0f
        initialMidX = 0f
        initialMidY = 0f
        initialSpan = 0f
        lastAngleRad = 0f
        accumulatedRotationRad = 0f
    }

    companion object {
        private const val TWO_PI = (2.0 * PI).toFloat()
        private const val SWIPE_THRESHOLD_DP = 56f
        private const val SWIPE_MIN_SINGLE_FINGER_DP = 24f
        private const val SWIPE_DIRECTION_RATIO = 1.2f
        private const val PINCH_THRESHOLD_DP = 56f
        private const val MIN_SPAN_FOR_ROTATION_DP = 32f
        private const val ROTATION_THRESHOLD_DEG = 28f
    }
}
