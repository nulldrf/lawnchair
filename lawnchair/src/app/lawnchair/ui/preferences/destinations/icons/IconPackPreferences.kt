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

package app.lawnchair.ui.preferences.destinations.icons

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.icons.iconpack.encodeIconPackPackages
import app.lawnchair.icons.iconpack.parseIconPackPackages
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.OverflowMenu
import app.lawnchair.ui.preferences.LocalPreferenceInteractor
import app.lawnchair.ui.preferences.components.DummyLauncherBox
import app.lawnchair.ui.preferences.components.DummyLauncherLayout
import app.lawnchair.ui.preferences.components.WallpaperPreview
import app.lawnchair.ui.preferences.components.WithWallpaper
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.PreferenceGroupHeading
import app.lawnchair.ui.preferences.components.layout.PreferenceLazyColumn
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.ui.preferences.components.layout.ProvideDescriptionTextStyle
import app.lawnchair.ui.preferences.components.layout.ProvideTitleTextStyle
import app.lawnchair.ui.preferences.components.reorderable.ReorderHapticFeedbackType
import app.lawnchair.ui.preferences.components.reorderable.rememberReorderHapticFeedback
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.google.android.msdl.data.model.MSDLToken
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

data class IconPackInfo(
    val name: String,
    val packageName: String,
    val icon: Drawable,
)

private enum class IconPackListKey {
    PREVIEW,
    HEADER_APPLIED,
    GHOST_APPLIED,
    SYSTEM_FALLBACK,
    HEADER_AVAILABLE,
    GHOST_AVAILABLE,
    GET_MORE,
}

