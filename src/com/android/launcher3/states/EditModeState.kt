/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.launcher3.states

import android.content.Context
import com.android.launcher3.Flags.enableScalingRevealHomeAnimation
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.views.ActivityContext
import kotlin.math.min

/** Definition for Edit Mode state used for home gardening multi-select */
class EditModeState(id: Int) : LauncherState(id, StatsLogManager.LAUNCHER_STATE_HOME, STATE_FLAGS) {

    companion object {
        private const val DEPTH_SCALING_REVEAL = 0.3f
        private const val DEPTH_LEGACY = 0.65f
        private const val MAX_EDIT_MODE_SCALE = 0.80f
        private const val EDIT_MODE_SCRIM_ALPHA = 0.5f

        private val STATE_FLAGS =
            (FLAG_MULTI_PAGE or
                FLAG_WORKSPACE_INACCESSIBLE or
                FLAG_HOTSEAT_INACCESSIBLE or
                FLAG_DISABLE_RESTORE or
                FLAG_WORKSPACE_HAS_BACKGROUNDS)

        private fun getEditModeTopBarHeightPx(launcher: Launcher): Int =
            launcher.resources.getDimensionPixelSize(R.dimen.edit_mode_top_bar_height)

        private fun getEditModeBottomBarHeightPx(launcher: Launcher): Int =
            launcher.resources.getDimensionPixelSize(R.dimen.edit_mode_bottom_bar_height)

        private fun getEditModeVerticalGapPx(launcher: Launcher): Int =
            launcher.resources.getDimensionPixelSize(R.dimen.edit_mode_workspace_bottom_gap)

        /**
         * Returns the effective bottom inset for edit mode chrome, guaranteeing a minimum safe
         * margin when gesture navigation hides the navbar pill (`insets.bottom == 0`).
         */
        @JvmStatic
        fun getEditModeBottomInsetPx(launcher: Launcher): Int =
            launcher.deviceProfile.getInsets().bottom.coerceAtLeast(
                launcher.resources.getDimensionPixelSize(R.dimen.edit_mode_bottom_bar_min_inset),
            )

        private fun getEditModeWorkspaceVerticalBounds(launcher: Launcher): Pair<Float, Float> {
            val grid = launcher.deviceProfile
            val ws = launcher.workspace
            val insets = grid.getInsets()
            val topBarHeight = getEditModeTopBarHeightPx(launcher)
            val bottomBarHeight = getEditModeBottomBarHeightPx(launcher)
            val bottomInset = getEditModeBottomInsetPx(launcher)
            val gap = getEditModeVerticalGapPx(launcher)
            val pageIndicatorHeight =
                launcher.resources.getDimensionPixelSize(R.dimen.workspace_page_indicator_height)

            val top = (insets.top + topBarHeight + gap).toFloat()
            val totalHeight = if (ws.measuredHeight > 0) ws.measuredHeight else grid.deviceProperties.heightPx
            val bottom = (totalHeight - bottomInset - bottomBarHeight - pageIndicatorHeight - gap * 2).toFloat()
            return top to bottom.coerceAtLeast(top + 1f)
        }

        private fun getEditModeWorkspaceScale(
            launcher: Launcher,
            top: Float,
            bottom: Float,
        ): Float {
            val grid = launcher.deviceProfile
            val cellHeight = grid.cellLayoutHeight.coerceAtLeast(1).toFloat()
            var scale = (bottom - top) / cellHeight
            scale = min(scale, MAX_EDIT_MODE_SCALE)

            val workspaceWidth = grid.deviceProperties.availableWidthPx
            val scaledWorkspaceWidth = workspaceWidth * scale
            val minNextPagePeek = (grid.workspaceSpringLoadedMinNextPageVisiblePx * 0.7f).toInt()
            val maxAvailableWidth = workspaceWidth - (2 * minNextPagePeek)
            if (scaledWorkspaceWidth > maxAvailableWidth && scaledWorkspaceWidth > 0f) {
                scale *= maxAvailableWidth / scaledWorkspaceWidth
            }
            return scale.coerceIn(0.50f, MAX_EDIT_MODE_SCALE)
        }

        /**
         * Returns the exact final Y coordinate (in DragLayer/window-relative coordinates) of the
         * top edge of the scaled page preview, so top chrome can be positioned without shifting
         * during open/close animations.
         */
        @JvmStatic
        fun getEditModePreviewTopPx(launcher: Launcher): Float {
            val (top, bottom) = getEditModeWorkspaceVerticalBounds(launcher)
            val scale = getEditModeWorkspaceScale(launcher, top, bottom)
            val scaledCellHeight = launcher.deviceProfile.cellLayoutHeight * scale
            return top + ((bottom - top) - scaledCellHeight) / 2f
        }

        /**
         * Returns the exact final Y coordinate (in DragLayer/window-relative coordinates) of the
         * bottom edge of the scaled page preview, so bottom chrome (page indicator & quick actions)
         * can sit cleanly below the preview instead of hugging the screen bottom.
         */
        @JvmStatic
        fun getEditModePreviewBottomPx(launcher: Launcher): Float {
            val (top, bottom) = getEditModeWorkspaceVerticalBounds(launcher)
            val scale = getEditModeWorkspaceScale(launcher, top, bottom)
            val scaledCellHeight = launcher.deviceProfile.cellLayoutHeight * scale
            val previewTop = top + ((bottom - top) - scaledCellHeight) / 2f
            return previewTop + scaledCellHeight
        }

        private fun getEditModeWorkspaceScaleAndTranslation(
            launcher: Launcher,
        ): ScaleAndTranslation {
            val ws = launcher.workspace
            if (ws.childCount == 0) {
                return ScaleAndTranslation(1f, 0f, 0f)
            }

            val (top, bottom) = getEditModeWorkspaceVerticalBounds(launcher)
            val scale = getEditModeWorkspaceScale(launcher, top, bottom)
            val scaledCellHeight = launcher.deviceProfile.cellLayoutHeight * scale
            val desiredCellTop = top + ((bottom - top) - scaledCellHeight) / 2f

            val halfHeight = ws.height / 2f
            val myCenter = ws.top + halfHeight
            val cellTopFromCenter = halfHeight - ws.getChildAt(0).top
            val actualCellTop = myCenter - cellTopFromCenter * scale
            return ScaleAndTranslation(scale, 0f, desiredCellTop - actualCellTop)
        }
    }

