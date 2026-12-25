/*
 *     This file is part of Lawnchair Launcher.
 *
 *     Lawnchair Launcher is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     Lawnchair Launcher is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with Lawnchair Launcher.  If not, see <https://www.gnu.org/licenses/>.
 */

package app.lawnchair.views

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import app.lawnchair.LawnchairLauncher
import com.android.app.animation.Interpolators
import com.android.launcher3.CellLayout
import com.android.launcher3.Flags.enableScalingRevealHomeAnimation
import com.android.launcher3.LauncherAnimUtils.SCALE_PROPERTY
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.anim.AnimatorListeners.forEndCallback
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.DynamicResource
import com.android.launcher3.views.FloatingIconView
import com.android.quickstep.util.RectFSpringAnim
import com.android.quickstep.util.RectFSpringAnim.DefaultSpringConfig
import com.android.quickstep.util.RectFSpringAnim.TaskbarHotseatSpringConfig
import com.android.quickstep.util.ScalingWorkspaceRevealAnim
import kotlin.math.max

/**
 * OEM-independent app-closing continuation animation that picks up where SystemUI's
 * gesture-home transition leaves off, using Launcher3 Android 16's [RectFSpringAnim],
 * [FloatingIconView], and [ScalingWorkspaceRevealAnim.SCALE_INTERPOLATOR].
 *
 * Instead of restarting from a full-screen opaque card (which creates a two-stage seam
 * after SystemUI has already shrunk the app away), the icon starts mid-flight partway
 * between screen center and its home slot and glides smoothly into place while the
 * workspace subtly settles to 100% scale.
 */
