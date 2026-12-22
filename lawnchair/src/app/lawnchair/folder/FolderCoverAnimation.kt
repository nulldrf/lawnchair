package app.lawnchair.folder

import android.graphics.Rect
import com.android.launcher3.BubbleTextView
import com.android.launcher3.DeviceProfile
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.views.BaseDragLayer

data class CoverOpenAnimationParams(
    @JvmField val initialScale: Float,
    @JvmField val posX: Int,
    @JvmField val posY: Int,
)

data class CoverCloseMorphData(
    @JvmField val coverItem: ItemInfo,
    @JvmField val endTranslationX: Float,
    @JvmField val endTranslationY: Float,
    @JvmField val endScale: Float,
)

/**
 * Animation helpers for folder cover mode, ported from upstream Lawnchair (#7731) and wired to
 * this fork's [FolderIcon.isCoverModeActive] / [FolderIcon.getCoverInfo] API.
 */
object FolderCoverAnimation {

    /**
     * Returns the active cover item for standard (non-enlarged) cover folders so that
     * [FolderAnimationManager] and [FolderSpringAnimatorSet] can apply cover-icon morph and
     * counter-scaling animations without affecting enlarged-folder animations.
     */
    fun getCoverItem(folderIcon: FolderIcon): ItemInfoWithIcon? {
        if (folderIcon.isEnlargedActive || !folderIcon.isCoverModeActive) return null
        return folderIcon.coverInfo
    }

    /** Fallback when spring animations are disabled. */
    @JvmStatic
    fun getDefaultCoverOpenAnimationParams(
        scaledRadius: Int,
        pivotX: Float,
        pivotY: Float,
        iconBounds: Rect,
        scale: Float,
        folderScale: Float,
        previewOffsetX: Int,
        previewOffsetY: Int,
    ): CoverOpenAnimationParams {
        val safeFolderScale = folderScale.takeIf { it.isFinite() && it > 0f } ?: 1f
        val targetX = (scaledRadius + previewOffsetX) / safeFolderScale
        val targetY = (scaledRadius + previewOffsetY) / safeFolderScale

        val posX =
            if (scale == 1f) {
                (targetX - iconBounds.centerX()).toInt()
            } else {
                (targetX - pivotX - scale * (iconBounds.centerX() - pivotX)).toInt()
            }

        val posY =
            if (scale == 1f) {
                (targetY - iconBounds.centerY()).toInt()
            } else {
                (targetY - pivotY - scale * (iconBounds.centerY() - pivotY)).toInt()
            }

        return CoverOpenAnimationParams(
            initialScale = scale,
            posX = posX,
            posY = posY,
        )
    }

    /** Default closing morph animation when spring animations are enabled. */
    @JvmStatic
    fun computeSpringCoverCloseMorphData(
        folder: Folder,
        dragLayer: BaseDragLayer<*>,
        deviceProfile: DeviceProfile,
        xDistance: Float,
        yDistance: Float,
        contentEndScale: Float,
    ): CoverCloseMorphData? {
        val coverItem = getCoverItem(folder.folderIcon) ?: return null
        if (folder.content.currentPage != 0) return null
        val coverView =
            folder.getItemsOnPage(0).firstOrNull { it.tag === coverItem } as? BubbleTextView
                ?: return null

        val iconSizePx = deviceProfile.iconSizePx
        val targetPts =
            floatArrayOf(
                ((folder.folderIcon.width - iconSizePx) / 2).toFloat(),
                folder.folderIcon.paddingTop.toFloat(),
            )
        val folderIconScale =
            dragLayer.getDescendantCoordRelativeToSelf(folder.folderIcon, targetPts)
        val targetSize = iconSizePx * folderIconScale

        val contentTL = floatArrayOf(0f, 0f)
        dragLayer.getDescendantCoordRelativeToSelf(folder.content, contentTL)

        val iconBounds = Rect()
        coverView.getIconBounds(iconBounds)
        val iconSize = coverView.iconSize.toFloat()
        if (!iconSize.isFinite() || iconSize <= 0f || !contentEndScale.isFinite() || contentEndScale <= 0f) {
            return null
        }
        val viewOrigin = floatArrayOf(0f, 0f)
        dragLayer.getDescendantCoordRelativeToSelf(coverView, viewOrigin)
        contentTL[0] -= folder.translationX
        contentTL[1] -= folder.translationY
        viewOrigin[0] -= folder.translationX
        viewOrigin[1] -= folder.translationY
        val iconTLInContentX = viewOrigin[0] - contentTL[0]
        val iconTLInContentY = viewOrigin[1] - contentTL[1]

        val pivotX = coverView.pivotX
        val pivotY = coverView.pivotY
        val endScale = targetSize / (contentEndScale * iconSize)
        val endTranslationX =
            (targetPts[0] - contentTL[0] - xDistance) / contentEndScale -
                iconTLInContentX -
                pivotX -
                endScale * (iconBounds.left - pivotX)
        val endTranslationY =
            (targetPts[1] - contentTL[1] - yDistance) / contentEndScale -
                iconTLInContentY -
                pivotY -
                endScale * (iconBounds.top - pivotY)
        return CoverCloseMorphData(
            coverItem = coverItem,
            endTranslationX = endTranslationX,
            endTranslationY = endTranslationY,
            endScale = endScale,
        )
    }
}
