package app.lawnchair.ui.preferences.destinations

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.AppItem
import app.lawnchair.ui.preferences.components.AppItemPlaceholder
import app.lawnchair.ui.preferences.components.controls.AppSearchEmptyState
import app.lawnchair.ui.preferences.components.controls.InlineAppSearchBar
import app.lawnchair.ui.preferences.components.controls.ResetActionButton
import app.lawnchair.ui.preferences.components.controls.filterAppsByQuery
import app.lawnchair.ui.preferences.components.controls.withoutTopPadding
import app.lawnchair.ui.preferences.components.layout.PreferenceLazyColumn
import app.lawnchair.ui.preferences.components.layout.PreferenceScaffold
import app.lawnchair.ui.preferences.components.layout.preferenceGroupItems
import app.lawnchair.util.appsState
import com.android.launcher3.R

@Composable
fun SelectAppsForDrawerTab(
    tabId: String,
    modifier: Modifier = Modifier,
    folderId: String? = null,
) {
    val prefs2 = preferenceManager2()
    val tabsAdapter = prefs2.customDrawerTabs.getAdapter()
    val tabs = tabsAdapter.state.value
    val tab = remember(tabs, tabId) { tabs.find { it.id == tabId } }
    val folder = remember(tab, folderId) {
        if (folderId == null) null else tab?.folders?.find { it.id == folderId }
    }
    val apps by appsState()
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val selectedKeys = if (folderId != null) {
        folder?.apps ?: emptySet()
    } else {
        tab?.apps ?: emptySet()
    }

    // Keep stable alphabetical order without re-sorting when items are checked/unchecked.
    val visibleApps = remember(apps, searchQuery) {
        if (searchQuery.isBlank()) {
            apps
        } else {
            filterAppsByQuery(apps, searchQuery)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    fun updateSelectedApps(newApps: Set<String>) {
        if (tab == null) return
        if (folderId != null) {
            if (folder == null) return
            tabsAdapter.onChange(
                tabs.map { currentTab ->
                    if (currentTab.id == tab.id) {
                        currentTab.copy(
                            folders = currentTab.folders.map { currentFolder ->
                                if (currentFolder.id == folder.id) {
                                    currentFolder.copy(apps = newApps)
                                } else {
                                    currentFolder
                                }
                            },
                        )
                    } else {
                        currentTab
                    }
                },
            )
        } else {
            tabsAdapter.onChange(
                tabs.map { if (it.id == tab.id) it.copy(apps = newApps) else it },
            )
        }
    }

    fun toggleApp(appKey: String) {
        val newApps = if (selectedKeys.contains(appKey)) {
            selectedKeys - appKey
        } else {
            selectedKeys + appKey
        }
        updateSelectedApps(newApps)
    }

    val targetTitle = if (folderId != null) folder?.name else tab?.name
    val loading = targetTitle == null || apps.isEmpty()

    PreferenceScaffold(
        label = if (loading) {
            stringResource(R.string.loading)
        } else if (selectedKeys.isEmpty()) {
            targetTitle
        } else {
            stringResource(R.string.x_with_y_count, targetTitle, selectedKeys.size)
        },
        actions = {
            if (!loading && selectedKeys.isNotEmpty()) {
                ResetActionButton(
                    onClick = { updateSelectedApps(emptySet()) },
                )
            }
        },
        modifier = modifier,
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
                targetState = !loading,
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds(),
                label = "",
            ) { present ->
                if (present) {
                    PreferenceLazyColumn(
                        contentPadding = listPadding,
                        state = listState,
                    ) {
                        if (visibleApps.isEmpty() && searchQuery.isNotBlank()) {
                            item(key = "empty_search") {
                                AppSearchEmptyState()
                            }
                        } else {
                            preferenceGroupItems(
                                items = visibleApps,
                                isFirstChild = true,
                                key = { _, app -> app.key.toString() },
                            ) { _, app ->
                                val key = app.key.toString()
                                val isChecked = selectedKeys.contains(key)
                                AppItem(
                                    app = app,
                                    onClick = { toggleApp(key) },
                                    modifier = Modifier.semantics {
                                        role = Role.Checkbox
                                        toggleableState = ToggleableState(isChecked)
                                    },
                                    endWidget = {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = null,
                                        )
                                    },
                                )
                            }
                        }
                    }
                } else {
                    PreferenceLazyColumn(
                        contentPadding = listPadding,
                        enabled = false,
                    ) {
                        preferenceGroupItems(
                            count = 20,
                            isFirstChild = true,
                        ) {
                            AppItemPlaceholder {
                                Spacer(Modifier.width(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
