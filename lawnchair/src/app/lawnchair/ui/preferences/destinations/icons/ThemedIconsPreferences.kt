/*
 * Copyright 2024, Lawnchair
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

package app.lawnchair.ui.preferences.destinations.icons

import android.R as AndroidR
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.BottomSheetOptionItem
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.LocalPreferenceInteractor
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupHeading
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceScrollState
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.layout.ProvideDescriptionTextStyle
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.components.reorderable.a11yDrag
import app.lawnchair.ui.util.addIf
import app.lawnchair.ui.util.bottomSheetHandler
import app.lawnchair.util.Constants
import app.lawnchair.util.getThemedIconPacksInstalled
import app.lawnchair.util.isPackageInstalled
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.android.launcher3.util.painterResource
import com.google.android.msdl.data.model.MSDLToken
import sh.calvin.reorderable.ReorderableColumn

enum class ThemedIconsState(
    @StringRes val labelResourceId: Int,
    val themedIcons: Boolean = true,
    val drawerThemedIcons: Boolean = false,
) {
    Off(labelResourceId = R.string.themed_icons_off_label, themedIcons = false),
    Home(labelResourceId = R.string.themed_icons_home_label),
    HomeAndDrawer(
        labelResourceId = R.string.themed_icons_home_and_drawer_label,
        drawerThemedIcons = true,
    ),
    ;

    companion object {
        fun getForSettings(
            themedIcons: Boolean,
            drawerThemedIcons: Boolean,
        ) = entries.find {
            it.themedIcons == themedIcons && it.drawerThemedIcons == drawerThemedIcons
        } ?: Off
    }
}

enum class ThemedIconSource {
    SupportedApps,
    ThemedIconPack,
    ;

    companion object {
        fun getForSettings(
            prioritizeThemedIconSource: Boolean,
        ) = if (prioritizeThemedIconSource) {
            listOf(
                ThemedIconPack,
                SupportedApps,
            )
        } else {
            defaultOrder
        }

        fun saveSettings(
            list: List<ThemedIconSource>,
            onSave: (Boolean) -> Unit,
        ) {
            require(list.size == defaultOrder.size)
            require(list.toSet() == defaultOrder.toSet())

            onSave(list.first() == ThemedIconPack)
        }

        val defaultOrder = listOf(
            SupportedApps,
            ThemedIconPack,
        )
    }
}

@Composable
fun ThemedIconsPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val packageManager = context.packageManager

    val prefs = preferenceManager2()
    val themedIconsAdapter = prefs.themedIcons.getAdapter()
    val drawerThemedIconsAdapter = prefs.drawerThemedIcons.getAdapter()
    val themedIconPackAdapter = prefs.themedIconPackPackage.getAdapter()
    val forceMonochromeAdapter = prefs.forceIconMonochrome.getAdapter()
    val prioritizeThemedIconSourceAdapter = prefs.prioritizeThemedIconSource.getAdapter()
    val deckLayoutAdapter = prefs.deckLayout.getAdapter()
    val scrollState = rememberPreferenceScrollState()

    val rawState = ThemedIconsState.getForSettings(
        themedIcons = themedIconsAdapter.state.value,
        drawerThemedIcons = drawerThemedIconsAdapter.state.value,
    )
    val currentState = if (deckLayoutAdapter.state.value && rawState == ThemedIconsState.HomeAndDrawer) {
        ThemedIconsState.Home
    } else {
        rawState
    }
    val visibleStates = if (deckLayoutAdapter.state.value) {
        ThemedIconsState.entries.filterNot { it == ThemedIconsState.HomeAndDrawer }
    } else {
        ThemedIconsState.entries
    }

    val themedIconSources = ThemedIconSource.getForSettings(
        prioritizeThemedIconSource = prioritizeThemedIconSourceAdapter.state.value,
    )

    val preferenceInteractor = LocalPreferenceInteractor.current
    val themedIconPacks by preferenceInteractor.themedIconPacks.collectAsStateWithLifecycle()

    val themedIconPackEntries = themedIconPacks.map { item ->
        ListPreferenceEntry(
            value = item.packageName,
            label = { item.name },
        )
    }

    val themedIconPacksAvailable = packageManager
        .getThemedIconPacksInstalled(context)
        .any { packageManager.isPackageInstalled(it) } ||
        packageManager
            .isPackageInstalled(Constants.LAWNICONS_PACKAGE_NAME)

    PreferenceLayout(
        label = stringResource(id = R.string.themed_icon_title),
        modifier = modifier,
    ) {
        PreferenceGroup {
            visibleStates.forEach { state ->
                val isSelected = currentState == state
                PreferenceTemplate(
                    title = { Text(text = stringResource(id = state.labelResourceId)) },
                    contentModifier = Modifier.semantics {
                        role = Role.RadioButton
                        selected = isSelected
                    },
                    startWidget = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    onClick = {
                        themedIconsAdapter.onChange(newValue = state.themedIcons)
                        drawerThemedIconsAdapter.onChange(newValue = state.drawerThemedIcons)
                    },
                )
            }
        }

        PreferenceTemplate(
            title = {
                ProvideDescriptionTextStyle {
                    Text(
                        text = stringResource(id = R.string.themed_icons_description),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            startWidget = {
                Icon(
                    painter = painterResource(R.drawable.info_24px),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            },
            colors = ListItemDefaults.colors().copy(
                containerColor = Color.Transparent,
                selectedContainerColor = Color.Unspecified,
            ),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        ExpandAndShrink(currentState != ThemedIconsState.Off) {
            Column {
                val fallbackEnabled = !forceMonochromeAdapter.state.value
                ThemedIconSourceOrderGroup(
                    label = stringResource(R.string.what_to_apply_first),
                    items = themedIconSources,
                    allowReorder = fallbackEnabled,
                    onOrderChange = { list ->
                        if (fallbackEnabled) {
                            ThemedIconSource.saveSettings(
                                list = list,
                                onSave = { prioritizeThemedIconSourceAdapter.onChange(it) },
                            )
                        }
                    },
                    themedIconPackAdapter = themedIconPackAdapter,
                    themedIconPackEntries = themedIconPackEntries,
                    themedIconPacks = themedIconPacks,
                    themedIconPacksAvailable = themedIconPacksAvailable,
                    scrollState = scrollState,
                )

                PreferenceGroup(heading = stringResource(id = R.string.style)) {
                    ScrollAnchor(ScrollKeys.ENFORCE_THEMED_ICONS, scrollState) {
                        SwitchPreference(
                            adapter = forceMonochromeAdapter,
                            label = stringResource(id = R.string.enforce_themed_icons_title),
                            description = stringResource(id = R.string.enforce_themed_icons_description),
                        )
                    }
                    ScrollAnchor(ScrollKeys.TRANSPARENT_ICON_BG, scrollState) {
                        SwitchPreference(
                            adapter = prefs.transparentIconBackground.getAdapter(),
                            label = stringResource(id = R.string.transparent_background_icons_label),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun animatedSegmentedSourceContainerColor(
    isDragging: Boolean,
    isAnyDragging: Boolean,
): Color {
    val targetColor = when {
        isDragging -> MaterialTheme.colorScheme.surfaceContainerHigh
        isAnyDragging -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val animated by animateColorAsState(
        targetValue = targetColor,
        label = "segmentedThemedIconSourceContainerColor",
    )
    return animated
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemedIconSourceOrderGroup(
    label: String,
    items: List<ThemedIconSource>,
    allowReorder: Boolean,
    onOrderChange: (List<ThemedIconSource>) -> Unit,
    themedIconPackAdapter: PreferenceAdapter<String>,
    themedIconPackEntries: List<ListPreferenceEntry<String>>,
    themedIconPacks: List<IconPackInfo>,
    themedIconPacksAvailable: Boolean,
    scrollState: PreferenceScrollState,
) {
    val msdlPlayer = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    var localItems by remember { mutableStateOf(items) }
    var draggingItem by remember { mutableStateOf<ThemedIconSource?>(null) }

    LaunchedEffect(items) {
        if (localItems != items) {
            localItems = items
        }
    }

    LaunchedEffect(allowReorder) {
        if (!allowReorder) {
            draggingItem = null
        }
    }

    val isAnyDragging = draggingItem != null

    Column {
        PreferenceGroupHeading(label)
        if (allowReorder) {
            ReorderableColumn(
                list = localItems,
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                onSettle = { fromIndex, toIndex ->
                    val newItems = localItems.toMutableList().apply {
                        add(toIndex, removeAt(fromIndex))
                    }.toList()
                    localItems = newItems
                    onOrderChange(newItems)
                },
                onMove = {
                    msdlPlayer.playToken(MSDLToken.DRAG_INDICATOR_DISCRETE)
                },
            ) { index, item, isDragging ->
                key(item) {
                    ReorderableItem {
                        val dragModifier = Modifier
                            .longPressDraggableHandle(
                                onDragStarted = { draggingItem = item },
                                onDragStopped = { draggingItem = null },
                            )
                            .a11yDrag(
                                index = index,
                                items = localItems,
                                onMoveUp = {
                                    localItems = it
                                    onOrderChange(it)
                                },
                                onMoveDown = {
                                    localItems = it
                                    onOrderChange(it)
                                },
                            )
                        val handleModifier = Modifier.draggableHandle(
                            onDragStarted = { draggingItem = item },
                            onDragStopped = { draggingItem = null },
                        )
                        val containerColor = animatedSegmentedSourceContainerColor(
                            isDragging = isDragging,
                            isAnyDragging = isAnyDragging,
                        )
                        val shapes = if (isDragging) {
                            ListItemDefaults.segmentedShapes(index = 0, count = 1)
                        } else {
                            ListItemDefaults.segmentedShapes(index = index, count = localItems.size)
                        }

                        ThemedIconSourceRow(
                            item = item,
                            shapes = shapes,
                            containerColor = containerColor,
                            rowModifier = dragModifier,
                            handleModifier = handleModifier,
                            allowReorder = true,
                            themedIconPackAdapter = themedIconPackAdapter,
                            themedIconPackEntries = themedIconPackEntries,
                            themedIconPacks = themedIconPacks,
                            themedIconPacksAvailable = themedIconPacksAvailable,
                            scrollState = scrollState,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                localItems.forEachIndexed { index, item ->
                    key(item) {
                        ThemedIconSourceRow(
                            item = item,
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = localItems.size),
                            containerColor = animatedSegmentedSourceContainerColor(
                                isDragging = false,
                                isAnyDragging = false,
                            ),
                            rowModifier = Modifier,
                            handleModifier = Modifier,
                            allowReorder = false,
                            themedIconPackAdapter = themedIconPackAdapter,
                            themedIconPackEntries = themedIconPackEntries,
                            themedIconPacks = themedIconPacks,
                            themedIconPacksAvailable = themedIconPacksAvailable,
                            scrollState = scrollState,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemedIconSourceRow(
    item: ThemedIconSource,
    shapes: androidx.compose.material3.ListItemShapes,
    containerColor: Color,
    allowReorder: Boolean,
    themedIconPackAdapter: PreferenceAdapter<String>,
    themedIconPackEntries: List<ListPreferenceEntry<String>>,
    themedIconPacks: List<IconPackInfo>,
    themedIconPacksAvailable: Boolean,
    scrollState: PreferenceScrollState,
    rowModifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    when (item) {
        ThemedIconSource.SupportedApps -> {
            SegmentedSystemThemedIconsRow(
                shapes = shapes,
                containerColor = containerColor,
                allowReorder = allowReorder,
                rowModifier = rowModifier,
                handleModifier = handleModifier,
            )
        }

        ThemedIconSource.ThemedIconPack -> {
            ScrollAnchor(ScrollKeys.FALLBACK_ICON_SOURCE, scrollState) {
                SegmentedThemedIconPackRow(
                    shapes = shapes,
                    containerColor = containerColor,
                    themedIconPackAdapter = themedIconPackAdapter,
                    themedIconPackEntries = themedIconPackEntries,
                    fallbackEnabled = allowReorder,
                    themedIconPacks = themedIconPacks,
                    themedIconPacksAvailable = themedIconPacksAvailable,
                    rowModifier = rowModifier,
                    handleModifier = handleModifier,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedSystemThemedIconsRow(
    shapes: androidx.compose.material3.ListItemShapes,
    containerColor: Color,
    allowReorder: Boolean,
    rowModifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    SegmentedListItem(
        onClick = {},
        enabled = allowReorder,
        shapes = shapes,
        colors = ListItemDefaults.segmentedColors(
            containerColor = containerColor,
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        modifier = rowModifier.fillMaxWidth(),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .then(handleModifier),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .width(24.dp)
                            .addIf(!allowReorder) { alpha(0.38f) },
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }
        },
        trailingContent = {
            Switch(
                modifier = Modifier
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                    .height(24.dp),
                checked = true,
                onCheckedChange = null,
                enabled = false,
                colors = SwitchDefaults.colors(
                    checkedIconColor = MaterialTheme.colorScheme.primary,
                ),
                thumbContent = {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
    ) {
        Text(text = stringResource(R.string.themed_icons_system))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedThemedIconPackRow(
    shapes: androidx.compose.material3.ListItemShapes,
    containerColor: Color,
    themedIconPackAdapter: PreferenceAdapter<String>,
    themedIconPackEntries: List<ListPreferenceEntry<String>>,
    fallbackEnabled: Boolean,
    themedIconPacks: List<IconPackInfo>,
    themedIconPacksAvailable: Boolean,
    rowModifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    val bottomSheetHandler = bottomSheetHandler
    val msdlPlayer = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    val label = stringResource(id = R.string.themed_icons_source_title)
    val currentValue = themedIconPackAdapter.state.value
    val isInteractive = themedIconPacksAvailable && fallbackEnabled
    val currentDescription = if (themedIconPacksAvailable) {
        themedIconPackEntries.firstOrNull { it.value == currentValue }?.label?.invoke()
    } else {
        stringResource(R.string.lawnicons_not_installed_description)
    }

    SegmentedListItem(
        onClick = {
            if (!isInteractive) return@SegmentedListItem
            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
            bottomSheetHandler.show(allowPartialExpand = themedIconPackEntries.size > 6) {
                ModalBottomSheetContent(
                    title = { Text(label) },
                    dismissButton = {
                        OutlinedButton(
                            onClick = { bottomSheetHandler.hide() },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(text = stringResource(id = AndroidR.string.cancel))
                        }
                    },
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        itemsIndexed(themedIconPackEntries) { index, item ->
                            BottomSheetOptionItem(
                                label = item.label(),
                                selected = item.value == currentValue,
                                index = index,
                                count = themedIconPackEntries.size,
                                enabled = item.enabled,
                                trailingContent = item.endWidget,
                                onClick = {
                                    msdlPlayer.playToken(MSDLToken.TAP_LOW_EMPHASIS)
                                    if (item.enabled) {
                                        themedIconPackAdapter.onChange(item.value)
                                        bottomSheetHandler.hide()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        },
        enabled = isInteractive,
        shapes = shapes,
        colors = ListItemDefaults.segmentedColors(
            containerColor = containerColor,
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        modifier = rowModifier.fillMaxWidth(),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .then(handleModifier),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .width(24.dp)
                            .addIf(!fallbackEnabled) { alpha(0.38f) },
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }
        },
        supportingContent = currentDescription?.let { { Text(text = it) } },
        trailingContent = if (themedIconPacksAvailable) {
            {
                themedIconPacks.firstOrNull { it.packageName == currentValue }?.icon?.let { icon ->
                    Image(
                        painter = painterResource(icon),
                        contentDescription = null,
                        modifier = Modifier
                            .size(42.dp)
                            .addIf(!fallbackEnabled) {
                                alpha(0.38f)
                            },
                    )
                }
            }
        } else {
            null
        },
    ) {
        Text(text = label)
    }
}
