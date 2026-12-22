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
import android.view.View
import com.android.launcher3.Utilities
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getBubbleTextView
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getPreviewIconsOnPage
import com.android.launcher3.views.BaseDragLayer

import app.lawnchair.folder.CoverCloseMorphData
import app.lawnchair.folder.FolderCoverAnimation
import app.lawnchair.util.getFolderAnimDuration

/** Position and Scale values for animating opened/closed [Folder] */
data class FolderAnimationData(
    /** is folder opening or closing */
    val isOpening: Boolean,
    /** scale to set folder to */
    val startScale: Float,
    /** ratio of folder scale to drag layer scale */
    val folderScale: Float,
    /** x distance to translate folder */
    val xDistance: Float,
    /** y distance to translate folder */
    val yDistance: Float,
    /** change in content area height from scaling */
    val contentHeightDifference: Float,
    /** change in preview background radius from scaling */
    val folderRadiusDifference: Int,
    /** initial scale of folder icon before animation */
    val initialFolderScale: Float,
    /** initial size of preview background before animation */
    val initialFolderSize: Float,
    /** initial x offset of folder content */
    val previewOffsetX: Int,
    /** scaled offset X for folder preview */
    val scaledPreviewOffsetX: Int,
    /** initial y padding of folder content */
    val contentOffsetY: Int,
    /** default duration */
    val defaultDuration: Int,
    /** LC-Note: cover morph data when closing in cover mode */
    val coverMorphData: CoverCloseMorphData? = null,
) {

    companion object Factory {
        fun Folder.getAnimationData(isOpening: Boolean): FolderAnimationData {
            /** Calculates all values required for Folder Animators. */
            // Position and Scale values
            val layoutParams = layoutParams as BaseDragLayer.LayoutParams
            val previewBackground = folderIcon.mBackground

            val isEnlarged = folderIcon.isEnlargedActive
            if (!isEnlarged && folderIcon.layoutRule.iconSize <= 0f) {
                folderIcon.previewItemManager.recomputePreviewDrawingParams()
            }

            // Get items in Preview and their scaling
            val itemsInPreview: List<View> = getPreviewIconsOnPage(this, 0)
            val previewScale: Float = folderIcon.layoutRule.scaleForItem(itemsInPreview.size, 0)
            val previewSize: Float = folderIcon.layoutRule.iconSize * previewScale

            // Get scale and position of FolderIcon relative to DragLayer
            val folderIconWorkspacePosition = Rect()
            val scaleRelativeToDragLayer: Float =
                mActivityContext.dragLayer.getDescendantRectRelativeToSelf(
                    folderIcon,
                    folderIconWorkspacePosition,
                ).takeIf { it.isFinite() && it > 0f } ?: 1f
            val scaledFolderRadius: Int = previewBackground.scaledRadius
            // The preview can be empty when the folder has no bound child views yet. Fall back
            // to the device profile icon size so that opening the folder does not crash.
            val baseIconSize: Float =
                (itemsInPreview.firstOrNull()?.let { getBubbleTextView(it).iconSize.toFloat() }
                    ?: mActivityContext.deviceProfile.iconSizePx.toFloat())
                    .takeIf { it.isFinite() && it > 0f } ?: 1f
            val rawInitialSize = (scaledFolderRadius * 2) * scaleRelativeToDragLayer
            val fallbackSize =
                if (isEnlarged && folderIcon.enlargedCardSidePx > 0f) {
                    folderIcon.enlargedCardSidePx * scaleRelativeToDragLayer
                } else {
                    mActivityContext.deviceProfile.folderIconSizePx.coerceAtLeast(1) *
                        scaleRelativeToDragLayer
                }
            val initialFolderSize =
                if (rawInitialSize.isFinite() && rawInitialSize > 0f) {
                    rawInitialSize
                } else {
                    fallbackSize
                }
            val rawInitialFolderScale =
                if (isEnlarged) {
                    val enlargedSlotSize = folderIcon.enlargedAnimationBaseSlotSizePx
                    if (enlargedSlotSize > 0f) {
                        // Normal 2x2 enlarged grid: match primary quadrant icon scale while
                        // clamping below 1f (and within folder bounds) so closing never expands
                        // folder content/footer larger than the open folder before snapping down.
                        val slotScale = (enlargedSlotSize / baseIconSize) * scaleRelativeToDragLayer
                        val maxScaleForWidth =
                            if (content.paddingLeft > 0) {
                                (layoutParams.width - initialFolderSize) /
                                    content.paddingLeft.toFloat()
                            } else {
                                1f
                            }
                        val maxScaleForHeight =
                            if (content.paddingTop > 0) {
                                (layoutParams.height - initialFolderSize) /
                                    content.paddingTop.toFloat()
                            } else {
                                1f
                            }
                        val maxEnlargedScale =
                            minOf(0.85f, maxScaleForWidth, maxScaleForHeight).coerceIn(0.35f, 0.85f)
                        minOf(slotScale, maxEnlargedScale)
                    } else {
                        // Enlarged Cover Mode / Custom Folder Icon: scale the folder content grid
                        // uniformly from the 2x2 card footprint into the opened folder.
                        val targetSpan =
                            maxOf(layoutParams.width, contentAreaHeight).coerceAtLeast(1).toFloat()
                        (initialFolderSize / targetSpan).coerceIn(0.35f, 0.85f)
                    }
                } else {
                    previewSize / baseIconSize * scaleRelativeToDragLayer
                }
            val initialFolderScale =
                if (rawInitialFolderScale.isFinite() && rawInitialFolderScale > 0f) {
                    rawInitialFolderScale
                } else {
                    1f
                }

            // Get offsets for Previews and Content
            val initialPreviewItemOffsetX =
                if (Utilities.isRtl(context.resources)) {
                    (layoutParams.width * initialFolderScale - initialFolderSize).toInt()
                } else 0
            val contentOffsetX = (content.paddingLeft * initialFolderScale).toInt()
            val contentOffsetY = (content.paddingTop * initialFolderScale).toInt()

            // Get initial position of folder
            val initialX =
                ((folderIconWorkspacePosition.left +
                    paddingLeft +
                    Math.round(previewBackground.offsetX * scaleRelativeToDragLayer)) -
                    contentOffsetX -
                    initialPreviewItemOffsetX)
            val initialY =
                ((folderIconWorkspacePosition.top +
                    paddingTop +
                    Math.round(previewBackground.offsetY * scaleRelativeToDragLayer)) -
                    contentOffsetY)

            // Get scaled height of content and radius of background
            val scaledContentHeight = contentAreaHeight.toFloat() * initialFolderScale
            val contentHeightDifference = contentAreaHeight.toFloat() - scaledContentHeight
            val folderRadiusDifference = previewBackground.scaledRadius - previewBackground.radius

            val xDistance = (initialX - layoutParams.x).toFloat()
            val yDistance = (initialY - layoutParams.y).toFloat()

            /**
             * Background can have a scaled radius in drag and drop mode, so we need to add the
             * difference to keep the preview items centered.
             */
            return FolderAnimationData(
                isOpening = isOpening,
                startScale = if (isOpening) initialFolderScale else 1f,
                folderScale = (initialFolderScale / scaleRelativeToDragLayer)
                    .takeIf { it.isFinite() && it > 0f } ?: 1f,
                xDistance = xDistance,
                yDistance = yDistance,
                contentHeightDifference = contentHeightDifference,
                folderRadiusDifference = folderRadiusDifference,
                initialFolderScale = initialFolderScale,
                initialFolderSize = initialFolderSize,
                previewOffsetX = initialPreviewItemOffsetX + contentOffsetX,
                scaledPreviewOffsetX =
                    (initialPreviewItemOffsetX / scaleRelativeToDragLayer).toInt() +
                        folderRadiusDifference,
                contentOffsetY = contentOffsetY,
                defaultDuration =
                    getFolderAnimDuration(context),
                coverMorphData =
                    if (isOpening) {
                        null
                    } else {
                        FolderCoverAnimation.computeSpringCoverCloseMorphData(
                            folder = this,
                            dragLayer = mActivityContext.dragLayer,
                            deviceProfile = mActivityContext.deviceProfile,
                            xDistance = xDistance,
                            yDistance = yDistance,
                            contentEndScale = initialFolderScale,
                        )
                    },
            )
        }
    }
}
