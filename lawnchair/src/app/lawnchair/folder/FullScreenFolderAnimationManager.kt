package app.lawnchair.folder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.graphics.Rect
import app.lawnchair.util.getFolderAnimDuration
import com.android.app.animation.Interpolators
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderAnimationCreator
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.LauncherDelegate
import com.android.launcher3.views.ActivityContext

/**
 * M3 Expressive open/close animation manager for full-screen folders.
 *
 * Works identically across home screen folders, app drawer folders, custom tab folders,
 * and work profile folders by animating:
 * - Full-screen backdrop scrim + wallpaper depth zoom (or soft all-apps dim when in drawer)
 * - Rounded M3E folder card gliding gently from the tapped icon's direction
 * - Large centered folder title fading and rising into place above the card
 */
class FullScreenFolderAnimationManager(
    private val folder: Folder,
    private val folderIcon: FolderIcon?,
    private val activityContext: ActivityContext,
    private val launcherDelegate: LauncherDelegate,
) : FolderAnimationCreator {

    override fun createAnimatorSet(isOpening: Boolean): AnimatorSet {
        val context = folder.context
        val density = context.resources.displayMetrics.density
        val baseDuration = getFolderAnimDuration(context).toLong()
        val duration = if (isOpening) {
            baseDuration.coerceAtLeast(240L)
        } else {
            (baseDuration * 0.8f).toLong().coerceAtLeast(180L)
        }

        val interpolator = if (isOpening) {
            Interpolators.EMPHASIZED_DECELERATE
        } else {
            Interpolators.EMPHASIZED_ACCELERATE
        }

        val cardRect = folder.fullScreenCardRect
        val maxOffsetPx = 44f * density
        var fromOffsetX = 0f
        var fromOffsetY = 24f * density

        val dragLayer = activityContext.dragLayer
        if (folderIcon != null && dragLayer != null && !cardRect.isEmpty) {
            val iconRect = Rect()
            dragLayer.getDescendantRectRelativeToSelf(folderIcon, iconRect)
            if (!iconRect.isEmpty) {
                fromOffsetX = ((iconRect.centerX() - cardRect.centerX()) * 0.25f)
                    .coerceIn(-maxOffsetPx, maxOffsetPx)
                fromOffsetY = ((iconRect.centerY() - cardRect.centerY()) * 0.22f)
                    .coerceIn(-maxOffsetPx, maxOffsetPx)
            }
        }

        val titleSlidePx = 18f * density
        val launcher = activityContext as? Launcher
        val inAllApps = launcher != null && launcher.isInState(LauncherState.ALL_APPS)

        val startVal = if (isOpening) 0f else 1f
        val endVal = if (isOpening) 1f else 0f

        val progressAnim = ValueAnimator.ofFloat(startVal, endVal).apply {
            this.duration = duration
            this.interpolator = interpolator
            addUpdateListener { anim ->
                val p = anim.animatedValue as Float
                folder.setFullScreenAnimProgress(
                    p,
                    fromOffsetX * (1f - p),
                    fromOffsetY * (1f - p),
                    titleSlidePx * (1f - p),
                )
                launcher?.depthController?.folderZoom?.value = p
                if (inAllApps) {
                    launcher.appsView?.let { appsView ->
                        val s = 1f - 0.035f * p
                        appsView.scaleX = s
                        appsView.scaleY = s
                        appsView.alpha = 1f - 0.72f * p
                    }
                }
            }
        }

        // Prime initial frame before animation starts to prevent a 1-frame flash.
        folder.setFullScreenAnimProgress(
            startVal,
            fromOffsetX * (1f - startVal),
            fromOffsetY * (1f - startVal),
            titleSlidePx * (1f - startVal),
        )

        val set = AnimatorSet()
        set.play(progressAnim)
        set.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (isOpening) {
                        folder.setFullScreenAnimProgress(1f, 0f, 0f, 0f)
                    } else {
                        folder.setFullScreenAnimProgress(0f, 0f, 0f, 0f)
                        FolderAnimationSpringBuilderManager.resetLauncherScale(launcherDelegate)
                        FolderAnimationSpringBuilderManager.resetScrimAndZoom(launcherDelegate)
                    }
                }
            },
        )
        return set
    }
}
