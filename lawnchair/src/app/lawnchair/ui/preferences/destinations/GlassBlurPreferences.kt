/*
 * Copyright 2026, Lawnchair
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

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.blur.BLUR_RADIUS_MAX_PERCENT
import app.lawnchair.blur.BLUR_RADIUS_MIN_PERCENT
import app.lawnchair.blur.BLUR_RADIUS_STEP_PERCENT
import app.lawnchair.blur.GLASS_STYLE_HOKO
import app.lawnchair.blur.GLASS_STYLE_LIQUID
import app.lawnchair.blur.GLASS_STYLE_STANDARD
import app.lawnchair.blur.isGlassBlurSupported
import app.lawnchair.blur.isLauncherGlassSupported
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.theme.blur.HomeBackdrop
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.WallpaperAccessPermissionDialog
import app.lawnchair.ui.preferences.components.WallpaperPermissionToggleDialog
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.MainSwitchPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.WarningPreference
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.components.rememberWallpaperPermissionToggleController
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import com.android.launcher3.R

@Composable
fun GlassBlurPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs = preferenceManager2()
    val scrollState = rememberPreferenceScrollState()

    val styleAdapter = prefs.glassBlurStyle.getAdapter()
    val isHokoStyle = styleAdapter.state.value == GLASS_STYLE_HOKO

    val settingsSurfaceAdapter = prefs.glassSurfaceSettings.getAdapter()
    val settingsSurfacePermissionController = rememberWallpaperPermissionToggleController {
        settingsSurfaceAdapter.onChange(true)
    }

    val drawerSurfaceAdapter = prefs.glassSurfaceDrawer.getAdapter()
    val drawerPermissionController = rememberWallpaperPermissionToggleController {
        drawerSurfaceAdapter.onChange(true)
    }

    val wallpaperSurfaceAdapter = prefs.glassSurfaceWallpaper.getAdapter()
    val wallpaperPermissionController = rememberWallpaperPermissionToggleController {
        wallpaperSurfaceAdapter.onChange(true)
    }

    PreferenceLayout(
        label = stringResource(id = R.string.glass_blur_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        if (!isLauncherGlassSupported && !isHokoStyle) {
            WarningPreference(
                text = stringResource(id = R.string.glass_blur_legacy_fallback_note),
                modifier = Modifier.padding(horizontal = 16.dp),
                standalone = true,
            )
        }

        ScrollAnchor(ScrollKeys.GLASS_ENABLED, scrollState) {
            MainSwitchPreference(
                adapter = prefs.glassBlurEnabled.getAdapter(),
                label = stringResource(id = R.string.glass_blur_enable),
            ) {
                val textureAdapter = prefs.glassTextureEnabled.getAdapter()

                PreferenceGroup(
                    heading = stringResource(id = R.string.style),
                    description = if (isHokoStyle) {
                        null
                    } else {
                        stringResource(id = R.string.glass_blur_max_opacity_description)
                    },
                ) {
                    ScrollAnchor(ScrollKeys.GLASS_STYLE, scrollState) {
                        ListPreference(
                            adapter = styleAdapter,
                            entries = glassStyleEntries,
                            label = stringResource(id = R.string.glass_blur_style_label),
                            description = when (styleAdapter.state.value) {
                                GLASS_STYLE_LIQUID -> stringResource(id = R.string.glass_blur_style_liquid_note)
                                GLASS_STYLE_HOKO -> stringResource(id = R.string.glass_blur_style_hoko_note)
                                else -> null
                            },
                        )
                    }
                    ScrollAnchor(ScrollKeys.GLASS_RADIUS, scrollState) {
                        SliderPreference(
                            label = stringResource(id = R.string.glass_blur_radius),
                            adapter = prefs.glassBlurRadius.getAdapter(),
                            step = BLUR_RADIUS_STEP_PERCENT,
                            valueRange = BLUR_RADIUS_MIN_PERCENT..BLUR_RADIUS_MAX_PERCENT,
                            showUnit = "%",
                        )
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_MAX_OPACITY, scrollState) {
                            SliderPreference(
                                label = stringResource(id = R.string.glass_blur_max_opacity),
                                adapter = prefs.glassMaxOpacity.getAdapter(),
                                step = 5,
                                valueRange = 5..100,
                                showUnit = "%",
                            )
                        }
                    }
                }

                ExpandAndShrink(visible = !isHokoStyle) {
                    PreferenceGroup(heading = stringResource(id = R.string.glass_texture_label)) {
                        ScrollAnchor(ScrollKeys.GLASS_TEXTURE, scrollState) {
                            SwitchPreference(
                                adapter = textureAdapter,
                                label = stringResource(id = R.string.glass_texture_enable),
                                description = stringResource(id = R.string.glass_texture_enable_description),
                            )
                        }
                        ExpandAndShrink(visible = textureAdapter.state.value) {
                            ScrollAnchor(ScrollKeys.GLASS_TEXTURE_INTENSITY, scrollState) {
                                SliderPreference(
                                    label = stringResource(id = R.string.glass_texture_intensity),
                                    adapter = prefs.glassTextureIntensity.getAdapter(),
                                    step = 5,
                                    valueRange = 5..60,
                                    showUnit = "%",
                                )
                            }
                        }
                    }
                }

                PreferenceGroup(
                    heading = stringResource(id = R.string.glass_surfaces_label),
                    description = if (isHokoStyle) {
                        null
                    } else {
                        stringResource(id = R.string.glass_blur_system_note)
                    },
                ) {
                    ScrollAnchor(ScrollKeys.GLASS_SURFACE_WALLPAPER, scrollState) {
                        SwitchPreference(
                            checked = wallpaperSurfaceAdapter.state.value,
                            onCheckedChange = { checked ->
                                if (checked && (isHokoStyle || !isLauncherGlassSupported)) {
                                    wallpaperPermissionController.requestPermissionOrRun()
                                } else {
                                    wallpaperSurfaceAdapter.onChange(checked)
                                }
                            },
                            label = stringResource(id = R.string.glass_surface_wallpaper),
                            description = stringResource(id = R.string.glass_surface_wallpaper_description),
                        )
                    }
                    if (!isHokoStyle) {
                        SmootherHomeBlurPreference()
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_DOCK, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfaceDock.getAdapter(),
                                enabled = isLauncherGlassSupported,
                                label = stringResource(id = R.string.glass_surface_dock),
                                description = stringResource(id = R.string.glass_surface_dock_description),
                            )
                        }
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_SEARCH, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfaceSearch.getAdapter(),
                                enabled = isLauncherGlassSupported,
                                label = stringResource(id = R.string.glass_surface_search),
                            )
                        }
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_FOLDERS, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfaceFolders.getAdapter(),
                                enabled = isLauncherGlassSupported,
                                label = stringResource(id = R.string.glass_surface_folders),
                            )
                        }
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_POPUPS, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfacePopups.getAdapter(),
                                enabled = isLauncherGlassSupported,
                                label = stringResource(id = R.string.glass_surface_popups),
                            )
                        }
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_WIDGETS, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfaceWidgets.getAdapter(),
                                enabled = isLauncherGlassSupported,
                                label = stringResource(id = R.string.glass_surface_widgets),
                            )
                        }
                    }
                    ScrollAnchor(ScrollKeys.GLASS_SURFACE_DRAWER, scrollState) {
                        SwitchPreference(
                            checked = drawerSurfaceAdapter.state.value,
                            onCheckedChange = { checked ->
                                if (checked && (isHokoStyle || !isLauncherGlassSupported)) {
                                    drawerPermissionController.requestPermissionOrRun()
                                } else {
                                    drawerSurfaceAdapter.onChange(checked)
                                }
                            },
                            label = stringResource(
                                id = if (isHokoStyle) R.string.app_drawer_label else R.string.glass_surface_drawer,
                            ),
                            description = stringResource(
                                id = if (isHokoStyle) R.string.drawer_hoko_blur_description else R.string.glass_surface_drawer_description,
                            ),
                        )
                    }
                    ScrollAnchor(ScrollKeys.GLASS_SURFACE_SETTINGS, scrollState) {
                        SwitchPreference(
                            checked = settingsSurfaceAdapter.state.value,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    settingsSurfacePermissionController.requestPermissionOrRun()
                                } else {
                                    settingsSurfaceAdapter.onChange(false)
                                }
                            },
                            label = stringResource(id = R.string.glass_surface_settings),
                            description = stringResource(id = R.string.glass_surface_settings_description),
                        )
                    }
                    ExpandAndShrink(visible = !isHokoStyle) {
                        ScrollAnchor(ScrollKeys.GLASS_SURFACE_SHEETS, scrollState) {
                            SwitchPreference(
                                adapter = prefs.glassSurfaceSheets.getAdapter(),
                                enabled = isGlassBlurSupported,
                                label = stringResource(id = R.string.glass_surface_sheets),
                            )
                        }
                    }
                }
            }
        }

        WallpaperPermissionToggleDialog(settingsSurfacePermissionController)
        WallpaperPermissionToggleDialog(drawerPermissionController)
        WallpaperPermissionToggleDialog(wallpaperPermissionController)
    }
}

/**
 * Offers wallpaper access when a wallpaper-backed blur surface is active. With it, the launcher
 * blurs the static wallpaper once itself (HomeBackdrop / blur-engine / HokoBlur fallback) instead
 * of the compositor blurring every frame.
 */