    override fun getTransitionDuration(context: ActivityContext, isToState: Boolean) = 280

    override fun getVisibleElements(launcher: Launcher): Int = WORKSPACE_PAGE_INDICATOR

    override fun <T> getDepthUnchecked(context: T): Float where T : Context?, T : ActivityContext? {
        return if (enableScalingRevealHomeAnimation()) {
            DEPTH_SCALING_REVEAL
        } else {
            DEPTH_LEGACY
        }
    }

    override fun getWorkspaceScaleAndTranslation(launcher: Launcher): ScaleAndTranslation =
        getEditModeWorkspaceScaleAndTranslation(launcher)

    override fun getHotseatScaleAndTranslation(launcher: Launcher): ScaleAndTranslation {
        val pageIndicator = launcher.workspace.getPageIndicator() as? android.view.View
        if (pageIndicator == null || pageIndicator.top <= 0) {
            return ScaleAndTranslation(1f, 0f, 0f)
        }
        val grid = launcher.deviceProfile
        val ws = launcher.workspace
        val totalHeight = if (ws.measuredHeight > 0) ws.measuredHeight else grid.deviceProperties.heightPx
        val bottomBarHeight = getEditModeBottomBarHeightPx(launcher)
        val bottomInset = getEditModeBottomInsetPx(launcher)
        val gap = getEditModeVerticalGapPx(launcher)
        val maxPageIndicatorTop =
            (totalHeight - bottomInset - bottomBarHeight - pageIndicator.height - gap).toFloat()
        val desiredTop = (getEditModePreviewBottomPx(launcher) + gap).coerceAtMost(maxPageIndicatorTop)
        return ScaleAndTranslation(1f, 0f, desiredTop - pageIndicator.top)
    }

    override fun getWorkspaceBackgroundAlpha(launcher: Launcher): Float = EDIT_MODE_SCRIM_ALPHA

    override fun onLeavingState(launcher: Launcher?, toState: LauncherState?) {
        launcher?.workspace?.let { ws ->
            ws.removeEditModeAddPagePlaceholder()
            app.lawnchair.views.EditModeOverlayView.resetAllWorkspacePageTransforms(ws)
        }
    }
}
