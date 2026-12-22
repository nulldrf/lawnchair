/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.folder

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import app.lawnchair.folder.FolderCoverAnimation
import com.android.launcher3.Utilities
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.folder.ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getBubbleTextView
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getPreviewIconsOnPage

/** Animation Values for animating icons inside Folder Content */
data class IconAnimationData(
    /** icon in folder content to animate */
    val icon: View,
    /** delay for animating this icon */
    val iconDelay: Int,
    /** icons to display in Folder Preview */
    val itemsInPreview: List<View>,
    /** x distance to translate this icon */
    val xDistance: Float,
    /** y distance to translate this icon */
    val yDistance: Float,
    /** initial scale of this icon when folder is closed */
    val initialIconScale: Float,
    /** if folder is opening or closing */
    val isOpening: Boolean,
    /** if set, icon is counter-scaled against this container to keep a constant on-screen size */
    val counterScaleContainer: View? = null,
    /** LC-Note: if the icon is a cover icon */
    val isCoverIcon: Boolean = false,
    /** LC-Note: to hide other preview icons */
    val isSecondaryCoverItem: Boolean = false,
) {

    companion object Factory {
        private const val ICON_DELAY_INCREMENT = 5

        /**
         * Animates the icons within the folder. Icons start at the Preview Icon scale and then are
         * translated and scaled to the final folder content icon size. Their animations are also
         * delayed one by one from top left to bottom right.
         */
        fun Folder.getIconAnimationDataList(
            folderAnimationData: FolderAnimationData,
        ): List<IconAnimationData> {
            val isOpening = folderAnimationData.isOpening
            // current page data
            val page = content.currentPage
            val folderItemsOnPage = getItemsOnPage(page)
            val numItemsOnPage = folderItemsOnPage.size
            // layout and preview data
            val isEnlarged = folderIcon.isEnlargedActive
            val isEnlargedHero = folderIcon.isEnlargedHeroMode
            val itemsInPreview: List<View> =
                when {
                    isEnlargedHero -> emptyList()
                    isEnlarged ->
                        if (page == 0) {
                            folderItemsOnPage.take(
                                folderIcon.getEnlargedVisiblePreviewCount(numItemsOnPage)
                            )
                        } else {
                            emptyList()
                        }
                    else -> getPreviewIconsOnPage(this, page)
                }
            val shortcutsAndWidgets = content.getPageAt(0)?.shortcutsAndWidgets
            val mTmpParams = PreviewItemDrawingParams(0f, 0f, 0f)
            val tmpSlotRect = RectF()
            val layoutRule = folderIcon.layoutRule
            val safeFolderScale =
                folderAnimationData.folderScale.takeIf { it.isFinite() && it > 0f } ?: 1f

            val coverItem = FolderCoverAnimation.getCoverItem(folderIcon)
            val isCoverMode = coverItem != null
            val coverMorphData = folderAnimationData.coverMorphData

            // We delay the animation of each icon from top left to bottom right for 1x1 folders.
            // Enlarged 2x2 folders keep zero delay so icons stay in exact lockstep with content
            // scaling during open and close.
            var iconDelay =
                when {
                    isEnlarged -> 0
                    isOpening -> 0
                    else -> numItemsOnPage * ICON_DELAY_INCREMENT
                }
            val iconDataList = mutableListOf<IconAnimationData>()

            for (i in 0..<numItemsOnPage) {
                val currentIcon = folderItemsOnPage[i]
                // Calculate the final values in the LayoutParams.
                val iconLayoutParams = currentIcon.layoutParams as CellLayoutLayoutParams
                iconLayoutParams.isLockedToGrid = true
                shortcutsAndWidgets?.setupLp(currentIcon)

                val baseIconSize =
                    getBubbleTextView(currentIcon)
                        .iconSize
                        .toFloat()
                        .takeIf { it.isFinite() && it > 0f } ?: 1f

                val isCoverIcon = isCoverMode && page == 0 && currentIcon.tag === coverItem
                val coverMorph = coverMorphData?.takeIf { it.coverItem === currentIcon.tag }

                val initialIconScale: Float
                val xDistance: Float
                val yDistance: Float

                if (isEnlargedHero) {
                    // Enlarged Cover Mode / Custom Folder Icon: icons scale uniformly with
                    // folder.content from the 2x2 card footprint while staying centered inside it.
                    initialIconScale = 1f
                    currentIcon.scaleX = 1f
                    currentIcon.scaleY = 1f

                    val cardSide = folderIcon.enlargedCardSidePx
                    val extraX =
                        ((cardSide - layoutParams.width * safeFolderScale) / 2f).coerceAtLeast(0f)
                    val extraY =
                        ((cardSide - contentAreaHeight * safeFolderScale) / 2f).coerceAtLeast(0f)
                    xDistance =
                        (if (Utilities.isRtl(context.resources)) -extraX else extraX) /
                            safeFolderScale
                    yDistance = extraY / safeFolderScale
                } else if (
                    isEnlarged &&
                        folderIcon.getEnlargedAnimationSlotRect(i, numItemsOnPage, tmpSlotRect)
                ) {
                    // Normal enlarged 2x2 grid: track each icon's exact closed slot size & center
                    // (full quadrant size for primary apps, mini-cluster size for overflow apps).
                    val previewIconSize = tmpSlotRect.width()
                    val iconScale =
                        (previewIconSize / baseIconSize).takeIf { it.isFinite() && it > 0f } ?: 1f
                    initialIconScale =
                        (iconScale / safeFolderScale).takeIf { it.isFinite() && it > 0f } ?: 1f
                    val startScale = if (isOpening) initialIconScale else 1f
                    currentIcon.scaleX = startScale
                    currentIcon.scaleY = startScale

                    val w = iconLayoutParams.width.toFloat()
                    val h = iconLayoutParams.height.toFloat()
                    val drawableCenterY = currentIcon.paddingTop + baseIconSize / 2f
                    val targetCenterX =
                        (tmpSlotRect.centerX() + folderAnimationData.scaledPreviewOffsetX) /
                            safeFolderScale
                    val targetCenterY =
                        (tmpSlotRect.centerY() + folderAnimationData.folderRadiusDifference) /
                            safeFolderScale
                    xDistance = targetCenterX - iconLayoutParams.x - w / 2f
                    yDistance =
                        targetCenterY -
                            iconLayoutParams.y -
                            h / 2f -
                            (drawableCenterY - h / 2f) * initialIconScale
                } else if (isCoverIcon) {
                    val btv = getBubbleTextView(currentIcon)
                    val iconBounds = Rect().apply {
                        if (isOpening) {
                            set(0, 0, baseIconSize.toInt(), baseIconSize.toInt())
                            offset((iconLayoutParams.width - baseIconSize.toInt()) / 2, btv.paddingTop)
                        } else {
                            btv.getIconBounds(this)
                        }
                    }
                    val coverParams = FolderCoverAnimation.getDefaultCoverOpenAnimationParams(
                        scaledRadius = folderIcon.mBackground.scaledRadius,
                        pivotX = btv.pivotX,
                        pivotY = btv.pivotY,
                        iconBounds = iconBounds,
                        scale = coverMorph?.endScale ?: 1f,
                        folderScale = safeFolderScale,
                        previewOffsetX = folderAnimationData.scaledPreviewOffsetX,
                        previewOffsetY = folderAnimationData.folderRadiusDifference,
                    )
                    initialIconScale = coverParams.initialScale
                    xDistance = coverMorph?.endTranslationX ?: (coverParams.posX - iconLayoutParams.x).toFloat()
                    yDistance = coverMorph?.endTranslationY ?: (coverParams.posY - iconLayoutParams.y).toFloat()
                    val startScale = if (isOpening) initialIconScale else 1f
                    currentIcon.scaleX = startScale
                    currentIcon.scaleY = startScale
                } else {
                    // Match scale of icons in the preview of the items on the first page.
                    val previewIconScale = layoutRule.scaleForItem(numItemsOnPage, page)
                    val previewIconSize = layoutRule.iconSize * previewIconScale
                    val iconScale =
                        (previewIconSize / baseIconSize).takeIf { it.isFinite() && it > 0f } ?: 1f

                    // Scale when folder closed
                    initialIconScale =
                        (iconScale / safeFolderScale).takeIf { it.isFinite() && it > 0f } ?: 1f
                    // Scale when folder open
                    val finalIconScale = 1f
                    // Scale to start with in Animation
                    val startScale = if (isOpening) initialIconScale else finalIconScale
                    currentIcon.scaleX = startScale
                    currentIcon.scaleY = startScale

                    val pageLayoutCount =
                        if (numItemsOnPage < MAX_NUM_ITEMS_IN_PREVIEW && page > 0) {
                            // If not on first page, we don't want preview items to position in a
                            // circle.
                            MAX_NUM_ITEMS_IN_PREVIEW
                        } else {
                            numItemsOnPage
                        }
                    // Match positions of the icons in the folder with their positions in the
                    // preview
                    layoutRule.computeSpringAnimationItemParams(
                        i,
                        pageLayoutCount,
                        page,
                        mTmpParams,
                    )

                    // The PreviewLayoutRule assumes that the icon size takes up the entire width so
                    // we offset by the actual size.
                    val iconOffsetX =
                        ((iconLayoutParams.width - baseIconSize) * iconScale).toInt() / 2

                    // Calculate positions for each icon
                    val iconPositionX =
                        ((mTmpParams.transX -
                                iconOffsetX +
                                folderAnimationData.scaledPreviewOffsetX) / safeFolderScale)
                            .toInt()
                    val paddingTop = currentIcon.paddingTop * iconScale
                    val iconPositionY =
                        ((mTmpParams.transY +
                                folderAnimationData.folderRadiusDifference -
                                paddingTop) / safeFolderScale)
                            .toInt()
                    xDistance = (iconPositionX - iconLayoutParams.x).toFloat()
                    yDistance = (iconPositionY - iconLayoutParams.y).toFloat()
                }

                val effectiveInitialScale = if (isOpening) initialIconScale else coverMorph?.endScale ?: initialIconScale
                val effectiveIconDelay = if (coverMorph != null) 0 else iconDelay

                iconDataList.add(
                    IconAnimationData(
                        icon = currentIcon,
                        iconDelay = effectiveIconDelay,
                        itemsInPreview = itemsInPreview,
                        xDistance = xDistance,
                        yDistance = yDistance,
                        initialIconScale = effectiveInitialScale,
                        isOpening = isOpening,
                        counterScaleContainer = if (isCoverIcon) content else null,
                        isCoverIcon = isCoverIcon,
                        isSecondaryCoverItem = isCoverMode && page == 0 && currentIcon.tag !== coverItem && !folderAnimationData.isOpening,
                    ),
                )
                if (!isEnlarged) {
                    if (isOpening) {
                        iconDelay += ICON_DELAY_INCREMENT
                    } else {
                        iconDelay -= ICON_DELAY_INCREMENT
                    }
                }
            }
            return iconDataList
        }
    }
}
