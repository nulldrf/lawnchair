package app.lawnchair.ui.preferences.destinations

import android.content.res.Configuration
import androidx.annotation.Keep
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.TwoTabPreferenceLayout
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import app.lawnchair.ui.preferences.components.search.DockSearchPreference
import app.lawnchair.ui.preferences.components.search.DrawerSearchPreference
import app.lawnchair.ui.preferences.navigation.Search
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

@Keep // This is refed by a Kotlin serializer, we must keep it's fully qualified name.
enum class SearchRoute {
    DOCK_SEARCH,
    DRAWER_SEARCH,
}

@Composable
fun SearchBarPreference(
    id: SearchRoute,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val mMSDLPlayerWrapper = MSDLPlayerWrapper.INSTANCE.get(LocalContext.current)
    val navController = LocalNavController.current
    val preference = remember {
        movableContentOf {
            ClickablePreference(
                label = stringResource(R.string.search_bar_settings),
                modifier = modifier,
                hapticToken = null,
            ) {
                mMSDLPlayerWrapper.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                navController.navigate(route = Search(id))
            }
        }
    }

    if (showLabel) {
        PreferenceGroup(
            heading = stringResource(id = R.string.search_bar_label),
        ) {
            preference()
        }
    } else {
        preference()
    }
}

@Composable
fun SearchPreferences(
    modifier: Modifier = Modifier,
    currentTab: SearchRoute = SearchRoute.DOCK_SEARCH,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val idp = invariantDeviceProfile()
    val isPhoneLandscape = remember(idp, configuration) {
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            idp.getDeviceProfile(context).isVerticalBarLayout()
    }
    val deckLayout = preferenceManager2().deckLayout.getAdapter()
    val scrollState = rememberPreferenceScrollState()
    when {
        deckLayout.state.value -> {
            PreferenceLayout(
                label = stringResource(id = R.string.search_bar_label),
                backArrowVisible = !LocalIsExpandedScreen.current,
                modifier = modifier,
            ) {
                DockSearchPreference(scrollState = scrollState)
            }
        }

        isPhoneLandscape -> {
            PreferenceLayout(
                label = stringResource(id = R.string.search_bar_label),
                backArrowVisible = !LocalIsExpandedScreen.current,
                modifier = modifier,
            ) {
                DrawerSearchPreference(scrollState = scrollState)
            }
        }

        else -> {
            TwoTabPreferenceLayout(
                label = stringResource(id = R.string.search_bar_label),
                backArrowVisible = !LocalIsExpandedScreen.current,
                defaultPage = currentTab.ordinal,
                firstPageLabel = stringResource(id = R.string.dock_label),
                firstPageContent = {
                    DockSearchPreference(scrollState = scrollState)
                },
                secondPageLabel = stringResource(id = R.string.app_drawer_label),
                secondPageContent = {
                    Spacer(Modifier.height(8.dp))
                    DrawerSearchPreference(scrollState = scrollState)
                },
                modifier = modifier,
            )
        }
    }
}
