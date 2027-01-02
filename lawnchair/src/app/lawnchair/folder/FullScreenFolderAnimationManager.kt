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
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA
import androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
import app.lawnchair.util.getFolderAnimDurationDelta
import app.lawnchair.util.resolveFolderBackgroundColor
import app.lawnchair.util.resolveFolderPreviewColor
import com.android.launcher3.BubbleTextView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_FOLDER_ANIM
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherState
import com.android.launcher3.anim.SpringAnimationBuilder
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderAnimationCreator
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.LauncherDelegate
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.views.ActivityContext
import kotlin.math.roundToInt

/**
 * M3 Expressive spring animation manager for full-screen folders.
 *
 * Tracks the exact [FolderIcon] position on screen, morphs its actual [ShapeDelegate] shape
 * smoothly into the full-screen rounded card (and back with zero end-of-animation jump), and
 * tracks each preview app icon between its closed slot inside the folder icon and its open grid
 * position inside the full-screen card.
 */
class FullScreenFolderAnimationManager(
    private val folder: Folder,
    private val folderIcon: FolderIcon?,
    private val activityContext: ActivityContext,
    private val launcherDelegate: LauncherDelegate,
    private val shapeDelegate: ShapeDelegate,
) : FolderAnimationCreator {

    private class SpringDriver {
        var morph: Float = 0f
        var scrim: Float = 0f
        var alpha: Float = 0f
    }

    private data class IconTrack(
        val icon: View,
        val btv: BubbleTextView,
        val isPreview: Boolean,
        val closedScale: Float,
        val closedTx: Float,
        val closedTy: Float,
    )

    private data class SavedClipState(
        val viewGroup: ViewGroup,
        val clipChildren: Boolean,
        val clipToPadding: Boolean,
    )

    override fun createAnimatorSet(isOpening: Boolean): AnimatorSet {
        // Reset workspace/hotseat/all-apps scale before measuring FolderIcon so closing
        // targets the exact resting unscaled icon coordinates with zero jump.
        FolderAnimationSpringBuilderManager.resetLauncherScale(launcherDelegate)

        val context = folder.context
        val density = context.resources.displayMetrics.density
        val cardRect = folder.fullScreenCardRect
        val endRadius = 32f * density

        val startRect = RectF()
        val scaleRelativeToDragLayer = computeIconStartRect(cardRect, density, startRect)
        val startRadius = computeIconStartRadius(startRect, density)
        val startRectInt = Rect(
            startRect.left.roundToInt(),
            startRect.top.roundToInt(),
            startRect.right.roundToInt(),
            startRect.bottom.roundToInt(),
        )

        folder.beginFullScreenAnimation(startRect, startRadius, endRadius)

        val titleSlidePx = 22f * density
        val launcher = activityContext as? Launcher
        val inAllApps = launcher != null && launcher.isInState(LauncherState.ALL_APPS)

        val isCover = folderIcon != null &&
            folderIcon.usesSingleIconPresentation() &&
            !folderIcon.isEnlargedActive
        val isEnlarged = folderIcon != null && folderIcon.isEnlargedActive
        val isEnlargedHero = folderIcon != null && folderIcon.isEnlargedHeroMode

        val page = folder.content.currentPage
        val itemsOnPage = folder.getItemsOnPage(page)
        val cellLayout = folder.content.getPageAt(page)
        val shortcutsAndWidgets = cellLayout?.shortcutsAndWidgets

        // Allow icons to travel freely from any FolderIcon position (e.g. hotseat or top row)
        // into the full-screen card while Folder.dispatchDraw clips everything to mClipPath.
        val savedClips = buildList {
            listOfNotNull<ViewGroup>(folder.content, cellLayout, shortcutsAndWidgets).forEach { vg ->
                add(SavedClipState(vg, vg.clipChildren, vg.clipToPadding))
                vg.clipChildren = false
                vg.clipToPadding = false
            }
        }

        val iconTracks = buildIconTracks(
            itemsOnPage = itemsOnPage,
            page = page,
            cardRect = cardRect,
            startRect = startRect,
            scaleRelativeToDragLayer = scaleRelativeToDragLayer,
            cellOriginX = cardRect.left + folder.content.paddingLeft + (cellLayout?.paddingLeft ?: 0),
            cellOriginY = cardRect.top + folder.content.paddingTop + (cellLayout?.paddingTop ?: 0),
            isCover = isCover,
            isEnlarged = isEnlarged,
            isEnlargedHero = isEnlargedHero,
        )

        val driver = SpringDriver().apply {
            val initial = if (isOpening) 0f else 1f
            morph = initial
            scrim = initial
            alpha = initial
        }

        val finalBaseColor = resolveFolderBackgroundColor(context)
        val finalColorWithAlpha = ColorUtils.setAlphaComponent(
            finalBaseColor,
            folder.fullScreenBaseBgAlpha,
        )
        val initialColor = if (isCover) {
            ColorUtils.setAlphaComponent(finalBaseColor, 0)
        } else {
            resolveFolderPreviewColor(context)
        }
        val bg = folder.background as? GradientDrawable
        bg?.mutate()
        val colorEvaluator = ArgbEvaluator()

        val applyMorph: (Float) -> Unit = { m ->
            folder.setFullScreenMorphProgress(m)
            val colorFraction = m.coerceIn(0f, 1f)
            bg?.setColor(
                colorEvaluator.evaluate(colorFraction, initialColor, finalColorWithAlpha) as Int,
            )
            val oneMinusM = 1f - m
            for (i in iconTracks.indices) {
                val track = iconTracks[i]
                val scale = (track.closedScale + (1f - track.closedScale) * m).coerceAtLeast(0.05f)
                track.icon.scaleX = scale
                track.icon.scaleY = scale
                track.icon.translationX = track.closedTx * oneMinusM
                track.icon.translationY = track.closedTy * oneMinusM
            }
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
            for (i in iconTracks.indices) {
                val track = iconTracks[i]
                track.icon.alpha = if (track.isPreview) 1f else clamped
                BubbleTextView.TEXT_ALPHA_PROPERTY.setValue(track.btv, clamped)
            }
        }

        // Prime t=0 state immediately so there is no 1-frame flash before the spring ticks.
        applyMorph(driver.morph)
        applyScrim(driver.scrim)
        applyAlpha(driver.alpha)

        val animatorSet = AnimatorSet()

        val startVal = if (isOpening) 0f else 1f
        val endVal = if (isOpening) 1f else 0f

        // 1. Exact ShapeDelegate clip reveal morph (same spring stiffness/damping as morphAnim).
        val shapeRevealAnim = shapeDelegate.createRevealAnimator(
            target = folder,
            startRect = startRectInt,
            endRect = cardRect,
            endRadius = endRadius,
            isReversed = !isOpening,
        )

        // 2. Per-icon position/scale & background color morph spring.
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

        // 3. Scrim, wallpaper zoom, and workspace/all-apps scale spring.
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

        // 4. Title, footer, icon labels, and non-preview icon alpha spring.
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

        animatorSet.playTogether(shapeRevealAnim, morphAnim, scrimAnim, alphaAnim)

        val delta = getFolderAnimDurationDelta(context)
        if (delta != 0) {
            adjustAnimatorDurations(animatorSet, delta)
        }

        animatorSet.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    for (i in iconTracks.indices) {
                        val track = iconTracks[i]
                        track.icon.translationX = 0f
                        track.icon.translationY = 0f
                        track.icon.scaleX = 1f
                        track.icon.scaleY = 1f
                        track.icon.alpha = 1f
                        track.icon.pivotX = track.icon.width / 2f
                        track.icon.pivotY = track.icon.height / 2f
                        BubbleTextView.TEXT_ALPHA_PROPERTY.setValue(track.btv, 1f)
                    }
                    savedClips.forEach { state ->
                        state.viewGroup.clipChildren = state.clipChildren
                        state.viewGroup.clipToPadding = state.clipToPadding
                    }
                    bg?.setColor(finalBaseColor)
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

    private fun buildIconTracks(
        itemsOnPage: List<View>,
        page: Int,
        cardRect: Rect,
        startRect: RectF,
        scaleRelativeToDragLayer: Float,
        cellOriginX: Int,
        cellOriginY: Int,
        isCover: Boolean,
        isEnlarged: Boolean,
        isEnlargedHero: Boolean,
    ): List<IconTrack> {
        val shortcutsAndWidgets = folder.content.getPageAt(page)?.shortcutsAndWidgets
        val dp = activityContext.deviceProfile
        val numItems = itemsOnPage.size
        val coverItem = if (isCover && folderIcon != null) {
            FolderCoverAnimation.getCoverItem(folderIcon)
        } else {
            null
        }
        val previewIcons: Set<View> = when {
            isCover -> itemsOnPage.filter { page == 0 && it.tag === coverItem }.toSet()
                .ifEmpty { if (page == 0) itemsOnPage.take(1).toSet() else emptySet() }

            isEnlargedHero -> emptySet()

            isEnlarged && folderIcon != null -> if (page == 0) {
                itemsOnPage.take(folderIcon.getEnlargedVisiblePreviewCount(numItems)).toSet()
            } else {
                emptySet()
            }

            else -> FolderAnimationSpringBuilderManager.getPreviewIconsOnPage(folder, page).toSet()
        }

        val tmpSlot = RectF()
        val tracks = ArrayList<IconTrack>(numItems)

        for (i in 0 until numItems) {
            val icon = itemsOnPage[i]
            val lp = icon.layoutParams as? CellLayoutLayoutParams ?: continue
            lp.isLockedToGrid = true
            shortcutsAndWidgets?.setupLp(icon)

            val btv = FolderAnimationSpringBuilderManager.getBubbleTextView(icon)
            val baseIconSize = btv.iconSize.toFloat()
                .takeIf { it.isFinite() && it > 0f }
                ?: dp.iconSizePx.toFloat().coerceAtLeast(1f)

            val pivotX = lp.width / 2f
            val pivotY = icon.paddingTop + baseIconSize / 2f
            icon.pivotX = pivotX
            icon.pivotY = pivotY

            val openCenterX = cellOriginX + lp.x + pivotX
            val openCenterY = cellOriginY + lp.y + pivotY

            val isPreview = icon in previewIcons
            val targetCenterX: Float
            val targetCenterY: Float
            val targetSize: Float

            if (folderIcon != null &&
                folderIcon.getFullScreenPreviewItemSlot(i, numItems, page, tmpSlot)
            ) {
                targetSize = tmpSlot.width() * scaleRelativeToDragLayer
                targetCenterX = startRect.left + tmpSlot.centerX() * scaleRelativeToDragLayer
                targetCenterY = startRect.top + tmpSlot.centerY() * scaleRelativeToDragLayer
            } else if (isCover && isPreview) {
                targetSize = startRect.width()
                targetCenterX = startRect.centerX()
                targetCenterY = startRect.centerY()
            } else {
                targetSize = startRect.width() * 0.45f
                targetCenterX = startRect.centerX()
                targetCenterY = startRect.centerY()
            }

            val closedScale = (targetSize / baseIconSize)
                .takeIf { it.isFinite() && it > 0f }
                ?.coerceIn(0.15f, 1.5f)
                ?: 0.5f

            tracks.add(
                IconTrack(
                    icon = icon,
                    btv = btv,
                    isPreview = isPreview,
                    closedScale = closedScale,
                    closedTx = targetCenterX - openCenterX,
                    closedTy = targetCenterY - openCenterY,
                ),
            )
        }
        return tracks
    }

    private fun computeIconStartRect(cardRect: Rect, density: Float, outRect: RectF): Float {
        val dragLayer = activityContext.dragLayer
        if (folderIcon != null && dragLayer != null) {
            val scale = folderIcon.getFullScreenPreviewBounds(dragLayer, outRect)
            if (!outRect.isEmpty) {
                return scale
            }
        }
        val fallbackSize = 56f * density
        val cx = cardRect.centerX().toFloat()
        val cy = cardRect.centerY().toFloat()
        outRect.set(
            cx - fallbackSize / 2f,
            cy - fallbackSize / 2f,
            cx + fallbackSize / 2f,
            cy + fallbackSize / 2f,
        )
        return 1f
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
