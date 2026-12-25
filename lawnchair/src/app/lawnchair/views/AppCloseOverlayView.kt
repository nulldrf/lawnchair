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
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import app.lawnchair.LawnchairLauncher
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.app.animation.Interpolators
import com.android.launcher3.CellLayout
import com.android.launcher3.Flags.enableScalingRevealHomeAnimation
import com.android.launcher3.LauncherAnimUtils.SCALE_PROPERTY
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.anim.AnimatorListeners.forEndCallback
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.util.DynamicResource
import com.android.launcher3.views.FloatingIconView
import com.android.launcher3.views.FloatingIconView.SHAPE_PROGRESS_DURATION
import com.android.quickstep.util.RectFSpringAnim
import com.android.quickstep.util.RectFSpringAnim.DefaultSpringConfig
import com.android.quickstep.util.RectFSpringAnim.TaskbarHotseatSpringConfig
import com.android.quickstep.util.ScalingWorkspaceRevealAnim
import com.android.systemui.shared.system.QuickStepContract.getWindowCornerRadius
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * OEM-independent app-closing overlay that runs Launcher3 Android 16's actual
 * [RectFSpringAnim] (decoupled 2D X/Y/scale physics springs), [FloatingIconView]
 * (adaptive icon shape morphing), and [ScalingWorkspaceRevealAnim.SCALE_INTERPOLATOR]
 * workspace reveal—using a soft tinted window card in place of Quickstep's
 * `RemoteAnimationTarget.leash`.
 *
 * Guarantees:
 * - Works on any OEM (Samsung, Xiaomi, Oppo, OnePlus, etc.) without Quickstep or extra permissions.
 * - Never blocks touch input: any touch fast-finishes immediately and passes through to Home.
 * - Never leaves icons stuck invisible or workspace scaled down: [cleanup] is idempotent across
 *   animation end, cancel, touch, and detach.
 */
