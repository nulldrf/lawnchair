package app.lawnchair.ui.preferences.destinations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.animation.FolderAnimationSpeed
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.WallpaperAccessPermissionDialog
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.WarningPreference
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.isGestureNavContractCompatible
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.google.android.msdl.data.model.FeedbackLevel

@Composable
fun ExperimentalFeaturesPreferences(
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberPreferenceScrollState()
    val prefs2 = preferenceManager2()

    PreferenceLayout(
        label = stringResource(id = R.string.experimental_features_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        val enableWallpaperBlur = prefs2.enableWallpaperBlur.getAdapter()
        val context = LocalContext.current
        val fileAccessManager = remember { FileAccessManager.getInstance(context) }
        val allFilesAccessState by fileAccessManager.allFilesAccessState.collectAsStateWithLifecycle()
        val wallpaperAccessState by fileAccessManager.wallpaperAccessState.collectAsStateWithLifecycle()
        val hasPermission = wallpaperAccessState != FileAccessState.Denied
        var showPermissionDialog by remember { mutableStateOf(false) }

        PreferenceGroup(
            modifier = Modifier,
            heading = stringResource(R.string.workspace_label),
        ) {
            ScrollAnchor(ScrollKeys.FONT_PICKER, scrollState) {
                SwitchPreference(
                    adapter = prefs2.enableFontSelection.getAdapter(),
                    label = stringResource(id = R.string.font_picker_label),
                    description = stringResource(id = R.string.font_picker_description),
                )
            }
            ScrollAnchor(ScrollKeys.MAX_GRID_SIZE, scrollState) {
                SwitchPreference(
                    adapter = prefs2.workspaceIncreaseMaxGridSize.getAdapter(),
                    label = stringResource(id = R.string.workspace_increase_max_grid_size_label),
                    description = stringResource(id = R.string.workspace_increase_max_grid_size_description),
                )
            }
            ScrollAnchor(ScrollKeys.DECK_LAYOUT, scrollState) {
                SwitchPreference(
                    adapter = prefs2.showDeckLayout.getAdapter(),
                    label = stringResource(R.string.show_deck_layout),
                    description = stringResource(R.string.show_deck_layout_description),
                )
            }
            /* TODO: Make this stable in the next version of Lawnchair 16 */
            ScrollAnchor(ScrollKeys.EXP_FOLDER_ANIM_SPEED, scrollState) {
                ListPreference(
                    adapter = prefs2.folderAnimationSpeed.getAdapter(),
                    entries = FolderAnimationSpeed.entries(),
                    label = stringResource(R.string.folder_animation_speed_label),
                )
            }
            // Promote when we found a more permanent place for this feature.
            ScrollAnchor(ScrollKeys.EXP_ALWAYS_DEFAULT_HOME_PAGE, scrollState) {
                SwitchPreference(
                    adapter = prefs2.alwaysUseDefaultHomePage.getAdapter(),
                    label = stringResource(id = R.string.always_use_default_home_page_label),
                    description = stringResource(id = R.string.always_use_default_home_page_description),
                )
            }
            ScrollAnchor(ScrollKeys.EXP_WALLPAPER_BLUR, scrollState) {
                SwitchPreference(
                    checked = hasPermission && enableWallpaperBlur.state.value,
                    onCheckedChange = {
                        if (!hasPermission) {
                            showPermissionDialog = true
                        } else {
                            enableWallpaperBlur.onChange(it)
                        }
                    },
                    label = stringResource(id = R.string.wallpaper_blur),
                )
            }

            val canBlur = hasPermission && enableWallpaperBlur.state.value
            ExpandAndShrink(visible = canBlur) {
                ScrollAnchor(ScrollKeys.EXP_WALLPAPER_BLUR_AMOUNT, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.wallpaper_background_blur),
                        adapter = prefs2.wallpaperBlur.getAdapter(),
                        step = 5,
                        valueRange = 0..100,
                        showUnit = "%",
                    )
                }
            }
            ExpandAndShrink(visible = canBlur) {
                ScrollAnchor(ScrollKeys.EXP_WALLPAPER_BLUR_FACTOR, scrollState) {
                    SliderPreference(
                        label = stringResource(id = R.string.wallpaper_background_blur_factor),
                        adapter = prefs2.wallpaperBlurFactorThreshold.getAdapter(),
                        step = 1F,
                        valueRange = 0F..10F,
                    )
                }
            }
        }
        if (showPermissionDialog) {
            WallpaperAccessPermissionDialog(
                managedFilesChecked = allFilesAccessState != FileAccessState.Denied,
                onDismiss = {
                    showPermissionDialog = false
                },
                onPermissionRequest = { fileAccessManager.refresh() },
            )
        }
        LifecycleResumeEffect(Unit) {
            showPermissionDialog = false
            fileAccessManager.refresh()
            onPauseOrDispose { }
        }

        val enableGncAdapter = prefs2.enableGnc.getAdapter()
        val vibrationFeedbackLevelAdapter = prefs2.vibrationFeedbackLevel.getAdapter()

        PreferenceGroup(
            modifier = Modifier,
            heading = stringResource(R.string.internal_label),
            description = stringResource(R.string.internal_description),
        ) {
            ScrollAnchor(ScrollKeys.GNC, scrollState) {
                SwitchPreference(
                    adapter = enableGncAdapter,
                    label = stringResource(id = R.string.gesturenavcontract_label),
                    description = stringResource(id = R.string.gesturenavcontract_description),
                    enabled = Utilities.ATLEAST_Q,
                )
            }
            ExpandAndShrink(
                visible = enableGncAdapter.state.value && !isGestureNavContractCompatible,
            ) {
                WarningPreference(stringResource(R.string.gesturenavcontract_warning_incompatibility))
            }
            ScrollAnchor(ScrollKeys.VIBRATION_FEEDBACK_LEVEL, scrollState) {
                ListPreference(
                    adapter = vibrationFeedbackLevelAdapter,
                    entries = listOf(
                        ListPreferenceEntry(FeedbackLevel.NO_FEEDBACK.ordinal) {
                            stringResource(R.string.vibration_feedback_no_feedback_choice)
                        },
                        ListPreferenceEntry(FeedbackLevel.MINIMAL.ordinal) {
                            stringResource(R.string.vibration_feedback_minimal_choice)
                        },
                        ListPreferenceEntry(FeedbackLevel.DEFAULT.ordinal) {
                            stringResource(R.string.vibration_feedback_default_choice)
                        },
                        ListPreferenceEntry(FeedbackLevel.EXPRESSIVE.ordinal) {
                            stringResource(R.string.vibration_feedback_expressive_choice)
                        },
                    ),
                    label = stringResource(R.string.vibration_feedback_level_label),
                )
            }
        }
    }
}
