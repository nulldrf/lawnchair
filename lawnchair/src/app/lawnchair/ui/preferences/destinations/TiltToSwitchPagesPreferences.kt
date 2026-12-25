package app.lawnchair.ui.preferences.destinations

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.LottieIllustrationBanner
import app.lawnchair.ui.preferences.components.controls.MainSwitchPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import com.android.launcher3.R

@Composable
fun TiltToSwitchPagesPreferences(
    modifier: Modifier = Modifier,
) {
    val prefs2 = preferenceManager2()
    val scrollState = rememberPreferenceScrollState()
    val panToMoveEnabledAdapter = prefs2.panToMoveEnabled.getAdapter()
    val panToMoveSensitivityAdapter = prefs2.panToMoveSensitivity.getAdapter()

    PreferenceLayout(
        label = stringResource(id = R.string.pan_to_move_icon_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        LottieIllustrationBanner(resId = R.raw.anim_tilt_switch_pages)

        MainSwitchPreference(
            adapter = panToMoveEnabledAdapter,
            label = stringResource(id = R.string.pan_to_move_icon_label),
        ) {
            PreferenceGroup {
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

        PreferenceGroup {
            PreferenceTemplate(
                modifier = Modifier.padding(vertical = 4.dp),
                title = {},
                description = {
                    Text(
                        text = stringResource(id = R.string.pan_to_move_icon_description),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                startWidget = {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = null,
                    )
                },
            )
        }
    }
}
