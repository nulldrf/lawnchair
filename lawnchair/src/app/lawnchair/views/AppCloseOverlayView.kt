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
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import app.lawnchair.LawnchairLauncher
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.app.animation.Interpolators
import com.android.launcher3.BubbleTextView
import com.android.launcher3.CellLayout
import com.android.launcher3.LauncherAnimUtils.SCALE_PROPERTY
import com.android.launcher3.QuickstepTransitionManager.CONTENT_SCALE_DURATION
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.views.FloatingIconView.getLocationBoundsForView
import com.android.launcher3.views.FloatingIconViewCompanion.setPropertiesVisible
import kotlin.math.roundToInt

/**
 * Hardware-accelerated, OEM-independent app-closing overlay that mimics Launcher3 Android 16's
 * morph-to-icon and workspace zoom-in settle when returning Home without Quickstep or
 * GestureNavContract.
 *
 * Guarantees:
 * - Never blocks touch input: any touch cancels immediately and passes through to the home screen.
 * - Never leaves a target icon stuck invisible or workspace scaled down: [cleanup] is idempotent
 *   and runs on end, cancel, touch, and detach.
 * - Zero per-frame outline/bitmap allocations: draws directly on a hardware-accelerated Canvas.
 */
class AppCloseOverlayView(
    private val launcher: LawnchairLauncher,
    private val targetView: View?,
    private val onFinished: () -> Unit,
) : View(launcher) {

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val clipPath = Path()
    private val startRect = RectF()
    private val endRect = RectF()
    private val currentRect = RectF()
    private val iconBounds = Rect()

    private var iconDrawable: Drawable? = null
    private var hasTargetIcon = false
    private var iconHidden = false
    private var cleanedUp = false

    private var startCornerRadius = 0f
    private var endCornerRadius = 0f
    private var currentCornerRadius = 0f
    private var cardAlpha = 0f
    private var iconAlpha = 0f

    private var activeAnimator: AnimatorSet? = null
    private var scaledWorkspaceViews: List<View> = emptyList()

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        isClickable = false
        isFocusable = false
        cardPaint.color = resolveCardColor()
        startCornerRadius = WINDOW_CORNER_RADIUS_DP * resources.displayMetrics.density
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

    private fun resolveIconDrawable(view: View): Drawable? {
        if (view is BubbleTextView && view.tag is ItemInfoWithIcon) {
            val info = view.tag as ItemInfoWithIcon
            val shouldTheme = view.shouldUseTheme()
            val flags = if (shouldTheme) BitmapInfo.FLAG_THEMED else 0
            return info.newIcon(launcher, flags, shouldTheme)
        }
        if (view is BubbleTextView) {
            return view.icon?.constantState?.newDrawable()?.mutate()
        }
        if (view.tag is ItemInfoWithIcon) {
            return (view.tag as ItemInfoWithIcon).newIcon(launcher)
        }
        return null
    }

    fun start() {
        val dragLayer = launcher.dragLayer
        val w = dragLayer.width.toFloat()
        val h = dragLayer.height.toFloat()
        if (w <= 0f || h <= 0f) {
            cleanup(playSettle = false)
            return
        }

        // Start slightly inset so the card feels already in motion from the Home gesture release.
        val insetX = w * (1f - START_CARD_SCALE) / 2f
        val insetY = h * (1f - START_CARD_SCALE) / 2f
        startRect.set(insetX, insetY, w - insetX, h - insetY)

        val view = targetView
        if (view != null && view.isAttachedToWindow && view.width > 0 && view.height > 0) {
            getLocationBoundsForView(launcher, view, false, endRect, iconBounds)
            if (endRect.width() > 0f && endRect.height() > 0f) {
                iconDrawable = resolveIconDrawable(view)
                hasTargetIcon = iconDrawable != null
            }
        }

        if (hasTargetIcon && view != null) {
            endCornerRadius = minOf(endRect.width(), endRect.height()) * 0.5f
            setPropertiesVisible(view, false)
            iconHidden = true
        } else {
            // Center-collapse fallback when the app has no visible icon on the current home page.
            val fallbackInsetX = w * (1f - FALLBACK_END_SCALE) / 2f
            val fallbackInsetY = h * (1f - FALLBACK_END_SCALE) / 2f
            endRect.set(fallbackInsetX, fallbackInsetY, w - fallbackInsetX, h - fallbackInsetY)
            endCornerRadius = startCornerRadius * 1.4f
        }

        val morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (hasTargetIcon) MORPH_DURATION_MS else FALLBACK_DURATION_MS
            interpolator = Interpolators.EMPHASIZED_DECELERATE
            addUpdateListener { anim ->
                updateMorph(anim.animatedValue as Float)
                invalidate()
            }
        }

        val workspaceAnimator = createWorkspaceSettleAnimator()

        // Seed frame 0 before the first draw so there is no blank frame.
        updateMorph(0f)

        activeAnimator = AnimatorSet().apply {
            if (workspaceAnimator != null) {
                playTogether(morphAnimator, workspaceAnimator)
            } else {
                play(morphAnimator)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    cleanup(playSettle = !cancelled && hasTargetIcon)
                }
            })
            start()
        }
    }

    private fun updateMorph(t: Float) {
        currentRect.set(
            lerp(startRect.left, endRect.left, t),
            lerp(startRect.top, endRect.top, t),
            lerp(startRect.right, endRect.right, t),
            lerp(startRect.bottom, endRect.bottom, t),
        )
        currentCornerRadius = lerp(startCornerRadius, endCornerRadius, t)

        if (hasTargetIcon) {
            // Soft tinted window card fades away as the crisp app icon fades in cleanly.
            val cardFade = ((t - 0.15f) / 0.48f).coerceIn(0f, 1f)
            cardAlpha = (1f - cardFade) * 0.92f
            val iconFade = ((t - 0.08f) / 0.36f).coerceIn(0f, 1f)
            iconAlpha = iconFade
        } else {
            cardAlpha = (1f - t) * 0.85f
            iconAlpha = 0f
        }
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
                    duration = CONTENT_SCALE_DURATION.toLong()
                    interpolator = Interpolators.EMPHASIZED_DECELERATE
                }
                play(scaleAnim)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (currentRect.isEmpty) return

        val saveCount = canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(currentRect, currentCornerRadius, currentCornerRadius, Path.Direction.CW)
        canvas.clipPath(clipPath)

        if (cardAlpha > 0.005f) {
            cardPaint.alpha = (cardAlpha * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRect(currentRect, cardPaint)
        }

        val drawable = iconDrawable
        if (drawable != null && iconAlpha > 0.005f) {
            drawable.setBounds(
                currentRect.left.roundToInt(),
                currentRect.top.roundToInt(),
                currentRect.right.roundToInt(),
                currentRect.bottom.roundToInt(),
            )
            drawable.alpha = (iconAlpha * 255f).roundToInt().coerceIn(0, 255)
            drawable.draw(canvas)
        }

        canvas.restoreToCount(saveCount)
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        cancelImmediately()
        return false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cleanup(playSettle = false)
    }

    fun cancelImmediately() {
        activeAnimator?.cancel()
        cleanup(playSettle = false)
    }

    private fun cleanup(playSettle: Boolean) {
        if (cleanedUp) return
        cleanedUp = true

        activeAnimator = null

        if (iconHidden && targetView != null) {
            setPropertiesVisible(targetView, true)
            iconHidden = false
            if (playSettle && targetView.isAttachedToWindow) {
                playIconLandingSettle(targetView)
            }
        }

        if (scaledWorkspaceViews.isNotEmpty()) {
            scaledWorkspaceViews.forEach { view ->
                SCALE_PROPERTY.set(view, 1f)
            }
            scaledWorkspaceViews = emptyList()
            launcher.resumeExpensiveViewUpdates()
        }

        (parent as? ViewGroup)?.removeView(this)
        onFinished()
    }

    private fun playIconLandingSettle(view: View) {
        view.scaleX = ICON_SETTLE_START_SCALE
        view.scaleY = ICON_SETTLE_START_SCALE
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(ICON_SETTLE_DURATION_MS)
            .setInterpolator(Interpolators.DECELERATE_1_5)
            .start()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        private const val MORPH_DURATION_MS = 320L
        private const val FALLBACK_DURATION_MS = 260L
        private const val ICON_SETTLE_DURATION_MS = 120L
        private const val START_CARD_SCALE = 0.92f
        private const val FALLBACK_END_SCALE = 0.74f
        private const val DEFAULT_WORKSPACE_START_SCALE = 0.92f
        private const val ICON_SETTLE_START_SCALE = 0.94f
        private const val WINDOW_CORNER_RADIUS_DP = 28f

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
