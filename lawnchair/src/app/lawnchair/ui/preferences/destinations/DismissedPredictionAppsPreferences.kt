package app.lawnchair.ui.preferences.destinations

import android.content.ComponentName
import android.os.UserHandle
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.lawnchair.predictions.LawnchairPredictionManager
import app.lawnchair.predictions.PredictionAppKey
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
import app.lawnchair.util.App
import app.lawnchair.util.appComparator
import app.lawnchair.util.appsState
import com.android.launcher3.R
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.ComponentKey
import java.util.Comparator.comparing

@Composable
fun DismissedPredictionAppsPreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val userCache = UserCache.INSTANCE.get(context)
    val dismissedAppsStore = remember {
        LawnchairPredictionManager.getInstance(context).dismissedAppsStore
    }

    var dismissedApps by remember {
        mutableStateOf(dismissedAppsStore.getEntries().toSet())
    }
    val dismissedComponentKeys = remember(dismissedApps) {
        dismissedApps.mapNotNull { key ->
            val info = PredictionAppKey.parse(key) ?: return@mapNotNull null
            val serial = info.userToken.toLongOrNull() ?: return@mapNotNull null
            val user = userCache.getUserForSerialNumber(serial) ?: return@mapNotNull null
            ComponentKey(ComponentName(info.packageName, info.className), user)
        }.toSet()
    }

    val userSerials = remember(context) {
        userCache.userProfiles.associateWith { userCache.getSerialNumberForUser(it).toString() }
    }

    val apps by appsState(comparator = dismissedPredictionAppsComparator(dismissedComponentKeys))
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredApps = remember(apps, searchQuery) { filterAppsByQuery(apps, searchQuery) }
    val listState = rememberLazyListState()

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    PreferenceScaffold(
        label = if (dismissedApps.isEmpty()) {
            stringResource(R.string.dismissed_prediction_apps_label)
        } else {
            stringResource(R.string.dismissed_prediction_apps_label_with_count, dismissedApps.size)
        },
        actions = {
            if (dismissedApps.isNotEmpty()) {
                ResetActionButton(
                    onClick = {
                        dismissedAppsStore.setEntries(emptySet())
                        dismissedApps = emptySet()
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
                    PreferenceLazyColumn(listPadding, state = listState) {
                        val toggleDismissedApp = { app: App ->
                            val userSerial = userSerials[app.key.user] ?: userCache.getSerialNumberForUser(app.key.user).toString()
                            val key = PredictionAppKey.create(app.key.componentName, userSerial)
                            if (!dismissedApps.contains(key)) {
                                dismissedAppsStore.add(key)
                            } else {
                                dismissedAppsStore.remove(key)
                            }
                            dismissedApps = dismissedAppsStore.getEntries().toSet()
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
                                val isChecked = app.key in dismissedComponentKeys
                                AppItem(
                                    app = app,
                                    onClick = toggleDismissedApp,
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

@Composable
private fun dismissedPredictionAppsComparator(dismissedComponentKeys: Set<ComponentKey>) = remember(dismissedComponentKeys) {
    Comparator<App> { a, b ->
        val aDismissed = a.key in dismissedComponentKeys
        val bDismissed = b.key in dismissedComponentKeys
        when {
            aDismissed == bDismissed -> appComparator.compare(a, b)
            aDismissed -> -1
            else -> 1
        }
    }
}
