package app.lawnchair.folder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.FloatProperty
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
import app.lawnchair.util.getFolderAnimDurationDelta
import app.lawnchair.util.resolveFolderBackgroundColor
import app.lawnchair.util.resolveFolderPreviewColor
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_FOLDER_ANIM
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherState
import com.android.launcher3.anim.SpringAnimationBuilder
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderAnimationCreator
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.LauncherDelegate
import com.android.launcher3.views.ActivityContext

/**
 * M3 Expressive spring animation manager for full-screen folders.
 *
 * Mirrors [FolderSpringAnimatorSet]'s spring physics so full-screen folders expand smoothly out
 * of the tapped folder icon on open (with subtle expressive bounce) and collapse cleanly back
 * into the folder icon on close (critically damped, zero wiggle), across home screen, app drawer,
 * custom tabs, and work profile.
 */
class FullScreenFolderAnimationManager(
    private val folder: Folder,
    private val folderIcon: FolderIcon?,
    private val activityContext: ActivityContext,
    private val launcherDelegate: LauncherDelegate,
) : FolderAnimationCreator {

    private class SpringDriver {
        var morph: Float = 0f
        var scrim: Float = 0f
        var alpha: Float = 0f
    }

    override fun createAnimatorSet(isOpening: Boolean): AnimatorSet {
        val context = folder.context
        val density = context.resources.displayMetrics.density
        val cardRect = folder.fullScreenCardRect
        val endRadius = 32f * density

        val startRect = computeIconStartRect(cardRect, density)
        val startRadius = computeIconStartRadius(startRect, density)

        folder.beginFullScreenAnimation(startRect, startRadius, endRadius)

        val titleSlidePx = 22f * density
        val launcher = activityContext as? Launcher
        val inAllApps = launcher != null && launcher.isInState(LauncherState.ALL_APPS)

        val driver = SpringDriver().apply {
            val initial = if (isOpening) 0f else 1f
            morph = initial
            scrim = initial
            alpha = initial
        }

        val initialColor = resolveFolderPreviewColor(context)
        val finalColor = resolveFolderBackgroundColor(context)
        val bg = folder.background as? GradientDrawable
        bg?.mutate()
        val colorEvaluator = ArgbEvaluator()

        val applyMorph: (Float) -> Unit = { m ->
            folder.setFullScreenMorphProgress(m)
            val colorFraction = m.coerceIn(0f, 1f)
            bg?.setColor(colorEvaluator.evaluate(colorFraction, initialColor, finalColor) as Int)
        }

        val applyScrim: (Float) -> Unit = { s ->
            val clamped = s.coerceIn(0f, 1f)
            folder.setFullScreenScrimProgress(clamped)
            launcher?.depthController?.folderZoom?.value = WALLPAPER_ZOOM * clamped
            if (inAllApps) {
                launcher.appsView?.let { appsView ->
                    val scale = 1f - 0.035f * clamped
                    appsView.scaleX = scale
                    appsView.scaleY = scale
                    appsView.alpha = 1f - 0.72f * clamped
                }
            } else if (launcher != null) {
                val scale = 1f - (1f - LAUNCHER_SCALE) * clamped
                val workspace = launcher.workspace
                val hotseat = launcher.hotseat
                workspace.setPivotToScaleWithSelf(hotseat)
                WORKSPACE_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM).set(workspace, scale)
                HOTSEAT_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM).set(hotseat, scale)
            }
        }

        val applyAlpha: (Float) -> Unit = { a ->
            val clamped = a.coerceIn(0f, 1f)
            folder.setFullScreenContentAlpha(clamped, titleSlidePx * (1f - clamped))
        }

        // Prime t=0 state immediately so there is no 1-frame flash before the spring ticks.
        applyMorph(driver.morph)
        applyScrim(driver.scrim)
        applyAlpha(driver.alpha)

        val animatorSet = AnimatorSet()

        val startVal = if (isOpening) 0f else 1f
        val endVal = if (isOpening) 1f else 0f

        // 1. Card & icons geometry spring (expressive bounce on open, crisp critically damped on close).
        val morphAnim = SpringAnimationBuilder(context)
            .setStiffness(STIFFNESS_SHAPE_POSITION)
            .setDampingRatio(if (isOpening) DAMPING_OPEN else DAMPING_CLOSE)
            .setStartValue(startVal)
            .setEndValue(endVal)
            .setMinimumVisibleChange(MIN_VISIBLE_CHANGE_SCALE)
            .build(driver, MORPH_PROPERTY)
            .apply {
                addUpdateListener { applyMorph(driver.morph) }
            }

        // 2. Scrim, wallpaper zoom, and workspace/all-apps scale spring.
        val scrimAnim = SpringAnimationBuilder(context)
            .setStiffness(STIFFNESS_LAUNCHER_SCRIM)
            .setDampingRatio(DAMPING_LAUNCHER_SCRIM)
            .setStartValue(startVal)
            .setEndValue(endVal)
            .setMinimumVisibleChange(MIN_VISIBLE_CHANGE_ALPHA)
            .build(driver, SCRIM_PROPERTY)
            .apply {
                addUpdateListener { applyScrim(driver.scrim) }
            }

        // 3. Title & content alpha spring (slight delay on open so icon expands first, immediate on close).
        val alphaAnim = SpringAnimationBuilder(context)
            .setStiffness(STIFFNESS_ALPHA)
            .setDampingRatio(DAMPING_ALPHA)
            .setStartValue(startVal)
            .setEndValue(endVal)
            .setMinimumVisibleChange(MIN_VISIBLE_CHANGE_ALPHA)
            .build(driver, ALPHA_PROPERTY)
            .apply {
                startDelay = if (isOpening) 36L else 0L
                addUpdateListener { applyAlpha(driver.alpha) }
            }

        animatorSet.playTogether(morphAnim, scrimAnim, alphaAnim)

        val delta = getFolderAnimDurationDelta(context)
        if (delta != 0) {
            adjustAnimatorDurations(animatorSet, delta)
        }

        animatorSet.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    bg?.setColor(finalColor)
                    folder.endFullScreenAnimation(isOpening)
                    if (!isOpening) {
                        FolderAnimationSpringBuilderManager.resetLauncherScale(launcherDelegate)
                        FolderAnimationSpringBuilderManager.resetScrimAndZoom(launcherDelegate)
                    }
                }
            },
        )

        return animatorSet
    }

    private fun computeIconStartRect(cardRect: Rect, density: Float): RectF {
        val dragLayer = activityContext.dragLayer
        if (folderIcon != null && dragLayer != null) {
            val iconRect = Rect()
            val scale = dragLayer.getDescendantRectRelativeToSelf(folderIcon, iconRect)
            val safeScale = if (scale.isFinite() && scale > 0f) scale else 1f
            if (!iconRect.isEmpty) {
                val dp = activityContext.deviceProfile
                val iconDiameter = if (folderIcon.isEnlargedActive && folderIcon.enlargedCardSidePx > 0f) {
                    folderIcon.enlargedCardSidePx * safeScale
                } else {
                    val base = dp.folderIconSizePx.coerceAtLeast(1).toFloat()
                    base * safeScale
                }
                val cx = iconRect.centerX().toFloat()
                // Preview sits near the top of FolderIcon (above the label) for normal icons.
                val cy = if (folderIcon.isEnlargedActive) {
                    iconRect.centerY().toFloat()
                } else {
                    iconRect.top + folderIcon.paddingTop * safeScale + iconDiameter / 2f
                }
                val half = iconDiameter / 2f
                return RectF(cx - half, cy - half, cx + half, cy + half)
            }
        }
        val fallbackSize = 56f * density
        val cx = cardRect.centerX().toFloat()
        val cy = cardRect.centerY().toFloat()
        return RectF(cx - fallbackSize / 2f, cy - fallbackSize / 2f, cx + fallbackSize / 2f, cy + fallbackSize / 2f)
    }

    private fun computeIconStartRadius(startRect: RectF, density: Float): Float {
        if (folderIcon != null && folderIcon.isEnlargedActive) {
            return 24f * density
        }
        return (minOf(startRect.width(), startRect.height()) * 0.42f).coerceAtLeast(16f * density)
    }

    private fun adjustAnimatorDurations(animator: Animator, delta: Int) {
        if (animator is AnimatorSet) {
            animator.childAnimations.forEach { adjustAnimatorDurations(it, delta) }
        } else if (animator !is ObjectAnimator) {
            animator.duration = (animator.duration + delta).coerceAtLeast(1L)
        }
    }

    companion object {
        private const val LAUNCHER_SCALE = 0.975f
        private const val WALLPAPER_ZOOM = 0.125f
        private const val STIFFNESS_SHAPE_POSITION = 380f
        private const val DAMPING_OPEN = 0.80f
        private const val DAMPING_CLOSE = 0.99f
        private const val STIFFNESS_LAUNCHER_SCRIM = 380f
        private const val DAMPING_LAUNCHER_SCRIM = 0.98f
        private const val STIFFNESS_ALPHA = 1600f
        private const val DAMPING_ALPHA = 0.90f

        private val MORPH_PROPERTY = object : FloatProperty<SpringDriver>("morph") {
            override fun setValue(driver: SpringDriver, value: Float) {
                driver.morph = value
            }

            override fun get(driver: SpringDriver): Float = driver.morph
        }

        private val SCRIM_PROPERTY = object : FloatProperty<SpringDriver>("scrim") {
            override fun setValue(driver: SpringDriver, value: Float) {
                driver.scrim = value
            }

            override fun get(driver: SpringDriver): Float = driver.scrim
        }

        private val ALPHA_PROPERTY = object : FloatProperty<SpringDriver>("alpha") {
            override fun setValue(driver: SpringDriver, value: Float) {
                driver.alpha = value
            }

            override fun get(driver: SpringDriver): Float = driver.alpha
        }
    }
}
