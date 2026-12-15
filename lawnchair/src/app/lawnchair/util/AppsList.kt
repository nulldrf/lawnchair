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

package app.lawnchair.util

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Handler
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.lawnchair.data.webapp.WebAppInfo
import app.lawnchair.data.webapp.WebAppRepository
import app.lawnchair.icons.ShortcutCustomizationHelper
import com.android.launcher3.AppFilter
import com.android.launcher3.LauncherAppState
import com.android.launcher3.Utilities
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import java.util.Comparator.comparing
import java.util.Locale

@Composable
fun appsState(
    filter: AppFilter = AppFilter(LocalContext.current),
    comparator: Comparator<App> = appComparator,
): State<List<App>> {
    val context = LocalContext.current
    val appsState = remember { mutableStateOf(emptyList<App>()) }
    DisposableEffect(Unit) {
        Utilities.postAsyncCallback(Handler(MODEL_EXECUTOR.looper)) {
            val launcherApps = context.getSystemService(LauncherApps::class.java)

            if (launcherApps != null) {
                val appItems = UserCache.INSTANCE.get(context).userProfiles.asSequence()
                    .flatMap {
                        try {
                            launcherApps.getActivityList(null, it)
                        } catch (e: SecurityException) {
                            // Lawnchair-Note: Android 17 QPR2 Beta 3 crash when accessing activity list with null pkgName for non-Main user
                            // Ref: https://issuetracker.google.com/issues/547643926
                            Log.e("LC-AppsList", "Failed to get activity list for user $it", e)
                            emptyList()
                        }
                    }
                    .filter { filter.shouldShowApp(it.componentName) }
                    .map { App(context, it) }

                val iconCache = LauncherAppState.getInstance(context).iconCache
                val webAppItems = WebAppRepository.INSTANCE.get(context)
                    .getAllEntitiesWithUsers()
                    .asSequence()
                    .map { (entity, user) ->
                        WebAppInfo(entity, user).also { webApp ->
                            ShortcutCustomizationHelper.applyWebAppTitleAndIcon(
                                context,
                                iconCache,
                                webApp,
                            )
                        }
                    }
                    .map { App(it) }

                appsState.value = (appItems + webAppItems)
                    .sortedWith(comparator)
                    .toList()
            }
        }
        onDispose { }
    }
    return appsState
}

class App {

    private val activityInfo: LauncherActivityInfo?
    private val webAppInfo: WebAppInfo?
    val label: String
    val icon: Bitmap
    val key: ComponentKey

    constructor(context: Context, info: LauncherActivityInfo) {
        this.activityInfo = info
        this.webAppInfo = null
        this.label = info.label.toString()
        this.key = ComponentKey(info.componentName, info.user)
        val appInfo = AppInfo(context, info, info.user)
        LauncherAppState.getInstance(context).iconCache.getTitleAndIcon(appInfo, DEFAULT_LOOKUP_FLAG)
        this.icon = appInfo.bitmap.icon
    }

    constructor(webApp: WebAppInfo) {
        this.activityInfo = null
        this.webAppInfo = webApp
        this.label = webApp.title?.toString()?.takeIf { it.isNotBlank() } ?: webApp.defaultLabel
        this.key = webApp.toComponentKey()
        this.icon = webApp.bitmap.icon
    }

    fun toAppInfo(context: Context): AppInfo {
        webAppInfo?.let { return it.clone() }
        val info = checkNotNull(activityInfo)
        return AppInfo(context, info, info.user)
    }
}

val appComparator: Comparator<App> = comparing { it.label.lowercase(Locale.getDefault()) }
