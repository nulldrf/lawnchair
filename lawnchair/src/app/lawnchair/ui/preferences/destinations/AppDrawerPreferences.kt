/*
 * Copyright 2021, Lawnchair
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

import android.Manifest
import android.content.res.Configuration
import android.os.Build
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.AppDrawerHapticFeedbackPreference
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.WallpaperAccessPermissionDialog
import app.lawnchair.ui.preferences.components.colorpreference.ColorPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreferenceWithPreview
import app.lawnchair.ui.preferences.components.controls.WarningPreference
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.navigation.AppDrawerGrid
import app.lawnchair.ui.preferences.navigation.AppDrawerHiddenApps
import app.lawnchair.ui.preferences.navigation.Predictions
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.R
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState

object AppDrawerRoutes {
    const val HIDDEN_APPS = "hiddenApps"
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun AppDrawerPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs2 = preferenceManager2()
    val context = LocalContext.current
    val resources = context.resources
    val configuration = LocalConfiguration.current
    val idp = invariantDeviceProfile()
    val isPhoneLandscape = remember(idp, configuration) {
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            idp.getDeviceProfile(context).isVerticalBarLayout()
    }
    val isFoldable = InvariantDeviceProfile.deviceType == InvariantDeviceProfile.TYPE_MULTI_DISPLAY

    PreferenceLayout(
        label = stringResource(id = R.string.app_drawer_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        val drawerListAdapter = prefs2.drawerList.getAdapter()
        val scrollState = rememberPreferenceScrollState()
        Column {
            ScrollAnchor(ScrollKeys.DRAWER_LAYOUT, scrollState) {
                DrawerLayoutPreference(drawerListAdapter)
            }
            ExpandAndShrink(visible = drawerListAdapter.state.value) {
                ScrollAnchor(ScrollKeys.DRAWER_FOLDERS, scrollState) {
                    AppDrawerFolderPreferenceItem()
                }
            }
        }
        val hiddenApps = prefs2.hiddenApps.getAdapter().state.value
        PreferenceGroup(heading = stringResource(id = R.string.general_label)) {
            ScrollAnchor(ScrollKeys.HIDDEN_APPS, scrollState) {
                NavigationActionPreference(
                    label = stringResource(id = R.string.hidden_apps_label),
                    destination = AppDrawerHiddenApps,
                    subtitle = resources.getQuantityString(R.plurals.apps_count, hiddenApps.size, hiddenApps.size),
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_SEARCH_ENTRY, scrollState) {
                SearchBarPreference(SearchRoute.DRAWER_SEARCH, showLabel = false)
            }
            ScrollAnchor(ScrollKeys.DRAWER_SEARCH_AT_BOTTOM, scrollState) {
                SwitchPreference(
                    label = stringResource(id = R.string.pref_app_drawer_search_bar_at_bottom),
                    adapter = prefs2.appDrawerSearchBarAtBottom.getAdapter(),
                )
            }
            if (!isPhoneLandscape) {
                ScrollAnchor(ScrollKeys.DRAWER_SUGGESTIONS, scrollState) {
                    NavigationActionPreference(
                        label = stringResource(R.string.suggestion_pref_screen_title),
                        destination = Predictions,
                    )
                }
            }
            AppDrawerHapticFeedbackPreference(scrollState = scrollState)
        }

        // Drawer wallpaper blur requires storage permissions on Android 10+.
        val drawerBlurBackgroundAdapter = prefs2.drawerBlurBackground.getAdapter()
        var showDrawerBlurPermissionDialog by rememberSaveable { mutableStateOf(false) }
        var drawerBlurManagedFilesChecked by rememberSaveable {
            mutableStateOf(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Environment.isExternalStorageManager()
                } else {
                    false
                },
            )
        }
        val drawerBlurMediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            rememberMultiplePermissionsState(
                listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO),
            )
        } else {
            null
        }
        val drawerBlurPermissionsGranted = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                drawerBlurManagedFilesChecked && (drawerBlurMediaPermission?.allPermissionsGranted == true)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> drawerBlurManagedFilesChecked

            else -> true
        }
        LaunchedEffect(drawerBlurManagedFilesChecked, drawerBlurMediaPermission?.allPermissionsGranted) {
            if (showDrawerBlurPermissionDialog && drawerBlurPermissionsGranted) {
                showDrawerBlurPermissionDialog = false
                drawerBlurBackgroundAdapter.onChange(true)
            }
        }

        PreferenceGroup(heading = stringResource(R.string.style)) {
            ScrollAnchor(ScrollKeys.DRAWER_BG_COLOR, scrollState) {
                ColorPreference(preference = prefs2.appDrawerBackgroundColor)
            }
            ScrollAnchor(ScrollKeys.DRAWER_BG_OPACITY, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.background_opacity),
                    adapter = prefs2.drawerOpacity.getAdapter(),
                    step = 0.1f,
                    valueRange = 0F..1F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_TAB_BG_COLOR, scrollState) {
                ColorPreference(preference = prefs2.workProfileTabBackgroundColor)
            }
            ScrollAnchor(ScrollKeys.DRAWER_TAB_CONTAINER_BG, scrollState) {
                SwitchPreference(
                    label = stringResource(id = R.string.work_profile_tab_container_background_label),
                    adapter = prefs2.workProfileTabContainerBackground.getAdapter(),
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_SEARCH_BAR_BG, scrollState) {
                SwitchPreference(
                    label = stringResource(id = R.string.pref_all_apps_search_bar_background),
                    adapter = prefs2.appDrawerSearchBarBackground.getAdapter(),
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_TEXT_COLOR, scrollState) {
                ColorPreference(preference = prefs2.drawerIconTextColor)
            }
            ScrollAnchor(ScrollKeys.DRAWER_BLUR, scrollState) {
                SwitchPreference(
                    checked = drawerBlurBackgroundAdapter.state.value,
                    onCheckedChange = { checked ->
                        if (checked && !drawerBlurPermissionsGranted) {
                            showDrawerBlurPermissionDialog = true
                        } else {
                            drawerBlurBackgroundAdapter.onChange(checked)
                        }
                    },
                    label = stringResource(id = R.string.drawer_hoko_blur_label),
                    description = stringResource(id = R.string.drawer_hoko_blur_description),
                )
            }
            ExpandAndShrink(visible = drawerBlurBackgroundAdapter.state.value) {
                ScrollAnchor(ScrollKeys.DRAWER_BLUR_INTENSITY, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.drawer_hoko_blur_intensity_label),
                        adapter = prefs2.drawerBlurIntensity.getAdapter(),
                        step = 5f,
                        valueRange = 10f..150f,
                        showUnit = "%",
                    )
                }
            }
        }

        if (showDrawerBlurPermissionDialog) {
            WallpaperAccessPermissionDialog(
                managedFilesChecked = drawerBlurManagedFilesChecked,
                onDismiss = { showDrawerBlurPermissionDialog = false },
                onPermissionRequest = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        drawerBlurManagedFilesChecked = Environment.isExternalStorageManager()
                    }
                },
            )
        }

        val drawerHorizontalAdapter = prefs2.drawerHorizontalScroll.getAdapter()
        val isHorizontalDrawer = drawerHorizontalAdapter.state.value
        PreferenceGroup(heading = stringResource(id = R.string.grid)) {
            ScrollAnchor(ScrollKeys.DRAWER_HORIZONTAL, scrollState) {
                SwitchPreference(
                    label = stringResource(id = R.string.pref_app_drawer_horizontal_title),
                    description = stringResource(id = R.string.pref_app_drawer_horizontal_description),
                    adapter = drawerHorizontalAdapter,
                )
            }
            val drawerColumnsAdapter = prefs2.drawerColumns.getAdapter()
            val drawerColumnsUnfoldedAdapter = prefs2.drawerColumnsUnfolded.getAdapter()
            val drawerRowsAdapter = prefs2.drawerRows.getAdapter()
            if (isHorizontalDrawer) {
                ScrollAnchor(ScrollKeys.DRAWER_GRID, scrollState) {
                    NavigationActionPreference(
                        label = stringResource(id = R.string.app_drawer_grid),
                        destination = AppDrawerGrid,
                        subtitle = stringResource(
                            id = R.string.x_by_y,
                            drawerColumnsAdapter.state.value,
                            drawerRowsAdapter.state.value,
                        ),
                    )
                }
            } else if (isFoldable) {
                ScrollAnchor(ScrollKeys.DRAWER_COLUMNS, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.state_folded, stringResource(id = R.string.app_drawer_columns)),
                        adapter = drawerColumnsAdapter,
                        step = 1,
                        valueRange = 3..10,
                    )
                }
                SliderPreference(
                    label = stringResource(id = R.string.state_unfolded, stringResource(id = R.string.app_drawer_columns)),
                    adapter = drawerColumnsUnfoldedAdapter,
                    step = 1,
                    valueRange = 3..10,
                )
                ExpandAndShrink(
                    visible = drawerColumnsAdapter.state.value > drawerColumnsUnfoldedAdapter.state.value,
                ) {
                    WarningPreference(
                        text = stringResource(id = R.string.foldable_columns_error),
                    )
                }
            } else {
                ScrollAnchor(ScrollKeys.DRAWER_COLUMNS, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.app_drawer_columns),
                        adapter = drawerColumnsAdapter,
                        step = 1,
                        valueRange = 3..10,
                    )
                }
            }
            ScrollAnchor(ScrollKeys.DRAWER_ROW_HEIGHT, scrollState) {
                SliderPreference(
                    adapter = prefs2.drawerCellHeightFactor.getAdapter(),
                    label = stringResource(id = R.string.row_height_label),
                    valueRange = 0.3F..1.5F,
                    step = 0.1F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_INDENT, scrollState) {
                SliderPreference(
                    adapter = prefs2.drawerLeftRightMarginFactor.getAdapter(),
                    label = stringResource(id = R.string.app_drawer_indent_label),
                    valueRange = 0.0F..1.5F,
                    step = 0.05F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_TOP_PADDING, scrollState) {
                SliderPreference(
                    adapter = prefs2.drawerPaddingTopFactor.getAdapter(),
                    label = stringResource(id = R.string.top_padding_label),
                    valueRange = 1.0F..2.0F,
                    step = 0.05F,
                    showAsPercentage = true,
                )
            }
        }

        val showDrawerLabels = prefs2.showIconLabelsInDrawer.getAdapter()
        PreferenceGroup(heading = stringResource(id = R.string.icons)) {
            ScrollAnchor(ScrollKeys.DRAWER_ICON_SIZE, scrollState) {
                SliderPreference(
                    label = stringResource(id = R.string.icon_sizes),
                    adapter = prefs2.drawerIconSizeFactor.getAdapter(),
                    step = 0.1f,
                    valueRange = 0.5F..1.5F,
                    showAsPercentage = true,
                )
            }
            ScrollAnchor(ScrollKeys.DRAWER_SHOW_LABELS, scrollState) {
                SwitchPreference(
                    adapter = showDrawerLabels,
                    label = stringResource(id = R.string.show_labels),
                )
            }
            ExpandAndShrink(
                visible = showDrawerLabels.state.value,
            ) {
                ScrollAnchor(ScrollKeys.DRAWER_LABEL_SIZE, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.label_size),
                        adapter = prefs2.drawerIconLabelSizeFactor.getAdapter(),
                        step = 0.1F,
                        valueRange = 0.5F..1.5F,
                        showAsPercentage = true,
                    )
                }
            }
            ExpandAndShrink(
                visible = showDrawerLabels.state.value && !isPhoneLandscape,
            ) {
                ScrollAnchor(ScrollKeys.DRAWER_TWO_LINE, scrollState) {
                    SwitchPreference(
                        adapter = prefs2.twoLineAllApps.getAdapter(),
                        label = stringResource(R.string.twoline_label),
                    )
                }
            }
        }

        PreferenceGroup(heading = stringResource(id = R.string.advanced)) {
            ScrollAnchor(ScrollKeys.DRAWER_REMEMBER, scrollState) {
                SwitchPreference(
                    label = stringResource(id = R.string.pref_all_apps_remember_position_title),
                    description = stringResource(id = R.string.pref_all_apps_remember_position_description),
                    adapter = prefs2.rememberPosition.getAdapter(),
                )
            }
            ExpandAndShrink(visible = !isHorizontalDrawer) {
                ScrollAnchor(ScrollKeys.DRAWER_SCROLLBAR, scrollState) {
                    SwitchPreference(
                        label = stringResource(id = R.string.pref_all_apps_show_scrollbar_title),
                        adapter = prefs2.showScrollbar.getAdapter(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerLayoutPreference(drawerListAdapter: PreferenceAdapter<Boolean>) {
    SwitchPreferenceWithPreview(
        label = stringResource(id = R.string.layout),
        checked = !drawerListAdapter.state.value,
        onCheckedChange = { drawerListAdapter.onChange(!it) },
        disabledLabel = stringResource(id = R.string.feed_default),
        disabledContent = {
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .fillMaxWidth(0.8f)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(16.dp),
                    ),
            )
            Column(modifier = Modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    modifier = Modifier,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                    CircleShape,
                                ),
                        )
                    }
                }
            }
        },
        enabledLabel = stringResource(id = R.string.caddy_beta),
        enabledContent = {
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .fillMaxWidth(0.8f)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(16.dp),
                    ),
            )
            Row(modifier = Modifier, horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(2) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier) {
                        repeat(2) {
                            Row(
                                modifier = Modifier,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                repeat(2) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                CircleShape,
                                            ),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }
            }
        },
    )
}
