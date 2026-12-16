/*
 * Copyright 2022, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.preferences.destinations

import android.content.Context
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.lawnchair.LawnchairApp
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.nexuslauncher.OverlayCallbackImpl
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.theme.color.ColorMode
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.AppOpenAnimationPreference
import app.lawnchair.ui.preferences.components.FeedPreference
import app.lawnchair.ui.preferences.components.GestureHandlerPreference
import app.lawnchair.ui.preferences.components.HomeLayoutSettings
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.OverlayHandlerPreference
import app.lawnchair.ui.preferences.components.colorpreference.ColorPreference
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.navigation.HomeScreenGrid
import app.lawnchair.util.collectAsStateBlocking
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.celllayout.CellPosMapper
import kotlinx.coroutines.launch

object HomeScreenRoutes {
    const val GRID = "grid"
    const val POPUP_EDITOR = "popup_editor"
}

/**
 * Shows home-screen settings and exposes tilt-to-page only when a motion sensor is available.
 */
@Composable
fun HomeScreenPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs2 = preferenceManager2()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val idp = invariantDeviceProfile()
    val isPhoneLandscape = remember(idp, configuration) {
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            idp.getDeviceProfile(context).isVerticalBarLayout()
    }
    val scrollState = rememberPreferenceScrollState()
    val hasMotionSensor = remember {
        context.getSystemService(SensorManager::class.java)
            ?.let { manager ->
                manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null ||
                    manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
            } == true
    }
    val panToMoveEnabledAdapter = prefs2.panToMoveEnabled.getAdapter()
    val panToMoveSensitivityAdapter = prefs2.panToMoveSensitivity.getAdapter()
    PreferenceLayout(
        label = stringResource(id = R.string.home_screen_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        val lockHomeScreenAdapter = prefs2.lockHomeScreen.getAdapter()

        ScrollAnchor(ScrollKeys.HOME_LAYOUT, scrollState) {
            HomeLayoutSettings()
        }

        PreferenceGroup(heading = stringResource(id = R.string.general_label)) {
            val addIconToHomeAdapter = prefs2.addIconToHome.getAdapter()
            val isDeckLayoutAdapter = prefs2.deckLayout.getAdapter()
            val deckAutoCategorizeAdapter = prefs2.deckAutoCategorize.getAdapter()
            val deckManager = remember(context) { app.lawnchair.deck.LawndeckManager(context) }
            val deckScope = androidx.compose.runtime.rememberCoroutineScope()
            var isReorganizingDeck by remember { androidx.compose.runtime.mutableStateOf(false) }
            ExpandAndShrink(visible = isDeckLayoutAdapter.state.value) {
                SwitchPreference(
                    checked = deckAutoCategorizeAdapter.state.value,
                    onCheckedChange = { newValue ->
                        if (isReorganizingDeck) return@SwitchPreference
                        isReorganizingDeck = true
                        deckAutoCategorizeAdapter.onChange(newValue)
                        deckScope.launch {
                            try {
                                deckManager.setAutoCategorize(newValue)
                            } finally {
                                isReorganizingDeck = false
                            }
                        }
                    },
                    enabled = !isReorganizingDeck,
                    label = stringResource(id = R.string.deck_auto_categorize_label),
                    description = stringResource(id = R.string.deck_auto_categorize_description),
                )
            }
            ExpandAndShrink(visible = !isDeckLayoutAdapter.state.value) {
                ScrollAnchor(ScrollKeys.AUTO_ADD_SHORTCUTS, scrollState) {
                    SwitchPreference(
                        checked = (!lockHomeScreenAdapter.state.value && addIconToHomeAdapter.state.value) || isDeckLayoutAdapter.state.value,
                        onCheckedChange = addIconToHomeAdapter::onChange,
                        label = stringResource(id = R.string.auto_add_shortcuts_label),
                        description = if (lockHomeScreenAdapter.state.value) stringResource(id = R.string.home_screen_locked) else null,
                        enabled = lockHomeScreenAdapter.state.value.not(),
                    )
                }
            }
            ScrollAnchor(ScrollKeys.HOME_DOUBLE_TAP, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs2.doubleTapGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_double_tap),
                )
            }
            ScrollAnchor(ScrollKeys.INFINITE_SCROLLING, scrollState) {
                SwitchPreference(
                    prefs2.infiniteScrolling.getAdapter(),
                    label = stringResource(id = R.string.infinite_scrolling_label),
                    description = stringResource(id = R.string.infinite_scrolling_description),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_ALWAYS_SHOW_PAGE_INDICATOR, scrollState) {
                SwitchPreference(
                    adapter = prefs2.alwaysShowPageIndicator.getAdapter(),
                    label = stringResource(id = R.string.always_show_page_indicator_label),
                    description = stringResource(id = R.string.always_show_page_indicator_description),
                )
            }
        }
        if (hasMotionSensor) {
            PreferenceGroup {
                ScrollAnchor(ScrollKeys.HOME_PAN_TO_MOVE, scrollState) {
                    SwitchPreference(
                        adapter = panToMoveEnabledAdapter,
                        label = stringResource(id = R.string.pan_to_move_icon_label),
                        description = stringResource(id = R.string.pan_to_move_icon_description),
                    )
                }
                ExpandAndShrink(visible = panToMoveEnabledAdapter.state.value) {
                    ScrollAnchor(ScrollKeys.HOME_PAN_TO_MOVE_SENSITIVITY, scrollState) {
                        SliderPreference(
                            adapter = panToMoveSensitivityAdapter,
                            label = stringResource(id = R.string.pan_to_move_sensitivity_label),
                            valueRange = 0f..1f,
                            step = 0.05f,
                            showAsPercentage = true,
                        )
                    }
                }
            }
        }
        PreferenceGroup(heading = stringResource(id = R.string.home_screen_actions)) {
            ScrollAnchor(ScrollKeys.HOME_CLEAR, scrollState) {
                ClickablePreference(
                    label = stringResource(id = R.string.remove_all_views_from_home_screen),
                    confirmationText = stringResource(id = R.string.remove_all_views_from_home_screen_desc),
                    onClick = {
                        scope.launch {
                            clearAllViewsFromHomeScreen(context, LauncherSettings.Favorites.CONTAINER_DESKTOP)
                        }
                    },
                )
            }
        }
        val feedAvailable = OverlayCallbackImpl.minusOneAvailable(LocalContext.current)
        val enableFeedAdapter = prefs2.enableFeed.getAdapter()
        PreferenceGroup(heading = stringResource(id = R.string.minus_one)) {
            ScrollAnchor(ScrollKeys.HOME_FEED, scrollState) {
                SwitchPreference(
                    adapter = enableFeedAdapter,
                    label = stringResource(id = R.string.minus_one_enable),
                    description = if (feedAvailable) null else stringResource(id = R.string.minus_one_unavailable),
                    enabled = feedAvailable,
                )
            }
            ExpandAndShrink(visible = feedAvailable && enableFeedAdapter.state.value) {
                ScrollAnchor(ScrollKeys.HOME_FEED_PROVIDER, scrollState) {
                    FeedPreference()
                }
            }
        }
        PreferenceGroup(heading = stringResource(R.string.style)) {
            ScrollAnchor(ScrollKeys.HOME_TEXT_COLOR, scrollState) {
                HomeScreenTextColorPreference()
            }
            ScrollAnchor(ScrollKeys.HOME_ICON_TEXT_COLOR, scrollState) {
                ColorPreference(preference = prefs2.workspaceIconTextColor)
            }
            ScrollAnchor(ScrollKeys.HOME_APP_OPEN_ANIM, scrollState) {
                AppOpenAnimationPreference(
                    adapter = prefs2.appOpenAnimation.getAdapter(),
                    label = stringResource(id = R.string.app_opening_animation),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_APP_CLOSE_ANIM, scrollState) {
                OverlayHandlerPreference(
                    adapter = prefs2.closingAppOverlay.getAdapter(),
                    label = stringResource(id = R.string.app_closing_animation),
                )
            }
        }
        PreferenceGroup(heading = stringResource(id = R.string.wallpaper)) {
            ScrollAnchor(ScrollKeys.WALLPAPER_SCROLL, scrollState) {
                SwitchPreference(
                    prefs2.wallpaperScrolling.getAdapter(),
                    label = stringResource(id = R.string.wallpaper_scrolling_label),
                )
            }
            ExpandAndShrink(visible = Utilities.ATLEAST_R) {
                ScrollAnchor(ScrollKeys.WALLPAPER_DEPTH, scrollState) {
                    SwitchPreference(
                        prefs2.wallpaperDepthEffect.getAdapter(),
                        label = stringResource(id = R.string.wallpaper_depth_effect_label),
                        description = stringResource(id = R.string.wallpaper_depth_effect_description),
                    )
                }
            }
            ScrollAnchor(ScrollKeys.HOME_TOP_SHADOW, scrollState) {
                SwitchPreference(
                    adapter = prefs2.showTopShadow.getAdapter(),
                    label = stringResource(id = R.string.show_sys_ui_scrim),
                )
            }
        }
        val columns by prefs2.workspaceColumns.getAdapter()
        val rows by prefs2.workspaceRows.getAdapter()
        PreferenceGroup(heading = stringResource(id = R.string.layout)) {
            ScrollAnchor(ScrollKeys.HOME_GRID, scrollState) {
                NavigationActionPreference(
                    label = stringResource(id = R.string.home_screen_grid),
                    destination = HomeScreenGrid,
                    subtitle = stringResource(id = R.string.x_by_y, columns, rows),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_PADDING_HORIZONTAL, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.horizontal_padding_label),
                    adapter = prefs2.workspacePaddingHorizontalFactor.getAdapter(),
                    step = 0.05f,
                    valueRange = 0F..2F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.HOME_PADDING_VERTICAL, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.vertical_padding_label),
                    adapter = prefs2.workspacePaddingVerticalFactor.getAdapter(),
                    step = 0.05f,
                    valueRange = 0F..2F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.LOCK_HOME, scrollState) {
                SwitchPreference(
                    adapter = lockHomeScreenAdapter,
                    label = stringResource(id = R.string.home_screen_lock),
                    description = stringResource(id = R.string.home_screen_lock_description),
                )
            }
        }
        PreferenceGroup(heading = stringResource(id = R.string.popup_menu)) {
            ScrollAnchor(ScrollKeys.POPUP_MENU, scrollState) {
                LauncherPopupPreferenceItem()
            }
        }
        val showStatusBarAdapter = prefs2.showStatusBar.getAdapter()
        PreferenceGroup(heading = stringResource(id = R.string.status_bar_label)) {
            ScrollAnchor(ScrollKeys.STATUS_BAR, scrollState) {
                SwitchPreference(
                    adapter = showStatusBarAdapter,
                    label = stringResource(id = R.string.show_status_bar),
                )
            }
            ExpandAndShrink(visible = showStatusBarAdapter.state.value) {
                ScrollAnchor(ScrollKeys.HOME_DARK_STATUS_BAR, scrollState) {
                    SwitchPreference(
                        adapter = prefs2.darkStatusBar.getAdapter(),
                        label = stringResource(id = R.string.dark_status_bar_label),
                    )
                }
            }
            ExpandAndShrink(visible = showStatusBarAdapter.state.value && LawnchairApp.isRecentsEnabled) {
                ScrollAnchor(ScrollKeys.HOME_STATUS_BAR_CLOCK, scrollState) {
                    SwitchPreference(
                        adapter = prefs2.statusBarClock.getAdapter(),
                        label = stringResource(id = R.string.status_bar_clock_label),
                        description = stringResource(id = R.string.status_bar_clock_description),
                    )
                }
            }
        }
        val homeScreenLabelsAdapter = prefs2.showIconLabelsOnHomeScreen.getAdapter()
        PreferenceGroup(heading = stringResource(id = R.string.icons)) {
            ScrollAnchor(ScrollKeys.HOME_ICON_SIZE, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.icon_sizes),
                    adapter = prefs2.homeIconSizeFactor.getAdapter(),
                    step = 0.1f,
                    valueRange = 0.5F..1.5F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.HOME_SHOW_LABELS, scrollState) {
                SwitchPreference(
                    adapter = homeScreenLabelsAdapter,
                    label = stringResource(id = R.string.show_labels),
                )
            }
            ExpandAndShrink(visible = homeScreenLabelsAdapter.state.value) {
                ScrollAnchor(ScrollKeys.HOME_LABEL_SIZE, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.label_size),
                        adapter = prefs2.homeIconLabelSizeFactor.getAdapter(),
                        step = 0.1f,
                        valueRange = 0.5F..1.5F,
                        showAsPercentage = true,
                    )
                }
            }
            ExpandAndShrink(visible = homeScreenLabelsAdapter.state.value && !isPhoneLandscape) {
                ScrollAnchor(ScrollKeys.HOME_TWO_LINE, scrollState) {
                    SwitchPreference(
                        adapter = prefs2.twoLineHomeScreen.getAdapter(),
                        label = stringResource(id = R.string.home_screen_two_line_label),
                    )
                }
            }
        }
        val overrideRepo = IconOverrideRepository.INSTANCE.get(LocalContext.current)
        val customIconsCount by remember { overrideRepo.observeCount() }.collectAsStateBlocking()
        if (customIconsCount > 0) {
            PreferenceGroup {
                ScrollAnchor(ScrollKeys.HOME_RESET_CUSTOM_ICONS, scrollState) {
                    ClickablePreference(
                        label = stringResource(id = R.string.reset_custom_icons),
                        confirmationText = stringResource(id = R.string.reset_custom_icons_confirmation),
                        onClick = { scope.launch { overrideRepo.deleteAll() } },
                    )
                }
            }
        }
        PreferenceGroup(heading = stringResource(id = R.string.widget_button_text)) {
            ScrollAnchor(ScrollKeys.HOME_ROUNDED_WIDGETS, scrollState) {
                SwitchPreference(
                    adapter = prefs2.roundedWidgets.getAdapter(),
                    label = stringResource(id = R.string.force_rounded_widgets),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_WIDGET_OVERLAP, scrollState) {
                SwitchPreference(
                    adapter = prefs2.allowWidgetOverlap.getAdapter(),
                    label = stringResource(id = R.string.allow_widget_overlap),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_WIDGET_UNLIMITED, scrollState) {
                SwitchPreference(
                    adapter = prefs2.widgetUnlimitedSize.getAdapter(),
                    label = stringResource(id = R.string.widget_unlimited_size_label),
                    description = stringResource(id = R.string.widget_unlimited_size_description),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_WIDGET_RESIZE, scrollState) {
                SwitchPreference(
                    adapter = prefs2.forceWidgetResize.getAdapter(),
                    label = stringResource(id = R.string.force_widget_resize_label),
                    description = stringResource(id = R.string.force_widget_resize_description),
                )
            }
            ScrollAnchor(ScrollKeys.HOME_WIDGET_PADDING, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.widget_padding_label),
                    adapter = prefs2.widgetPaddingFactor.getAdapter(),
                    step = 0.05f,
                    valueRange = 0F..2F,
                    showAsPercentage = true,
                )
            }
        }
    }
}

private fun clearAllViewsFromHomeScreen(context: Context, type: Int) {
    val launcherModel = LauncherAppState.getInstance(context).model
    val modelWriter = launcherModel.getWriter(
        verifyChanges = false,
        cellPosMapper = CellPosMapper.DEFAULT,
        owner = null,
    )
    val isViewsRemoved = modelWriter.clearAllHomeScreenViewsByType(type)
    if (isViewsRemoved) {
        launcherModel.forceReload()
        Toast.makeText(
            context,
            R.string.home_screen_all_views_removed_msg,
            Toast.LENGTH_SHORT,
        ).show()
    }
}

@Composable
fun HomeScreenTextColorPreference(
    modifier: Modifier = Modifier,
) {
    ListPreference(
        adapter = preferenceManager2().workspaceTextColor.getAdapter(),
        entries = ColorMode.entries(),
        label = stringResource(id = R.string.home_screen_text_color),
        modifier = modifier,
    )
}