class AppCloseOverlayView(
    private val launcher: LawnchairLauncher,
    private val targetView: View?,
    private val onFinished: () -> Unit,
) : View(launcher) {

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val startRect = RectF()
    private val targetRect = RectF()
    private val currentRect = RectF()

    private var floatingIconView: FloatingIconView? = null
    private var springAnim: RectFSpringAnim? = null
    private var workspaceAnimator: AnimatorSet? = null
    private var scaledWorkspaceViews: List<View> = emptyList()

    private var startCornerRadius = 0f
    private var endCornerRadius = 0f
    private var currentCornerRadius = 0f
    private var cardAlpha = 0f
    private var cleanedUp = false

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        isClickable = false
        isFocusable = false
        cardPaint.color = resolveCardColor()
    }

    private fun resolveCardColor(): Int {
        val surfaceColor = ColorTokens.ColorBackground.resolveColor(launcher)
        val item = targetView?.tag as? ItemInfoWithIcon
        val iconAccent = item?.bitmap?.color ?: 0
        return if (iconAccent != 0) {
            ColorUtils.blendARGB(surfaceColor, iconAccent, 0.14f)
        } else {
            surfaceColor
        }
    }

    private fun getDefaultWindowTargetRect(w: Float, h: Float): RectF {
        val dp = launcher.deviceProfile
        val halfIconSize = dp.iconSizePx / 2f
        val targetX = w / 2f
        val targetY = h - dp.hotseatBarSizePx
        return RectF(
            targetX - halfIconSize,
            targetY - halfIconSize,
            targetX + halfIconSize,
            targetY + halfIconSize,
        )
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
        startCornerRadius = if (dp.deviceProperties.isMultiWindowMode) {
            0f
        } else {
            getWindowCornerRadius(launcher)
        }

        // Start slightly inset so the closing card feels already in motion on Home return.
        val insetX = w * (1f - START_CARD_SCALE) / 2f
        val insetY = h * (1f - START_CARD_SCALE) / 2f
        startRect.set(insetX, insetY, w - insetX, h - insetY)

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
        } else {
            targetRect.set(getDefaultWindowTargetRect(w, h))
        }

        if (targetRect.width() <= 0f || targetRect.height() <= 0f) {
            targetRect.set(getDefaultWindowTargetRect(w, h))
        }

        endCornerRadius = max(1f, targetRect.width()) / 2f

        val useTaskbarHotseatParams = dp.isTaskbarPresent && isInHotseat
        val anim = if (useTaskbarHotseatParams) {
            RectFSpringAnim(TaskbarHotseatSpringConfig(launcher, startRect, targetRect))
        } else {
            RectFSpringAnim(DefaultSpringConfig(launcher, dp, startRect, targetRect))
        }
        springAnim = anim

        val fiv = floatingIconView
        val windowAlphaThreshold = 1f - SHAPE_PROGRESS_DURATION
        if (fiv != null) {
            anim.addAnimatorListener(fiv)
            fiv.setOnTargetChangeListener(anim::onTargetPositionChanged)
            fiv.setFastFinishRunnable(anim::end)
        }

        anim.addOnUpdateListener(
            object : RectFSpringAnim.OnUpdateListener {
                override fun onUpdate(currentRectF: RectF, progress: Float) {
                    currentRect.set(currentRectF)
                    currentCornerRadius = Utilities.mapRange(
                        progress,
                        startCornerRadius,
                        endCornerRadius,
                    )
                    val fadeProgress = Interpolators.clampToProgress(
                        progress,
                        0f,
                        windowAlphaThreshold,
                    )
                    if (fiv != null) {
                        cardAlpha = 1f - fadeProgress
                        fiv.update(
                            fadeProgress,
                            currentRectF,
                            progress,
                            windowAlphaThreshold,
                            currentCornerRadius,
                            false,
                        )
                    } else {
                        cardAlpha = 1f - progress
                    }
                    invalidate()
                }
            },
        )

        anim.addAnimatorListener(forEndCallback(Runnable { cleanup() }))

        // Seed frame 0 immediately so neither the card nor FloatingIconView flashes at targetRect.
        currentRect.set(startRect)
        currentCornerRadius = startCornerRadius
        cardAlpha = 1f
        fiv?.update(0f, startRect, 0f, windowAlphaThreshold, startCornerRadius, false)

        workspaceAnimator = createWorkspaceSettleAnimator()?.also { it.start() }

        val velocity = if (enableScalingRevealHomeAnimation()) {
            PointF(0f, 0f)
        } else {
            val velocityPxPerS = DynamicResource.provider(launcher)
                .getDimension(R.dimen.unlock_staggered_velocity_dp_per_s)
            PointF(0f, -velocityPxPerS)
        }
        anim.start(launcher, dp, velocity)
    }

    private fun createWorkspaceSettleAnimator(): AnimatorSet? {
        val rawScale = launcher.deviceProfile.workspaceContentScale
        val startScale = if (rawScale in 0.80f..0.99f) rawScale else DEFAULT_WORKSPACE_START_SCALE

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
                SCALE_PROPERTY.set(view, startScale)
                val scaleAnim = ObjectAnimator.ofFloat(view, SCALE_PROPERTY, startScale, 1f).apply {
                    duration = WORKSPACE_REVEAL_DURATION_MS
                    interpolator = ScalingWorkspaceRevealAnim.SCALE_INTERPOLATOR
                }
                play(scaleAnim)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        restoreWorkspaceScale()
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        restoreWorkspaceScale()
                    }
                },
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (currentRect.isEmpty || cardAlpha <= 0.005f) return
        cardPaint.alpha = (cardAlpha * 255f).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(
            currentRect,
            currentCornerRadius,
            currentCornerRadius,
            cardPaint,
        )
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
        private const val START_CARD_SCALE = 1.0f
        private const val DEFAULT_WORKSPACE_START_SCALE = 0.92f
        private const val WORKSPACE_REVEAL_DURATION_MS = 500L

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