@Composable
private fun SmootherHomeBlurPreference() {
    val prefs = preferenceManager2()
    val context = LocalContext.current
    // Without compositor blur (Android 10 and 11, or a device without window blur), the copy is
    // the only way launcher glass can blur, so every launcher surface needs the access.
    val noWindowBlur = remember { !HomeBackdrop.deviceHasWindowBlur(context) }
    val needsWallpaper = listOfNotNull(
        prefs.glassSurfaceSettings,
        prefs.glassSurfaceWallpaper,
        prefs.glassSurfaceDock,
        prefs.glassSurfaceSearch,
        prefs.glassSurfaceFolders,
        prefs.glassSurfaceDrawer,
        prefs.glassSurfacePopups.takeIf { noWindowBlur },
        prefs.glassSurfaceWidgets.takeIf { noWindowBlur },
    ).any { it.getAdapter().state.value }
    val fileAccessManager = remember { FileAccessManager.getInstance(context) }
    val wallpaperAccess by fileAccessManager.wallpaperAccessState.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        fileAccessManager.refresh()
        onPauseOrDispose { }
    }

    ExpandAndShrink(visible = needsWallpaper && wallpaperAccess == FileAccessState.Denied) {
        ClickablePreference(
            label = stringResource(
                id = if (noWindowBlur) R.string.glass_wallpaper_access_label else R.string.glass_smoother_home_label,
            ),
            subtitle = stringResource(
                id = if (noWindowBlur) {
                    R.string.glass_wallpaper_access_required_description
                } else {
                    R.string.glass_smoother_home_description
                },
            ),
            onClick = { showDialog = true },
        )
    }
    if (showDialog) {
        WallpaperAccessPermissionDialog(
            onDismiss = { showDialog = false },
            onPermissionRequest = { fileAccessManager.refresh() },
        )
    }
}

private val glassStyleEntries = listOf(
    ListPreferenceEntry(GLASS_STYLE_STANDARD) { stringResource(id = R.string.glass_blur_style_standard) },
    ListPreferenceEntry(GLASS_STYLE_LIQUID) { stringResource(id = R.string.glass_blur_style_liquid) },
    ListPreferenceEntry(GLASS_STYLE_HOKO) { stringResource(id = R.string.glass_blur_style_hoko) },
)