@Composable
fun IconPackPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = preferenceManager2()
    val iconPackAdapter = prefs.iconPackPackage.getAdapter()
    val preferenceInteractor = LocalPreferenceInteractor.current
    val allPacks by preferenceInteractor.iconPacks.collectAsStateWithLifecycle()

    val systemPack = remember(allPacks) { allPacks.firstOrNull { it.packageName.isEmpty() } }
    val thirdPartyPacks = remember(allPacks) { allPacks.filter { it.packageName.isNotEmpty() } }

    var localApplied by remember { mutableStateOf<List<IconPackInfo>>(emptyList()) }
    var localAvailable by remember { mutableStateOf<List<IconPackInfo>>(emptyList()) }

    val lazyListState = rememberLazyListState()
    val haptic = rememberReorderHapticFeedback()
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }

    fun commitOrder(applied: List<IconPackInfo>) {
        val encoded = encodeIconPackPackages(applied.map { it.packageName })
        if (encoded != iconPackAdapter.state.value) {
            iconPackAdapter.onChange(encoded)
        }
    }

    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromPkg = from.key as? String ?: return@rememberReorderableLazyListState
        val fromAppliedIdx = localApplied.indexOfFirst { it.packageName == fromPkg }
        val fromAvailIdx = if (fromAppliedIdx == -1) {
            localAvailable.indexOfFirst { it.packageName == fromPkg }
        } else {
            -1
        }
        if (fromAppliedIdx == -1 && fromAvailIdx == -1) return@rememberReorderableLazyListState

        val moved = when (val toKey = to.key) {
            IconPackListKey.GHOST_APPLIED -> {
                if (fromAvailIdx != -1) {
                    val item = localAvailable[fromAvailIdx]
                    localAvailable = localAvailable.toMutableList().apply { removeAt(fromAvailIdx) }
                    localApplied = listOf(item) + localApplied
                    true
                } else {
                    false
                }
            }

            IconPackListKey.SYSTEM_FALLBACK -> {
                if (fromAvailIdx != -1) {
                    val item = localAvailable[fromAvailIdx]
                    localAvailable = localAvailable.toMutableList().apply { removeAt(fromAvailIdx) }
                    localApplied = localApplied + item
                    true
                } else if (fromAppliedIdx != -1) {
                    val item = localApplied[fromAppliedIdx]
                    localApplied = localApplied.toMutableList().apply { removeAt(fromAppliedIdx) }
                    localAvailable = listOf(item) + localAvailable
                    true
                } else {
                    false
                }
            }

            IconPackListKey.GHOST_AVAILABLE -> {
                if (fromAppliedIdx != -1) {
                    val item = localApplied[fromAppliedIdx]
                    localApplied = localApplied.toMutableList().apply { removeAt(fromAppliedIdx) }
                    localAvailable = listOf(item) + localAvailable
                    true
                } else {
                    false
                }
            }

            is String -> {
                val toAppliedIdx = localApplied.indexOfFirst { it.packageName == toKey }
                if (toAppliedIdx != -1) {
                    if (fromAppliedIdx != -1) {
                        if (fromAppliedIdx != toAppliedIdx) {
                            localApplied = localApplied.toMutableList().apply {
                                add(toAppliedIdx, removeAt(fromAppliedIdx))
                            }
                            true
                        } else {
                            false
                        }
                    } else {
                        val item = localAvailable[fromAvailIdx]
                        localAvailable = localAvailable.toMutableList().apply { removeAt(fromAvailIdx) }
                        localApplied = localApplied.toMutableList().apply { add(toAppliedIdx, item) }
                        true
                    }
                } else {
                    val toAvailIdx = localAvailable.indexOfFirst { it.packageName == toKey }
                    if (toAvailIdx != -1 && fromAppliedIdx != -1) {
                        val item = localApplied[fromAppliedIdx]
                        localApplied = localApplied.toMutableList().apply { removeAt(fromAppliedIdx) }
                        localAvailable = localAvailable.toMutableList().apply { add(toAvailIdx, item) }
                        true
                    } else {
                        false
                    }
                }
            }

            else -> false
        }

        if (moved) {
            haptic.performHapticFeedback(ReorderHapticFeedbackType.MOVE)
        }
    }

    // Sync local lists from persisted preference when installed packs or persisted pref change.
    LaunchedEffect(thirdPartyPacks, iconPackAdapter.state.value) {
        if (reorderableState.isAnyItemDragging) return@LaunchedEffect
        val packsByPkg = thirdPartyPacks.associateBy { it.packageName }
        val activeIds = parseIconPackPackages(iconPackAdapter.state.value)
        val activeSet = activeIds.toSet()
        localApplied = activeIds.mapNotNull { packsByPkg[it] }
        localAvailable = thirdPartyPacks
            .filterNot { it.packageName in activeSet }
            .sortedBy { it.name.lowercase() }
    }

    // Auto-apply directly once a drag finishes (never mid-drag, avoiding reload stutter).
    var wasDragging by remember { mutableStateOf(false) }
    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (wasDragging && !reorderableState.isAnyItemDragging) {
            localAvailable = localAvailable.sortedBy { it.name.lowercase() }
            commitOrder(localApplied)
        }
        wasDragging = reorderableState.isAnyItemDragging
    }

    fun applyAsPrimary(pack: IconPackInfo) {
        msdlPlayer.playToken(MSDLToken.TAP_HIGH_EMPHASIS)
        val newApplied = listOf(pack) + localApplied.filterNot { it.packageName == pack.packageName }
        val newAvailable = localAvailable
            .filterNot { it.packageName == pack.packageName }
            .sortedBy { it.name.lowercase() }
        localApplied = newApplied
        localAvailable = newAvailable
        commitOrder(newApplied)
    }

    fun deactivatePack(pack: IconPackInfo) {
        msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
        val newApplied = localApplied.filterNot { it.packageName == pack.packageName }
        val newAvailable = (localAvailable.filterNot { it.packageName == pack.packageName } + pack)
            .sortedBy { it.name.lowercase() }
        localApplied = newApplied
        localAvailable = newAvailable
        commitOrder(newApplied)
    }

    fun moveAppliedBy(index: Int, delta: Int): Boolean {
        val target = index + delta
        if (index !in localApplied.indices || target !in localApplied.indices) return false
        val newApplied = localApplied.toMutableList().apply { add(target, removeAt(index)) }
        localApplied = newApplied
        commitOrder(newApplied)
        return true
    }

    val showEmptyAppliedHint = localApplied.isEmpty() && thirdPartyPacks.isNotEmpty()
    val appliedSegmentCount = (if (showEmptyAppliedHint) 1 else localApplied.size) + 1

    val showEmptyAvailableHint = localAvailable.isEmpty() && localApplied.isNotEmpty()
    val availableSegmentCount = (if (showEmptyAvailableHint) 1 else localAvailable.size) + 1

    PreferenceScaffold(
        label = stringResource(id = R.string.icon_pack),
        modifier = modifier,
        isExpandedScreen = true,
        actions = {
            if (localApplied.isNotEmpty()) {
                OverflowMenu {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(id = R.string.action_reset)) },
                        onClick = {
                            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                            localAvailable = (localAvailable + localApplied).sortedBy { it.name.lowercase() }
                            localApplied = emptyList()
                            commitOrder(emptyList())
                            hideMenu()
                        },
                    )
                }
            }
        },
    ) { contentPadding ->
        PreferenceLazyColumn(
            state = lazyListState,
            contentPadding = contentPadding,
        ) {
            // ── Phone-frame live preview ─────────────────────────────────────
            item(key = IconPackListKey.PREVIEW) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HomeScreenMockup(iconPackAdapter = iconPackAdapter)
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // ── Section 1: Applied icon packs (priority order) ───────────────
            item(key = IconPackListKey.HEADER_APPLIED) {
                PreferenceGroupHeading(
                    heading = stringResource(id = R.string.icon_packs_applied_heading),
                )
            }

            if (showEmptyAppliedHint) {
                item(key = IconPackListKey.GHOST_APPLIED) {
                    ReorderableItem(
                        state = reorderableState,
                        key = IconPackListKey.GHOST_APPLIED,
                    ) {
                        SegmentedHintRow(
                            text = stringResource(id = R.string.icon_packs_empty_applied_hint),
                            segmentIndex = 0,
                            segmentCount = appliedSegmentCount,
                            isAnyDragging = reorderableState.isAnyItemDragging,
                        )
                    }
                }
            }

            itemsIndexed(
                items = localApplied,
                key = { _, item -> item.packageName },
            ) { index, pack ->
                val moveUpLabel = stringResource(id = R.string.reorderable_move_up)
                val moveDownLabel = stringResource(id = R.string.reorderable_move_down)
                val subtitle = if (index == 0) {
                    stringResource(id = R.string.icon_pack_primary_label)
                } else {
                    stringResource(id = R.string.icon_pack_fallback_label, index)
                }

                ReorderableItem(
                    state = reorderableState,
                    key = pack.packageName,
                    modifier = Modifier.semantics {
                        customActions = listOfNotNull(
                            if (index > 0) {
                                CustomAccessibilityAction(moveUpLabel) { moveAppliedBy(index, -1) }
                            } else {
                                null
                            },
                            if (index < localApplied.lastIndex) {
                                CustomAccessibilityAction(moveDownLabel) { moveAppliedBy(index, 1) }
                            } else {
                                null
                            },
                        )
                    },
                ) { isDragging ->
                    SegmentedDraggableIconPackRow(
                        pack = pack,
                        subtitle = subtitle,
                        segmentIndex = index,
                        segmentCount = appliedSegmentCount,
                        isDragging = isDragging,
                        isAnyDragging = reorderableState.isAnyItemDragging,
                        onDragStart = { haptic.performHapticFeedback(ReorderHapticFeedbackType.START) },
                        onDragStop = { haptic.performHapticFeedback(ReorderHapticFeedbackType.END) },
                        onClick = { deactivatePack(pack) },
                    )
                }
            }

            // Pinned System icons row at the bottom of Applied (non-draggable divider boundary)
            item(key = IconPackListKey.SYSTEM_FALLBACK) {
                ReorderableItem(
                    state = reorderableState,
                    key = IconPackListKey.SYSTEM_FALLBACK,
                ) {
                    SegmentedSystemIconsFallbackRow(
                        systemPack = systemPack,
                        hasAppliedCustomPacks = localApplied.isNotEmpty(),
                        segmentIndex = appliedSegmentCount - 1,
                        segmentCount = appliedSegmentCount,
                        isAnyDragging = reorderableState.isAnyItemDragging,
                    )
                }
            }

            // ── Section 2: Available icon packs ──────────────────────────────
            item(key = IconPackListKey.HEADER_AVAILABLE) {
                PreferenceGroupHeading(
                    heading = stringResource(id = R.string.icon_packs_available_heading),
                )
            }

            if (showEmptyAvailableHint) {
                item(key = IconPackListKey.GHOST_AVAILABLE) {
                    ReorderableItem(
                        state = reorderableState,
                        key = IconPackListKey.GHOST_AVAILABLE,
                    ) {
                        SegmentedHintRow(
                            text = stringResource(id = R.string.icon_packs_drag_to_disable_hint),
                            segmentIndex = 0,
                            segmentCount = availableSegmentCount,
                            isAnyDragging = reorderableState.isAnyItemDragging,
                        )
                    }
                }
            }

            itemsIndexed(
                items = localAvailable,
                key = { _, item -> item.packageName },
            ) { index, pack ->
                ReorderableItem(
                    state = reorderableState,
                    key = pack.packageName,
                ) { isDragging ->
                    SegmentedDraggableIconPackRow(
                        pack = pack,
                        subtitle = null,
                        segmentIndex = index,
                        segmentCount = availableSegmentCount,
                        isDragging = isDragging,
                        isAnyDragging = reorderableState.isAnyItemDragging,
                        onDragStart = { haptic.performHapticFeedback(ReorderHapticFeedbackType.START) },
                        onDragStop = { haptic.performHapticFeedback(ReorderHapticFeedbackType.END) },
                        onClick = { applyAsPrimary(pack) },
                    )
                }
            }

            item(key = IconPackListKey.GET_MORE) {
                val toastMessage = stringResource(id = R.string.error_no_market_or_browser_installed)
                SegmentedGetMoreIconPacksRow(
                    segmentIndex = availableSegmentCount - 1,
                    segmentCount = availableSegmentCount,
                    isAnyDragging = reorderableState.isAnyItemDragging,
                    onClick = {
                        msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                        openIconPackStore(context, toastMessage)
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Material 3 Expressive SegmentedListItem rows
// ---------------------------------------------------------------------------

@Composable
private fun animatedSegmentedContainerColor(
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
        label = "segmentedIconPackContainerColor",
    )
    return animated
}

@Composable
private fun ReorderableCollectionItemScope.SegmentedDraggableIconPackRow(
    pack: IconPackInfo,
    subtitle: String?,
    segmentIndex: Int,
    segmentCount: Int,
    isDragging: Boolean,
    isAnyDragging: Boolean,
    onDragStart: () -> Unit,
    onDragStop: () -> Unit,
    onClick: () -> Unit,
) {
    val containerColor = animatedSegmentedContainerColor(
        isDragging = isDragging,
        isAnyDragging = isAnyDragging,
    )
    val shapes = if (isDragging) {
        ListItemDefaults.segmentedShapes(index = 0, count = 1)
    } else {
        ListItemDefaults.segmentedShapes(index = segmentIndex, count = segmentCount)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (segmentIndex > 0) {
            Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
        }
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = ListItemDefaults.segmentedColors(
                containerColor = containerColor,
                supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .longPressDraggableHandle(
                    onDragStarted = { onDragStart() },
                    onDragStopped = { onDragStop() },
                ),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .draggableHandle(
                                onDragStarted = { onDragStart() },
                                onDragStopped = { onDragStop() },
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Image(
                        painter = rememberDrawablePainter(drawable = pack.icon),
                        contentDescription = null,
                        modifier = Modifier.size(38.dp),
                    )
                }
            },
            content = {
                ProvideTitleTextStyle {
                    Text(
                        text = pack.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            supportingContent = subtitle?.let { text ->
                {
                    ProvideDescriptionTextStyle {
                        Text(
                            text = text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun SegmentedSystemIconsFallbackRow(
    systemPack: IconPackInfo?,
    hasAppliedCustomPacks: Boolean,
    segmentIndex: Int,
    segmentCount: Int,
    isAnyDragging: Boolean,
) {
    val containerColor = animatedSegmentedContainerColor(
        isDragging = false,
        isAnyDragging = isAnyDragging,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (segmentIndex > 0) {
            Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
        }
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = segmentIndex, count = segmentCount),
            colors = ListItemDefaults.segmentedColors(
                containerColor = containerColor,
                supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (hasAppliedCustomPacks) 0.72f else 1f),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(44.dp))
                    if (systemPack != null) {
                        Image(
                            painter = rememberDrawablePainter(drawable = systemPack.icon),
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                        )
                    } else {
                        Spacer(modifier = Modifier.size(38.dp))
                    }
                }
            },
            content = {
                ProvideTitleTextStyle {
                    Text(
                        text = systemPack?.name ?: stringResource(id = R.string.system_icons),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            supportingContent = {
                ProvideDescriptionTextStyle {
                    Text(
                        text = stringResource(
                            id = if (hasAppliedCustomPacks) {
                                R.string.icon_pack_system_fallback_label
                            } else {
                                R.string.icon_pack_system_active_label
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        )
    }
}

@Composable
private fun SegmentedHintRow(
    text: String,
    segmentIndex: Int,
    segmentCount: Int,
    isAnyDragging: Boolean,
) {
    val containerColor = animatedSegmentedContainerColor(
        isDragging = false,
        isAnyDragging = isAnyDragging,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (segmentIndex > 0) {
            Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
        }
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = segmentIndex, count = segmentCount),
            colors = ListItemDefaults.segmentedColors(
                containerColor = containerColor,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            modifier = Modifier.fillMaxWidth(),
            content = {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }
}

@Composable
private fun SegmentedGetMoreIconPacksRow(
    segmentIndex: Int,
    segmentCount: Int,
    isAnyDragging: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = animatedSegmentedContainerColor(
        isDragging = false,
        isAnyDragging = isAnyDragging,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (segmentIndex > 0) {
            Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
        }
        SegmentedListItem(
            onClick = onClick,
            shapes = ListItemDefaults.segmentedShapes(index = segmentIndex, count = segmentCount),
            colors = ListItemDefaults.segmentedColors(
                containerColor = containerColor,
            ),
            contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
            modifier = Modifier.fillMaxWidth(),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(44.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            },
            content = {
                ProvideTitleTextStyle {
                    Text(
                        text = stringResource(id = R.string.get_more_icon_packs),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        )
    }
}

private fun openIconPackStore(context: Context, toastMessage: String) {
    val intent = Intent(
        Intent.ACTION_VIEW,
        "market://search?q=icon+pack&c=apps".toUri(),
    )
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    "https://play.google.com/store/search?q=icon+pack&c=apps".toUri(),
                ),
            )
        } catch (_: Exception) {
            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
        }
    }
}

// ---------------------------------------------------------------------------
// Phone-frame mockup
// ---------------------------------------------------------------------------

/**
 * A centered phone-shaped frame showing the live launcher home screen.
 *
 * Uses a width-only constraint so [DummyLauncherBox]'s internal aspectRatio
 * determines the height — ensuring the border follows the actual content area
 * with no side gaps.
 *
 * 1dp tinted border, no elevation — matching the KernelSU theme-screen look.
 */
@Composable
private fun HomeScreenMockup(
    iconPackAdapter: PreferenceAdapter<String>,
) {
    val primary = MaterialTheme.colorScheme.primary
    val phoneShape = RoundedCornerShape(28.dp)
    val borderColor = primary.copy(alpha = 0.25f)

    val idp = invariantDeviceProfile()

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val widthFraction = if (isLandscape) 0.45f else 0.65f

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        // WithWallpaper requires ColumnScope as its direct parent.
        Column(
            modifier = Modifier
                .fillMaxWidth(widthFraction),
        ) {
            WithWallpaper(displayWallpaperButton = false) { wallpaper ->
                DummyLauncherBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(width = 1.dp, color = borderColor, shape = phoneShape)
                        .clip(phoneShape),
                ) {
                    WallpaperPreview(
                        wallpaper = wallpaper,
                        modifier = Modifier.fillMaxSize(),
                    )
                    key(iconPackAdapter.state.value) {
                        DummyLauncherLayout(
                            idp = idp,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}
