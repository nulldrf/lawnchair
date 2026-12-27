package app.lawnchair.ui.preferences.components.reorderable

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.lawnchair.ui.preferences.components.layout.LocalPreferenceContainerColor
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.theme.Symbols
import app.lawnchair.ui.theme.preferenceGroupColor
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableListItemScope

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReorderablePreferenceItem(
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    content: @Composable () -> Unit,
) {
    val shape = if (isDragging) {
        RoundedCornerShape(24.dp)
    } else {
        ListItemDefaults.segmentedShapes(
            index = index,
            count = count.coerceAtLeast(1),
        ).shape
    }
    Card(
        elevation = if (isDragging) {
            CardDefaults.elevatedCardElevation()
        } else {
            CardDefaults.cardElevation(0.dp)
        },
        colors = if (isDragging) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            )
        } else {
            CardDefaults.cardColors(
                containerColor = preferenceGroupColor(),
            )
        },
        shape = shape,
        modifier = modifier,
    ) {
        CompositionLocalProvider(LocalPreferenceContainerColor provides Color.Transparent) {
            content()
        }
    }
}

@Composable
fun ReorderableSwitchPreference(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    dragHandle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    enabled: Boolean = true,
    description: String? = null,
) {
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    val wrappedOnCheckedChange: (Boolean) -> Unit = { newValue ->
        mMSDLPlayerWrapper.playToken(if (newValue) MSDLToken.SWITCH_ON else MSDLToken.SWITCH_OFF)
        onCheckedChange(newValue)
    }
    PreferenceTemplate(
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = interactionSource,
            indication = ripple(),
            onValueChange = wrappedOnCheckedChange,
        ),
        contentModifier = Modifier
            .fillMaxHeight(),
        title = { Text(text = label) },
        description = description?.let { { Text(text = it) } },
        startWidget = {
            dragHandle()
        },
        endWidget = {
            Switch(
                modifier = Modifier
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                    .height(24.dp),
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedIconColor = MaterialTheme.colorScheme.primary,
                ),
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
        enabled = enabled,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            draggedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            // dragHandle can be enabled even if the rest of the item is disabled
            disabledLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@Composable
fun ReorderableDragHandle(
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    isDraggable: Boolean = true,
) {
    IconButton(
        modifier = modifier.clearAndSetSemantics {},
        enabled = isDraggable,
        onClick = {},
        interactionSource = interactionSource,
    ) {
        Icon(
            imageVector = Symbols.DragHandle,
            contentDescription = null,
            modifier = Modifier.width(24.dp),
        )
    }
}

@Composable
fun ReorderableDragHandle(
    scope: ReorderableListItemScope,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    isDraggable: Boolean = true,
    onDragStart: () -> Unit = {},
    onDragStop: () -> Unit = {},
) {
    ObserveReorderHapticFeedback(interactionSource)

    ReorderableDragHandle(
        modifier = with(scope) {
            modifier.longPressDraggableHandle(
                enabled = isDraggable,
                interactionSource = interactionSource,
                onDragStarted = {
                    onDragStart()
                },
                onDragStopped = {
                    onDragStop()
                },
            )
        },
        interactionSource = interactionSource,
        isDraggable = isDraggable,
    )
}

@Composable
fun ReorderableDragHandle(
    scope: ReorderableCollectionItemScope,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    isDraggable: Boolean = true,
    onDragStart: () -> Unit = {},
    onDragStop: () -> Unit = {},
) {
    ObserveReorderHapticFeedback(interactionSource)

    ReorderableDragHandle(
        modifier = with(scope) {
            modifier.longPressDraggableHandle(
                enabled = isDraggable,
                interactionSource = interactionSource,
                onDragStarted = {
                    onDragStart()
                },
                onDragStopped = {
                    onDragStop()
                },
            )
        },
        interactionSource = interactionSource,
        isDraggable = isDraggable,
    )
}
