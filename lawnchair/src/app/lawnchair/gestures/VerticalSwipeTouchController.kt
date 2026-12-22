package app.lawnchair.gestures

import android.graphics.PointF
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.lifecycle.lifecycleScope
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import com.android.launcher3.Utilities
import com.android.launcher3.touch.BothAxesSwipeDetector
import com.android.launcher3.util.TouchController
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class VerticalSwipeTouchController(
    private val launcher: LawnchairLauncher,
    private val gestureController: GestureController,
) : TouchController,
    BothAxesSwipeDetector.Listener {

    private val prefs = PreferenceManager2.getInstance(launcher)
    private val detector = BothAxesSwipeDetector(launcher, this)

    private var overrideSwipeUp = false
    private var overrideSwipeDown = false

    private var noIntercept = false
    private var currentMillis = 0L
    private var currentVelocity = 0f
    private var currentDisplacement = 0f

    private var triggered = false

    // LC: a touch that starts on a paged dock belongs to the pager while it is mostly horizontal.
    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop
    private var downOnPagedDock = false
    private var downX = 0f
    private var downY = 0f

    init {
        launcher.lifecycleScope.launch {
            prefs.swipeUpGestureHandler.get()
                .onEach { overrideSwipeUp = it != prefs.swipeUpGestureHandler.defaultValue && it !is GestureHandlerConfig.OpenAppDrawer }
                .launchIn(this)
            prefs.swipeDownGestureHandler.get()
                .onEach { overrideSwipeDown = it != prefs.swipeDownGestureHandler.defaultValue && it !is GestureHandlerConfig.OpenNotifications }
                .launchIn(this)
        }
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            noIntercept = !canInterceptTouch(ev)
            if (noIntercept) {
                return false
            }
            downOnPagedDock = isOnPagedDock(ev)
            downX = ev.x
            downY = ev.y
            triggered = false
            currentVelocity = 0f
            currentDisplacement = 0f
            currentMillis = ev.eventTime
        } else if (ev.pointerCount > 1) {
            // Defer all multitouch streams cleanly to TwoFingerGestureTouchController.
            noIntercept = true
            detector.finishedScrolling()
            return false
        } else if (downOnPagedDock && !noIntercept &&
            HorizontalSwipeFilter.isHorizontalSwipe(ev.x - downX, ev.y - downY, touchSlop / 2f)
        ) {
            noIntercept = true
        }
        if (noIntercept) {
            return false
        }
        detector.setDetectableScrollConditions(getSwipeDirection(), false)
        onControllerTouchEvent(ev)
        return detector.isDraggingOrSettling
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount > 1) {
            detector.finishedScrolling()
            return false
        }
        return detector.onTouchEvent(ev)
    }

    private fun isOnPagedDock(ev: MotionEvent): Boolean {
        val hotseat = launcher.hotseat ?: return false
        return hotseat.pagedView.isPagingEnabled && launcher.dragLayer.isEventOverView(hotseat, ev)
    }

    private fun canInterceptTouch(ev: MotionEvent): Boolean {
        if ((ev.edgeFlags and Utilities.EDGE_NAV_BAR) != 0) {
            return false
        }
        // LC: Icon Swipe Gestures & Cover Mode Folder vertical swipes (workspace + dock)
        val isIconSwipe = launcher.workspace?.isDragLayerTouchOnIconWithSwipeGesture(ev, true) ?: false
        if (isIconSwipe) {
            return false
        }
        return AbstractFloatingView.getTopOpenView(launcher) == null &&
            launcher.isInState(LauncherState.NORMAL)
    }

    override fun onDragStart(start: Boolean) {
        triggered = false
    }

    override fun onDrag(displacement: PointF, motionEvent: MotionEvent): Boolean {
        if (triggered) return true
        val velocity = computeVelocity(displacement.y - currentDisplacement, motionEvent.eventTime)
        if (velocity.absoluteValue > TRIGGER_VELOCITY) {
            triggered = true
            if (velocity < 0) {
                if (overrideSwipeUp) {
                    gestureController.onSwipeUp()
                }
            } else {
                if (overrideSwipeDown) {
                    gestureController.onSwipeDown()
                }
            }
        }
        return true
    }

    override fun onDragEnd(velocity: PointF) {
        detector.finishedScrolling()
    }

    private fun getSwipeDirection(): Int {
        var directions = 0
        if (overrideSwipeUp) {
            directions = directions or BothAxesSwipeDetector.DIRECTION_UP
        }
        if (overrideSwipeDown) {
            directions = directions or BothAxesSwipeDetector.DIRECTION_DOWN
        }
        return directions
    }

    private fun computeVelocity(delta: Float, millis: Long): Float {
        val previousMillis = currentMillis
        currentMillis = millis

        val deltaTimeMillis = (currentMillis - previousMillis).toFloat()
        val velocity = if (deltaTimeMillis > 0) delta / deltaTimeMillis else 0f
        currentVelocity = if (currentVelocity.absoluteValue < 0.001f) {
            velocity
        } else {
            val alpha = computeDampeningFactor(deltaTimeMillis)
            Utilities.mapRange(alpha, currentVelocity, velocity)
        }
        return currentVelocity
    }

    /**
     * Returns a time-dependent dampening factor using delta time.
     */
    private fun computeDampeningFactor(deltaTime: Float): Float {
        return deltaTime / (SCROLL_VELOCITY_DAMPENING_RC + deltaTime)
    }

    companion object {
        private const val SCROLL_VELOCITY_DAMPENING_RC = 1000f / (2f * Math.PI.toFloat() * 10f)
        private const val TRIGGER_VELOCITY = 2.25f
    }
}
