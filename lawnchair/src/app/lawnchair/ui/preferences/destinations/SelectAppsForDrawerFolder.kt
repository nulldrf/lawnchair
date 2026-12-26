package app.lawnchair.ui.preferences.destinations

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lawnchair.data.folder.FolderEntry
import app.lawnchair.data.folder.model.FolderViewModel
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.AppItem
import app.lawnchair.ui.preferences.components.AppItemPlaceholder
import app.lawnchair.ui.preferences.components.controls.AppSearchEmptyState
import app.lawnchair.ui.preferences.components.controls.InlineAppSearchBar
import app.lawnchair.ui.preferences.components.controls.filterAppsByQuery
import app.lawnchair.ui.preferences.components.controls.withoutTopPadding
import app.lawnchair.ui.preferences.components.layout.PreferenceLazyColumn
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.ui.preferences.components.layout.preferenceGroupItems
import app.lawnchair.ui.preferences.components.reorderable.PositionalList
import app.lawnchair.ui.preferences.components.reorderable.PositionalListOverflowMenu
import app.lawnchair.ui.preferences.components.reorderable.PositionalListState
import app.lawnchair.ui.preferences.components.reorderable.rememberPositionalListState
import app.lawnchair.util.App
import app.lawnchair.util.appsState
import com.android.launcher3.R
import com.android.launcher3.util.LabelComparator
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Composable
fun SelectAppsForDrawerFolder(
    folderInfoId: Int?,
    modifier: Modifier = Modifier,
    viewModel: FolderViewModel = viewModel(),
) {
    if (folderInfoId == null) {
        val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        backDispatcher?.onBackPressed()
        return
    }

    // The same order as after sorting in the list.
    val apps by appsState(comparator = remember { compareBy<App, String>(LabelComparator()) { it.label } })
    val folderEntry by viewModel.getFolderFlowForId(folderInfoId).collectAsStateWithLifecycle(null)
    val allFolderItemKeys by viewModel.allFolderItemKeys.collectAsStateWithLifecycle()

    SelectAppsForDrawerFolder(
        folderEntry = folderEntry,
        apps = apps,
        allFolderItemKeys = allFolderItemKeys,
        onUpdate = { title, componentKeys ->
            viewModel.updateFolderItems(folderInfoId, title, componentKeys)
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SelectAppsForDrawerFolder(
    folderEntry: FolderEntry?,
    apps: List<App>,
    allFolderItemKeys: Set<String>?,
    onUpdate: (title: String, componentKeys: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    var filterNonUniqueItems by remember { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val activeIds = remember(folderEntry) {
        folderEntry?.itemComponentKeys ?: emptyList()
    }

    val (positionalItems, activeCount) = remember(apps, activeIds, filterNonUniqueItems, allFolderItemKeys) {
        val filtered = apps.filter { app ->
            if (filterNonUniqueItems) {
                // Full component keys include the user, so the same app in another
                // profile (work, dual apps) stays available.
                val key = app.key.toString()
                allFolderItemKeys?.contains(key) != true || activeIds.contains(key)
            } else {
                true
            }
        }
        PositionalListState.prepareCategorizedItems(
            allItems = filtered,
            enabledIds = activeIds,
            idSelector = { it.key.toString() },
        )
    }

    val loading = folderEntry == null || apps.isEmpty()

    val state = key(loading) {
        rememberPositionalListState(
            items = positionalItems,
            activeCount = activeCount,
            onOrderChange = { newList, newCount ->
                val sorted = PositionalListState.sortInactiveItems(newList, newCount) { it.label }
                val activeKeys = PositionalListState.getEnabledKeys(sorted, newCount)
                onUpdate(folderEntry?.title.toString(), activeKeys)
            },
            labelSelector = { it.label },
        )
    }

    val searchListState = rememberLazyListState()
    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotEmpty()) {
            searchListState.scrollToItem(0)
        }
    }

    PreferenceScaffold(
        label = if (loading) {
            stringResource(R.string.loading)
        } else {
            stringResource(R.string.x_with_y_count, folderEntry.title, state.activeCount)
        },
        modifier = modifier,
        actions = {
            if (!loading) {
                PositionalListOverflowMenu(
                    state = state,
                ) { hideMenu ->
                    DropdownMenuItem(
                        onClick = {
                            filterNonUniqueItems = !filterNonUniqueItems
                            hideMenu()
                        },
                        trailingIcon = {
                            if (filterNonUniqueItems) Icon(Icons.Rounded.Check, null)
                        },
                        text = { Text(stringResource(R.string.folders_filter_duplicates)) },
                    )
                }
            }
        },
        isExpandedScreen = LocalIsExpandedScreen.current,
    ) { contentPadding ->
        Column(modifier = Modifier.fillMaxSize()) {
            InlineAppSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                modifier = Modifier.padding(
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 4.dp,
                ),
            )
            val listPadding = contentPadding.withoutTopPadding()
            Crossfade(
                targetState = loading,
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds(),
                label = "",
            ) { isLoading ->
                if (isLoading) {
                    PreferenceLazyColumn(listPadding, enabled = false, state = rememberLazyListState()) {
                        preferenceGroupItems(
                            count = 20,
                            isFirstChild = true,
                        ) {
                            AppItemPlaceholder {
                                Spacer(Modifier.width(24.dp))
                            }
                        }
                    }
                } else if (searchQuery.isNotBlank()) {
                    val activeKeySet = remember(state.items, state.activeCount) {
                        state.items.take(state.activeCount).map { it.id }.toSet()
                    }
                    val matchingApps = remember(state.items, searchQuery) {
                        filterAppsByQuery(state.items.map { it.data }, searchQuery)
                    }
                    PreferenceLazyColumn(listPadding, state = searchListState) {
                        if (matchingApps.isEmpty()) {
                            item(key = "empty_search") {
                                AppSearchEmptyState()
                            }
                        } else {
                            preferenceGroupItems(
                                items = matchingApps,
                                isFirstChild = true,
                            ) { _, app ->
                                val itemKey = app.key.toString()
                                val isActive = itemKey in activeKeySet
                                AppItem(
                                    app = app,
                                    onClick = {
                                        msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                        state.toggleItemStatus(itemKey, !isActive)
                                    },
                                    modifier = Modifier.semantics {
                                        role = Role.Checkbox
                                        toggleableState = ToggleableState(isActive)
                                    },
                                    endWidget = {
                                        IconButton(
                                            onClick = {
                                                msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                                state.toggleItemStatus(itemKey, !isActive)
                                            },
                                            shapes = IconButtonDefaults.shapes(),
                                            modifier = Modifier.clearAndSetSemantics {},
                                        ) {
                                            Icon(
                                                imageVector = if (isActive) Icons.Rounded.Remove else Icons.Rounded.Add,
                                                contentDescription = null,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                } else {
                    PositionalAppListPreference(
                        state = state,
                        contentPadding = listPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun PositionalAppListPreference(
    state: PositionalListState<App, String>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    PositionalList(
        state = state,
        itemContent = { app, dragHandle, toggle ->
            AppItem(
                app = app,
                onClick = {},
                widget = dragHandle,
                endWidget = toggle,
            )
        },
        contentPadding = contentPadding,
        modifier = modifier,
    )
}
