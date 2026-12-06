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

package app.lawnchair.ui.preferences.components.layout

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Optional override for the container color of [PreferenceTemplate] items (e.g. set to
 * `surfaceContainerHigh` inside modal bottom sheets so segmented list items match settings
 * bottom sheet options).
 */
val LocalPreferenceContainerColor = compositionLocalOf<Color?> { null }

/***
 * A template used to create most preference-related components in the Preference UI.
 */
@Composable
fun PreferenceTemplate(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    enabled: Boolean = true,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    description: (@Composable () -> Unit)? = null,
    startWidget: (@Composable () -> Unit)? = null,
    endWidget: (@Composable () -> Unit)? = null,
    shapes: ListItemShapes = ListItemDefaults.shapes(),
    onClick: (() -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.segmentedColors(
        containerColor = LocalPreferenceContainerColor.current
            ?: MaterialTheme.colorScheme.surfaceContainer,
        disabledContainerColor = LocalPreferenceContainerColor.current
            ?: MaterialTheme.colorScheme.surfaceContainer,
        supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    interactionSource: MutableInteractionSource? = null,
) {
    val titleContent = @Composable {
        ProvideTitleTextStyle {
            title()
        }
    }

    val descriptionContent = description?.let {
        @Composable {
            ProvideDescriptionTextStyle {
                description()
            }
        }
    }

    Column(modifier) {
        if (onClick == null) {
            SegmentedListItem(
                content = titleContent,
                shapes = shapes,
                modifier = contentModifier,
                enabled = enabled,
                leadingContent = startWidget,
                trailingContent = endWidget,
                supportingContent = descriptionContent,
                verticalAlignment = verticalAlignment,
                colors = colors,
                contentPadding = contentPadding,
            )
        } else {
            SegmentedListItem(
                onClick = onClick,
                content = titleContent,
                shapes = shapes,
                modifier = contentModifier,
                enabled = enabled,
                leadingContent = startWidget,
                trailingContent = endWidget,
                supportingContent = descriptionContent,
                verticalAlignment = verticalAlignment,
                colors = colors,
                contentPadding = contentPadding,
                interactionSource = interactionSource,
            )
        }
    }
}

@Composable
fun ProvideTitleTextStyle(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextStyle provides MaterialTheme.typography.titleMedium,
        content = content,
    )
}

@Composable
fun ProvideDescriptionTextStyle(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextStyle provides MaterialTheme.typography.bodyMedium,
        content = content,
    )
}
