package app.lawnchair.ui.preferences.destinations

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.gestures.handlers.OpenAppTarget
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
import app.lawnchair.util.appsState
import app.lawnchair.util.kotlinxJson
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Composable
fun PickAppForGesture(
    modifier: Modifier = Modifier,
) {
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    val apps by appsState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredApps = remember(apps, searchQuery) { filterAppsByQuery(apps, searchQuery) }
    val state = rememberLazyListState()

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotEmpty()) {
            state.scrollToItem(0)
        }
    }

    val activity = LocalContext.current as Activity
    fun onSelectApp(app: App) {
        val config: GestureHandlerConfig = GestureHandlerConfig.OpenApp(
            appName = app.label,
            target = OpenAppTarget.App(app.key),
        )
        val configString = kotlinxJson.encodeToString(config)
        activity.setResult(Activity.RESULT_OK, Intent().putExtra("config", configString))
        activity.finish()
    }

    PreferenceScaffold(
        label = stringResource(id = R.string.pick_app_for_gesture),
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
                        if (filteredApps.isEmpty() && searchQuery.isNotBlank()) {
                            item(key = "empty_search") {
                                AppSearchEmptyState()
                            }
                        } else {
                            preferenceGroupItems(
                                items = filteredApps,
                                isFirstChild = true,
                            ) { _, app ->
                                AppItem(
                                    app = app,
                                    onClick = {
                                        mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                        onSelectApp(app)
                                    },
                                )
                            }
                        }
                    }
                } else {
                    PreferenceLazyColumn(listPadding, enabled = false) {
                        preferenceGroupItems(
                            count = 20,
                            isFirstChild = true,
                        ) {
                            AppItemPlaceholder()
                        }
                    }
                }
            }
        }
    }
}
