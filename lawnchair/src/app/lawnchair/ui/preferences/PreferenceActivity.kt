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

package app.lawnchair.ui.preferences

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.setCached
import app.lawnchair.ui.preferences.navigation.PreferenceRoute
import app.lawnchair.ui.theme.EdgeToEdge
import app.lawnchair.ui.theme.LawnchairTheme
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.LocalPermissionRefreshTick
import com.google.accompanist.adaptive.calculateDisplayFeatures
import kotlinx.serialization.json.Json

class PreferenceActivity : ComponentActivity() {
    private val permissionRefreshTick = mutableIntStateOf(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val permissionSettleRunnable = Runnable { dispatchPermissionRefresh() }
    private val permissionLateSettleRunnable = Runnable { dispatchPermissionRefresh() }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialRoute: PreferenceRoute? = intent.getStringExtra(EXTRA_DESTINATION_ROUTE)?.let { routeString ->
            try {
                Json.decodeFromString<PreferenceRoute>(routeString)
            } catch (e: Exception) {
                null // Fallback to default if deserialization fails
            }
        }
        val parentRoutes: List<PreferenceRoute> = intent.getStringArrayListExtra(EXTRA_PARENT_ROUTES)
            ?.mapNotNull { routeString ->
                try {
                    Json.decodeFromString<PreferenceRoute>(routeString)
                } catch (e: Exception) {
                    null
                }
            }
            .orEmpty()

        setContent {
            LawnchairTheme {
                EdgeToEdge()
                CompositionLocalProvider(LocalPermissionRefreshTick provides permissionRefreshTick.intValue) {
                    Preferences(
                        windowSizeClass = calculateWindowSizeClass(this),
                        displayFeatures = calculateDisplayFeatures(this),
                        startDestination = initialRoute,
                        parentRoutes = parentRoutes,
                        intent = intent,
                    )
                }
            }
        }
        PreferenceManager2.getInstance(this).hasOpenedSettings.setCached(true)
    }

    override fun onResume() {
        super.onResume()
        cancelPendingPermissionRefreshes()
        dispatchPermissionRefresh()
        mainHandler.postDelayed(permissionSettleRunnable, PERMISSION_SETTLE_DELAY_MS)
        mainHandler.postDelayed(permissionLateSettleRunnable, PERMISSION_LATE_SETTLE_DELAY_MS)
    }

    override fun onPause() {
        cancelPendingPermissionRefreshes()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            dispatchPermissionRefresh()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Drop cached settings blur bitmap on every orientation/size change so the
        // new orientation always takes a fresh crop from the system wallpaper.
        SettingsWallpaperBlurHelper.clearCache()
    }

    override fun onDestroy() {
        cancelPendingPermissionRefreshes()
        SettingsWallpaperBlurHelper.clearCache()
        super.onDestroy()
    }

    private fun dispatchPermissionRefresh() {
        FileAccessManager.getInstance(this).refresh()
        permissionRefreshTick.intValue++
    }

    private fun cancelPendingPermissionRefreshes() {
        mainHandler.removeCallbacks(permissionSettleRunnable)
        mainHandler.removeCallbacks(permissionLateSettleRunnable)
    }

    companion object {

        private const val EXTRA_DESTINATION_ROUTE = "app.lawnchair.ui.preferences.DESTINATION_ROUTE"
        private const val EXTRA_PARENT_ROUTES = "app.lawnchair.ui.preferences.PARENT_ROUTES"
        private const val PERMISSION_SETTLE_DELAY_MS = 250L
        private const val PERMISSION_LATE_SETTLE_DELAY_MS = 750L

        @JvmStatic
        @JvmOverloads
        fun createIntent(
            context: Context,
            destination: PreferenceRoute,
            parents: List<PreferenceRoute> = emptyList(),
        ): Intent {
            val intent = Intent(context, PreferenceActivity::class.java)
            val routeString = Json.encodeToString(destination)
            intent.putExtra(EXTRA_DESTINATION_ROUTE, routeString)
            if (parents.isNotEmpty()) {
                val encodedParents = ArrayList(parents.map { Json.encodeToString(it) })
                intent.putStringArrayListExtra(EXTRA_PARENT_ROUTES, encodedParents)
            }
            return intent
        }
    }
}
