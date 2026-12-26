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

package app.lawnchair.ui.preferences.destinations

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.OverflowMenuGrouped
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
import app.lawnchair.util.App
import app.lawnchair.util.appComparator
import app.lawnchair.util.appsState
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import java.util.Comparator.comparing

@Composable
fun HiddenAppsPreferences(
    modifier: Modifier = Modifier,
) {
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    val adapter = preferenceManager2().hiddenApps.getAdapter()
    val hiddenApps by adapter.state
    val pageTitle =
        if (hiddenApps.isEmpty()) {
            stringResource(id = R.string.hidden_apps_label)
        } else {
            stringResource(id = R.string.hidden_apps_label_with_count, hiddenApps.size)
        }
    val apps by appsState(comparator = hiddenAppsComparator(hiddenApps))
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredApps = remember(apps, searchQuery) { filterAppsByQuery(apps, searchQuery) }
    val state = rememberLazyListState()

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotEmpty()) {
            state.scrollToItem(0)
        }
    }

    PreferenceScaffold(
        label = pageTitle,
        actions = {
            if (apps.isNotEmpty()) {
                ListSortingOptions(
                    originalList = apps,
                    filteredList = hiddenApps,
                    onUpdateList = {
                        adapter.onChange(it)
                    },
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
                targetState = apps.isNotEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds(),
                label = "",
            ) { present ->
                if (present) {
                    PreferenceLazyColumn(listPadding, state = state) {
                        val toggleHiddenApp = { app: App ->
                            val key = app.key.toString()
                            val newSet = apps.asSequence()
                                .filter { hiddenApps.contains(it.key.toString()) }
                                .map { it.key.toString() }
                                .toMutableSet()
                            val isHidden = !hiddenApps.contains(key)
                            if (isHidden) newSet.add(key) else newSet.remove(key)
                            adapter.onChange(newSet)
                        }
                        if (filteredApps.isEmpty() && searchQuery.isNotBlank()) {
                            item(key = "empty_search") {
                                AppSearchEmptyState()
                            }
                        } else {
                            preferenceGroupItems(
                                items = filteredApps,
                                isFirstChild = true,
                            ) { _, app ->
                                val isChecked = hiddenApps.contains(app.key.toString())
                                AppItem(
                                    app = app,
                                    onClick = {
                                        mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                        toggleHiddenApp(app)
                                    },
                                    modifier = Modifier.semantics {
                                        role = Role.Checkbox
                                        toggleableState = ToggleableState(isChecked)
                                    },
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = null,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    PreferenceLazyColumn(listPadding, enabled = false) {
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ListSortingOptions(
    originalList: List<App>,
    filteredList: Set<String>,
    onUpdateList: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    OverflowMenuGrouped(modifier) {
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(0, 2),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(min = 196.dp),
        ) {
            DropdownMenuItem(
                onClick = {
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    val inverseSelection = originalList
                        .map { it.key.toString() }
                        .filter { !filteredList.contains(it) }
                        .toSet()
                    onUpdateList(inverseSelection)
                    hideMenu()
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_symbol_swap_horiz),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                text = {
                    Text(stringResource(R.string.inverse_selection))
                },
            )
            val originalKeys = originalList
                .map { it.key.toString() }
                .toSet()
            val selectedAll = originalKeys == filteredList
            DropdownMenuItem(
                onClick = {
                    onUpdateList(
                        if (selectedAll) {
                            emptySet()
                        } else {
                            originalList
                                .map { it.key.toString() }
                                .toSet()
                        },
                    )
                    mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    hideMenu()
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_symbol_select_all),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                text = {
                    Text(
                        stringResource(if (selectedAll) R.string.deselect_all else R.string.select_all),
                    )
                },
            )
        }

        Spacer(Modifier.height(MenuDefaults.GroupSpacing))

        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(1, 2),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.widthIn(min = 196.dp),
        ) {
            DropdownMenuItem(
                onClick = {
                    mMSDLPlayerWrapper.playToken(MSDLToken.SUCCESS)
                    onUpdateList(emptySet())
                    hideMenu()
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_symbol_restart_alt),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                colors = MenuDefaults.itemColors(
                    textColor = MaterialTheme.colorScheme.onErrorContainer,
                    leadingIconColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                text = {
                    Text(stringResource(R.string.action_reset))
                },
            )
        }
    }
}

@Composable
fun hiddenAppsComparator(hiddenApps: Set<String>): Comparator<App> = remember {
    comparing<App, Int> {
        if (hiddenApps.contains(it.key.toString())) 0 else 1
    }.then(appComparator)
}
