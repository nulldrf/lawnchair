package app.lawnchair.ui.preferences.components.controls

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.theme.LawnchairTheme
import app.lawnchair.ui.theme.Symbols
import app.lawnchair.ui.util.preview.PreferenceGroupPreviewContainer
import app.lawnchair.ui.util.preview.PreviewLawnchair
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

/**
 * A toggle to enable a list of preferences.
 */
@Composable
fun MainSwitchPreference(
    adapter: PreferenceAdapter<Boolean>,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    scrollKey: String? = null,
    scrollState: app.lawnchair.ui.preferences.components.layout.PreferenceScrollState? = null,
    content: @Composable () -> Unit,
) {
    MainSwitchPreference(
        checked = adapter.state.value,
        onCheckedChange = adapter::onChange,
        label = label,
        modifier = modifier,
        description = description,
        enabled = enabled,
        scrollKey = scrollKey,
        scrollState = scrollState,
        content = content,
    )
}

@Composable
fun MainSwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    scrollKey: String? = null,
    scrollState: app.lawnchair.ui.preferences.components.layout.PreferenceScrollState? = null,
    content: @Composable () -> Unit,
) {
    if (scrollKey != null && scrollState != null) {
        app.lawnchair.ui.preferences.components.layout.ScrollAnchor(scrollKey, scrollState) {
            MainSwitchPreference(
                checked = checked,
                onCheckedChange = onCheckedChange,
                label = label,
                modifier = modifier,
                enabled = enabled,
            )
        }
    } else {
        MainSwitchPreference(
            checked = checked,
            onCheckedChange = onCheckedChange,
            label = label,
            modifier = modifier,
            enabled = enabled,
        )
    }

    ExpandAndShrink(description != null) {
        if (description != null) {
            Row(
                modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 16.dp),
            ) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Crossfade(targetState = checked, label = "") { targetState ->
        if (targetState) {
            Column {
                content()
            }
        }
    }
}

@Composable
fun MainSwitchPreference(
    checked: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val contentPadding = 16.dp // This must match [PreferenceGroup]'s padding
    val interactionSource = remember { MutableInteractionSource() }
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)

    val wrappedOnCheckedChange: (Boolean) -> Unit = { newValue ->
        mMSDLPlayerWrapper.playToken(if (newValue) MSDLToken.SWITCH_ON else MSDLToken.SWITCH_OFF)
        onCheckedChange(newValue)
    }

    // Special case for SPEC_2025 schemes - especially "Vibrant"/"Expressive" style
    val switchColors = SwitchDefaults.colors(
        checkedIconColor = MaterialTheme.colorScheme.primary,
    )

    Column(
        modifier.padding(horizontal = contentPadding),
    ) {
        SegmentedListItem(
            onClick = { wrappedOnCheckedChange(!checked) },
            selected = checked,
            modifier = Modifier
                .defaultMinSize(minHeight = 72.dp)
                .semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                },
            shapes = ListItemDefaults.shapes().copy(
                shape = CircleShape,
                selectedShape = CircleShape,
                pressedShape = CircleShape,
                focusedShape = CircleShape,
                hoveredShape = CircleShape,
            ),
            enabled = enabled,
            contentPadding = PaddingValues(start = 32.dp, top = 16.dp, end = 20.dp, bottom = 16.dp),
            trailingContent = {
                Switch(
                    modifier = Modifier.padding(start = 12.dp),
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    interactionSource = interactionSource,
                    colors = switchColors,
                    thumbContent = {
                        if (checked) {
                            Icon(
                                imageVector = Symbols.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        } else {
                            Icon(
                                imageVector = Symbols.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    },
                )
            },
            colors = ListItemDefaults.segmentedColors(
                // Keep container and text colors consistent between checked and unchecked states.
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            ),
        ) {
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@PreviewLawnchair
@Composable
private fun MainSwitchPreferenceCheckedPreview() {
    LawnchairTheme {
        PreferenceGroupPreviewContainer {
            MainSwitchPreference(
                checked = true,
                onCheckedChange = {},
                label = "Main Switch Preference",
                description = "Description of the main switch preference",
            ) {
                Text(
                    text = "Expanded content",
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@PreviewLawnchair
@Composable
private fun MainSwitchPreferenceUncheckedPreview() {
    LawnchairTheme {
        PreferenceGroupPreviewContainer {
            MainSwitchPreference(
                checked = false,
                onCheckedChange = {},
                label = "Main Switch Preference",
                description = "Description of the main switch preference",
            ) {
                Text(
                    text = "Expanded content",
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
                )
            }
        }
    }
}