class AppCloseOverlayView(
    private val launcher: LawnchairLauncher,
    private val targetView: View?,
    private val onFinished: () -> Unit,
) : View(launcher) {

    private val startRect = RectF()
    private val targetRect = RectF()

    private var floatingIconView: FloatingIconView? = null
    private var springAnim: RectFSpringAnim? = null
    private var workspaceAnimator: AnimatorSet? = null
    private var scaledWorkspaceViews: List<View> = emptyList()

    private var startCornerRadius = 0f
    private var endCornerRadius = 0f
    private var cleanedUp = false

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        isClickable = false
        isFocusable = false
    }

    fun start() {
        val dragLayer = launcher.dragLayer
        val w = dragLayer.width.toFloat()
        val h = dragLayer.height.toFloat()
        if (w <= 0f || h <= 0f) {
            cleanup()
            return
        }

        val dp = launcher.deviceProfile
        var isInHotseat = false
        val view = targetView
        if (view != null && view.isAttachedToWindow && view.width > 0 && view.height > 0) {
            floatingIconView = FloatingIconView.getFloatingIconView(
                launcher,
                view,
                null,
                null,
                true,
                targetRect,
                false,
            )
            val info = view.tag as? ItemInfo
            if (info != null && info.isInHotseat) {
                isInHotseat = true
                targetRect.offset(launcher.getHotseatItemTranslationX(info).toFloat(), 0f)
            }
        }

        val fiv = floatingIconView
        if (fiv == null || targetRect.width() <= 0f || targetRect.height() <= 0f) {
            // No visible home icon for this app: run only the subtle workspace settle.
            floatingIconView?.fastFinish()
            floatingIconView = null
            val wsAnim = createWorkspaceSettleAnimator(finishOverlayOnEnd = true)
            if (wsAnim != null) {
                workspaceAnimator = wsAnim
                wsAnim.start()
            } else {
                cleanup()
            }
            return
        }

        // Start mid-flight: compact rounded rect positioned partway between screen center
        // and the target icon so the motion continues naturally from SystemUI's exit.
        val startW = max(targetRect.width() * MIDFLIGHT_ICON_SCALE, w * MIDFLIGHT_WIDTH_FRACTION)
        val startH = startW * MIDFLIGHT_ASPECT_RATIO
        val startCenterX = Utilities.mapRange(MIDFLIGHT_OFFSET_RATIO, targetRect.centerX(), w * 0.5f)
        val startCenterY = Utilities.mapRange(MIDFLIGHT_OFFSET_RATIO, targetRect.centerY(), h * 0.44f)
        startRect.set(
            startCenterX - startW / 2f,
            startCenterY - startH / 2f,
            startCenterX + startW / 2f,
            startCenterY + startH / 2f,
        )

        startCornerRadius = startW * 0.30f
        endCornerRadius = max(1f, targetRect.width()) / 2f

        val useTaskbarHotseatParams = dp.isTaskbarPresent && isInHotseat
        val anim = if (useTaskbarHotseatParams) {
            RectFSpringAnim(TaskbarHotseatSpringConfig(launcher, startRect, targetRect))
        } else {
            RectFSpringAnim(DefaultSpringConfig(launcher, dp, startRect, targetRect))
        }
        springAnim = anim

        anim.addAnimatorListener(fiv)
        fiv.setOnTargetChangeListener(anim::onTargetPositionChanged)
        fiv.setFastFinishRunnable(anim::end)

        anim.addOnUpdateListener(
            object : RectFSpringAnim.OnUpdateListener {
                override fun onUpdate(currentRectF: RectF, progress: Float) {
                    val cornerRadius = Utilities.mapRange(
                        progress,
                        startCornerRadius,
                        endCornerRadius,
                    )
                    val alphaProgress = Interpolators.clampToProgress(progress, 0f, 0.32f)
                    val iconAlpha = Utilities.mapRange(alphaProgress, MIDFLIGHT_START_ALPHA, 1f)
                    fiv.update(
                        iconAlpha,
                        currentRectF,
                        progress,
                        SHAPE_PROGRESS_START,
                        cornerRadius,
                        false,
                    )
                }
            },
        )

        anim.addAnimatorListener(forEndCallback(Runnable { cleanup() }))

        // Seed frame 0 immediately at the mid-flight rect so the icon never flashes at targetRect.
        fiv.update(
            MIDFLIGHT_START_ALPHA,
            startRect,
            0f,
            SHAPE_PROGRESS_START,
            startCornerRadius,
            false,
        )

        workspaceAnimator = createWorkspaceSettleAnimator(finishOverlayOnEnd = false)?.also {
            it.start()
        }

        val velocity = if (enableScalingRevealHomeAnimation()) {
            PointF(0f, 0f)
        } else {
            val velocityPxPerS = DynamicResource.provider(launcher)
                .getDimension(R.dimen.unlock_staggered_velocity_dp_per_s)
            PointF(0f, -velocityPxPerS * 0.5f)
        }
        anim.start(launcher, dp, velocity)
    }

    private fun createWorkspaceSettleAnimator(finishOverlayOnEnd: Boolean): AnimatorSet? {
        val views = ArrayList<View>()
        launcher.workspace.forEachVisiblePage { page ->
            (page as? CellLayout)?.shortcutsAndWidgets?.let { views.add(it) }
        }
        launcher.hotseat?.let { views.add(it) }
        if (views.isEmpty()) return null

        scaledWorkspaceViews = views
        launcher.pauseExpensiveViewUpdates()

        return AnimatorSet().apply {
            views.forEach { view ->
                SCALE_PROPERTY.set(view, WORKSPACE_START_SCALE)
                val scaleAnim = ObjectAnimator.ofFloat(
                    view,
                    SCALE_PROPERTY,
                    WORKSPACE_START_SCALE,
                    1f,
                ).apply {
                    duration = WORKSPACE_SETTLE_DURATION_MS
                    interpolator = ScalingWorkspaceRevealAnim.SCALE_INTERPOLATOR
                }
                play(scaleAnim)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        restoreWorkspaceScale()
                        if (finishOverlayOnEnd) cleanup()
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        restoreWorkspaceScale()
                        if (finishOverlayOnEnd) cleanup()
                    }
                },
            )
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        cancelImmediately()
        return false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cleanup()
    }

    fun cancelImmediately() {
        springAnim?.end()
        floatingIconView?.fastFinish()
        workspaceAnimator?.cancel()
        cleanup()
    }

    private fun restoreWorkspaceScale() {
        if (scaledWorkspaceViews.isNotEmpty()) {
            scaledWorkspaceViews.forEach { view ->
                SCALE_PROPERTY.set(view, 1f)
            }
            scaledWorkspaceViews = emptyList()
            launcher.resumeExpensiveViewUpdates()
        }
    }

    private fun cleanup() {
        if (cleanedUp) return
        cleanedUp = true

        springAnim = null
        floatingIconView = null
        workspaceAnimator = null

        restoreWorkspaceScale()
        (parent as? ViewGroup)?.removeView(this)
        onFinished()
    }

    companion object {
        private const val MIDFLIGHT_ICON_SCALE = 2.1f
        private const val MIDFLIGHT_WIDTH_FRACTION = 0.28f
        private const val MIDFLIGHT_ASPECT_RATIO = 1.12f
        private const val MIDFLIGHT_OFFSET_RATIO = 0.42f
        private const val MIDFLIGHT_START_ALPHA = 0.55f
        private const val SHAPE_PROGRESS_START = 0.12f
        private const val WORKSPACE_START_SCALE = 0.95f
        private const val WORKSPACE_SETTLE_DURATION_MS = 320L

        fun show(
            launcher: LawnchairLauncher,
            targetView: View?,
            onFinished: () -> Unit = {},
        ): AppCloseOverlayView {
            val overlay = AppCloseOverlayView(launcher, targetView, onFinished)
            launcher.dragLayer.addView(overlay)
            overlay.start()
            return overlay
        }
    }
}
