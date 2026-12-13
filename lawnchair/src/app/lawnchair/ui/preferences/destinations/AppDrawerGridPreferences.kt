package app.lawnchair.ui.preferences.destinations

import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lawnchair.preferences.asPreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.qsb.LawnQsbLayout.Companion.getLensIntent
import app.lawnchair.qsb.LawnQsbLayout.Companion.getSearchProvider
import app.lawnchair.qsb.LawnQsbLayout.Companion.getVoiceIntent
import app.lawnchair.qsb.providers.Google
import app.lawnchair.qsb.providers.PixelSearch
import app.lawnchair.search.algorithms.LawnchairSearchAlgorithm
import app.lawnchair.theme.UiColorMode
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.DummyLauncherBox
import app.lawnchair.ui.preferences.components.WallpaperPreview
import app.lawnchair.ui.preferences.components.WithWallpaper
import app.lawnchair.ui.preferences.components.colorpreference.ColorPreference
import app.lawnchair.ui.preferences.components.controls.SliderPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.wallpaperSupportsDarkText
import app.lawnchair.ui.theme.isSelectedThemeDark
import com.android.launcher3.AppFilter
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.R
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.util.Themes
import java.util.Locale
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

private const val MIN_DRAWER_GRID_SIZE = 3
private const val MAX_DRAWER_GRID_SIZE = 10
private const val INITIAL_PREVIEW_BATCH_SIZE = 30

private data class PreviewDrawerApp(
    val label: String,
    val icon: ImageBitmap,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppDrawerGridPreferences(
    modifier: Modifier = Modifier,
) {
    val isExpandedScreen = LocalIsExpandedScreen.current
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT

    PreferenceLayout(
        label = stringResource(id = R.string.app_drawer_grid),
        modifier = modifier,
        isExpandedScreen = true,
    ) {
        val prefs = preferenceManager2()
        val columnsAdapter = prefs.drawerColumns.getAdapter()
        val columnsUnfoldedAdapter = prefs.drawerColumnsUnfolded.getAdapter()
        val rowsAdapter = prefs.drawerRows.getAdapter()
        val searchBarAtBottom = prefs.appDrawerSearchBarAtBottom.getAdapter().state.value
        val hideSearchBar = prefs.hideAppDrawerSearchBar.getAdapter().state.value
        val showLabels = prefs.showIconLabelsInDrawer.getAdapter().state.value
        val cellHeightFactor = prefs.drawerCellHeightFactor.getAdapter().state.value
        val horizontalPaddingFactor = prefs.drawerLeftRightMarginFactor.getAdapter().state.value
        val topPaddingFactor = prefs.drawerPaddingTopFactor.getAdapter().state.value
        val drawerBlurEnabled by prefs.drawerBlurBackground.asState()
        val drawerBgColor by prefs.appDrawerBackgroundColor.asState()
        val drawerOpacity by prefs.drawerOpacity.asState()
        val drawerTextColor by prefs.drawerIconTextColor.asState()
        val hiddenApps by prefs.hiddenApps.asState()
        val isFoldable = InvariantDeviceProfile.deviceType == InvariantDeviceProfile.TYPE_MULTI_DISPLAY

        val originalColumns = remember {
            columnsAdapter.state.value.coerceIn(MIN_DRAWER_GRID_SIZE, MAX_DRAWER_GRID_SIZE)
        }
        val originalRows = remember {
            rowsAdapter.state.value.coerceIn(MIN_DRAWER_GRID_SIZE, MAX_DRAWER_GRID_SIZE)
        }
        val originalColumnsUnfolded = remember {
            columnsUnfoldedAdapter.state.value
                .coerceIn(originalColumns, MAX_DRAWER_GRID_SIZE)
        }

        val columns = rememberSaveable { mutableIntStateOf(originalColumns) }
        val rows = rememberSaveable { mutableIntStateOf(originalRows) }
        val columnsUnfolded = rememberSaveable {
            mutableIntStateOf(originalColumnsUnfolded.coerceAtLeast(originalColumns))
        }

        val neededAppCount = (columns.intValue * rows.intValue).coerceIn(1, MAX_DRAWER_GRID_SIZE * MAX_DRAWER_GRID_SIZE)
        val previewApps = rememberPreviewDrawerApps(
            neededCount = neededAppCount,
            hiddenApps = hiddenApps,
        )

        LaunchedEffect(columns.intValue) {
            if (columnsUnfolded.intValue < columns.intValue) {
                columnsUnfolded.intValue = columns.intValue
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            AppDrawerGridMockup(
                isPortrait = isPortrait,
                columns = columns.intValue,
                rows = rows.intValue,
                searchBarAtBottom = searchBarAtBottom,
                hideSearchBar = hideSearchBar,
                showLabels = showLabels,
                cellHeightFactor = cellHeightFactor,
                horizontalPaddingFactor = horizontalPaddingFactor,
                topPaddingFactor = topPaddingFactor,
                drawerBlurEnabled = drawerBlurEnabled,
                drawerBgColor = drawerBgColor,
                drawerOpacity = drawerOpacity,
                drawerTextColor = drawerTextColor,
                previewApps = previewApps,
            )

            if (isFoldable) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = if (isExpandedScreen) Int.MAX_VALUE else 1,
                ) {
                    PreferenceGroup(heading = stringResource(id = R.string.when_folded_label)) {
                        SliderPreference(
                            label = stringResource(id = R.string.columns),
                            adapter = columns.asPreferenceAdapter(),
                            step = 1,
                            valueRange = MIN_DRAWER_GRID_SIZE..MAX_DRAWER_GRID_SIZE,
                            liveUpdate = true,
                        )
                        SliderPreference(
                            label = stringResource(id = R.string.rows),
                            adapter = rows.asPreferenceAdapter(),
                            step = 1,
                            valueRange = MIN_DRAWER_GRID_SIZE..MAX_DRAWER_GRID_SIZE,
                            liveUpdate = true,
                        )
                    }

                    PreferenceGroup(
                        heading = stringResource(id = R.string.when_unfolded_label),
                    ) {
                        SliderPreference(
                            label = stringResource(id = R.string.columns),
                            adapter = columnsUnfolded.asPreferenceAdapter(),
                            step = 1,
                            valueRange = columns.intValue..MAX_DRAWER_GRID_SIZE,
                            liveUpdate = true,
                        )
                        DrawerExpandedGridSummary(
                            columns = columnsUnfolded.intValue,
                            rows = rows.intValue,
                        )
                    }
                }
            } else {
                PreferenceGroup {
                    SliderPreference(
                        label = stringResource(id = R.string.columns),
                        adapter = columns.asPreferenceAdapter(),
                        step = 1,
                        valueRange = MIN_DRAWER_GRID_SIZE..MAX_DRAWER_GRID_SIZE,
                        liveUpdate = true,
                    )
                    SliderPreference(
                        label = stringResource(id = R.string.rows),
                        adapter = rows.asPreferenceAdapter(),
                        step = 1,
                        valueRange = MIN_DRAWER_GRID_SIZE..MAX_DRAWER_GRID_SIZE,
                        liveUpdate = true,
                    )
                }
            }

            PreferenceGroup(heading = stringResource(id = R.string.style)) {
                ColorPreference(preference = prefs.appDrawerBackgroundColor)
                SliderPreference(
                    label = stringResource(id = R.string.background_opacity),
                    adapter = prefs.drawerOpacity.getAdapter(),
                    step = 0.1f,
                    valueRange = 0f..1f,
                    showAsPercentage = true,
                    liveUpdate = true,
                )
            }

            val navController = LocalNavController.current
            val context = LocalContext.current
            val applyOverrides = {
                prefs.batchEdit {
                    this[prefs.drawerColumns.key] = columns.intValue
                    this[prefs.drawerRows.key] = rows.intValue
                    if (isFoldable) {
                        this[prefs.drawerColumnsUnfolded.key] = columnsUnfolded.intValue
                    }
                }
                LauncherAppState.getIDP(context).onPreferencesChanged(context)
                navController.popBackStack()
            }

            val isChanged = columns.intValue != originalColumns ||
                rows.intValue != originalRows ||
                (isFoldable && columnsUnfolded.intValue != originalColumnsUnfolded)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Button(
                    onClick = { applyOverrides() },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(),
                    enabled = isChanged,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(id = R.string.action_apply))
                }
            }
        }
    }
}

/**
 * Loads only the visible [neededCount] app icons for the grid preview (instead of decoding all
 * installed apps), emitting the first batch immediately so icons appear almost instantaneously.
 */
@Composable
private fun rememberPreviewDrawerApps(
    neededCount: Int,
    hiddenApps: Set<String>,
): List<PreviewDrawerApp> {
    val context = LocalContext.current
    val apps by produceState<List<PreviewDrawerApp>>(
        initialValue = emptyList(),
        neededCount,
        hiddenApps,
    ) {
        if (value.size >= neededCount) return@produceState
        withContext(MODEL_EXECUTOR.asCoroutineDispatcher()) {
            val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return@withContext
            val filter = AppFilter(context)
            val iconCache = LauncherAppState.getInstance(context).iconCache
            val user = Process.myUserHandle()
            val sortedActivities = try {
                launcherApps.getActivityList(null, user)
            } catch (_: SecurityException) {
                emptyList()
            }
                .filter { info ->
                    filter.shouldShowApp(info.componentName) &&
                        !hiddenApps.contains(ComponentKey(info.componentName, info.user).toString())
                }
                .sortedBy { it.label.toString().lowercase(Locale.getDefault()) }
                .take(neededCount)

            val loaded = ArrayList<PreviewDrawerApp>(sortedActivities.size)
            val firstBatchEnd = minOf(INITIAL_PREVIEW_BATCH_SIZE, sortedActivities.size)
            for (i in 0 until firstBatchEnd) {
                val info = sortedActivities[i]
                val appInfo = AppInfo(context, info, info.user)
                iconCache.getTitleAndIcon(appInfo, DEFAULT_LOOKUP_FLAG)
                loaded.add(
                    PreviewDrawerApp(
                        label = info.label.toString(),
                        icon = appInfo.bitmap.icon.asImageBitmap(),
                    ),
                )
            }
            value = ArrayList(loaded)

            if (firstBatchEnd < sortedActivities.size) {
                for (i in firstBatchEnd until sortedActivities.size) {
                    val info = sortedActivities[i]
                    val appInfo = AppInfo(context, info, info.user)
                    iconCache.getTitleAndIcon(appInfo, DEFAULT_LOOKUP_FLAG)
                    loaded.add(
                        PreviewDrawerApp(
                            label = info.label.toString(),
                            icon = appInfo.bitmap.icon.asImageBitmap(),
                        ),
                    )
                }
                value = ArrayList(loaded)
            }
        }
    }
    return apps
}

@Composable
private fun AppDrawerGridMockup(
    isPortrait: Boolean,
    columns: Int,
    rows: Int,
    searchBarAtBottom: Boolean,
    hideSearchBar: Boolean,
    showLabels: Boolean,
    cellHeightFactor: Float,
    horizontalPaddingFactor: Float,
    topPaddingFactor: Float,
    drawerBlurEnabled: Boolean,
    drawerBgColor: ColorOption,
    drawerOpacity: Float,
    drawerTextColor: ColorOption,
    previewApps: List<PreviewDrawerApp>,
) {
    val context = LocalContext.current
    val isDark = isSelectedThemeDark
    val uiColorMode = if (isDark) UiColorMode.Dark else UiColorMode.Light
    val colorScheme = MaterialTheme.colorScheme
    val primary = colorScheme.primary
    val phoneShape = RoundedCornerShape(28.dp)
    val sheetShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    val borderColor = primary.copy(alpha = 0.25f)
    val widthFraction = if (isPortrait) 0.65f else 0.45f
    val supportsDarkTextOnWallpaper = wallpaperSupportsDarkText()
    val drawerScrimColor = remember(context, colorScheme, uiColorMode, drawerBlurEnabled, drawerBgColor, drawerOpacity) {
        val defaultColor = ColorTokens.AllAppsScrimColor.resolveColor(context, uiColorMode)
        val entry = drawerBgColor.colorPreferenceEntry
        val customColor = if (isDark) entry.darkColor.invoke(context) else entry.lightColor.invoke(context)
        val baseColor = if (customColor != 0) customColor else defaultColor
        val effectiveAlpha = if (drawerBlurEnabled && drawerOpacity > 0.72f) {
            0.72f
        } else {
            drawerOpacity
        }.coerceIn(0f, 1f)
        Color(baseColor).copy(alpha = effectiveAlpha)
    }
    val labelColor = remember(context, colorScheme, isDark, drawerScrimColor, drawerTextColor, supportsDarkTextOnWallpaper) {
        val entry = drawerTextColor.colorPreferenceEntry
        val explicitTextInt = if (isDark) entry.darkColor.invoke(context) else entry.lightColor.invoke(context)
        when {
            explicitTextInt != 0 -> Color(explicitTextInt)
            drawerScrimColor.alpha <= 0.3f -> if (supportsDarkTextOnWallpaper) Color(0xFF1C1B1F) else Color.White
            drawerScrimColor.luminance() > 0.5f -> Color(0xFF1C1B1F)
            else -> Color.White
        }
    }
    val labelShadow = if (drawerScrimColor.alpha < 0.75f) {
        Shadow(
            color = if (labelColor.luminance() > 0.5f) {
                Color.Black.copy(alpha = 0.55f)
            } else {
                Color.White.copy(alpha = 0.55f)
            },
            offset = Offset(0f, 1f),
            blurRadius = 3f,
        )
    } else {
        null
    }
    val scrollHandleAccentColor = remember(context, colorScheme, uiColorMode) {
        Color(Themes.getColorAccent(context))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = if (isPortrait) 16.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(widthFraction),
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
                    // Slight top inset lets the user's wallpaper peek above the drawer sheet
                    // just like the real handheld All Apps bottom sheet.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 12.dp)
                            .clip(sheetShape)
                            .background(drawerScrimColor),
                    ) {
                        val sidePadding = (8f + horizontalPaddingFactor.coerceIn(0f, 1.5f) * 14f).dp
                        val topInset = (6f + (topPaddingFactor.coerceIn(1f, 2f) - 1f) * 14f).dp
                        val effectiveHeightFraction = cellHeightFactor.coerceIn(0.3f, 1f)

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = sidePadding,
                                    end = sidePadding,
                                    top = topInset,
                                    bottom = 10.dp,
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(24.dp)
                                    .height(3.dp)
                                    .background(
                                        labelColor.copy(alpha = 0.35f),
                                        CircleShape,
                                    ),
                            )
                            Spacer(modifier = Modifier.height(6.dp))

                            if (!hideSearchBar && !searchBarAtBottom) {
                                PreviewAppDrawerSearchBar(
                                    uiColorMode = uiColorMode,
                                    drawerBlurEnabled = drawerBlurEnabled,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                val slotW = maxWidth / columns
                                val maxSlotH = maxHeight / rows
                                val slotH = maxSlotH * effectiveHeightFraction
                                val useSideLabel = !isPortrait && showLabels
                                val labelReserve = if (!useSideLabel && showLabels && slotH > 20.dp) 9.dp else 0.dp
                                val iconSize = if (useSideLabel) {
                                    minOf(slotW * 0.40f, slotH * 0.72f).coerceIn(8.dp, 24.dp)
                                } else {
                                    minOf(
                                        slotW * 0.66f,
                                        (slotH - labelReserve) * 0.78f,
                                    ).coerceIn(8.dp, 26.dp)
                                }
                                val labelFontSize = (iconSize.value * 0.28f).coerceIn(5.5f, 7.5f).sp
                                val iconCorner = (iconSize * 0.3f).coerceIn(2.dp, 8.dp)

                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Top,
                                ) {
                                    repeat(rows) { rowIndex ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(slotH),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            repeat(columns) { colIndex ->
                                                val app = previewApps.getOrNull(rowIndex * columns + colIndex)
                                                if (useSideLabel) {
                                                    Row(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .padding(horizontal = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.Start,
                                                    ) {
                                                        PreviewAppIcon(
                                                            app = app,
                                                            iconSize = iconSize,
                                                            fallbackColor = primary.copy(alpha = 0.25f),
                                                            fallbackCorner = iconCorner,
                                                        )
                                                        if (app != null) {
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text(
                                                                text = app.label,
                                                                color = labelColor.copy(alpha = 0.95f),
                                                                style = TextStyle(shadow = labelShadow),
                                                                fontSize = labelFontSize,
                                                                lineHeight = (labelFontSize.value + 1.5f).sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f),
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .padding(horizontal = 1.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.Center,
                                                    ) {
                                                        PreviewAppIcon(
                                                            app = app,
                                                            iconSize = iconSize,
                                                            fallbackColor = primary.copy(alpha = 0.25f),
                                                            fallbackCorner = iconCorner,
                                                        )
                                                        if (labelReserve > 0.dp && app != null) {
                                                            Spacer(modifier = Modifier.height(1.5.dp))
                                                            Text(
                                                                text = app.label,
                                                                color = labelColor.copy(alpha = 0.95f),
                                                                style = TextStyle(shadow = labelShadow),
                                                                fontSize = labelFontSize,
                                                                lineHeight = (labelFontSize.value + 1.5f).sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                textAlign = TextAlign.Center,
                                                                modifier = Modifier.fillMaxWidth(),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            PreviewPageIndicatorDots(primary = scrollHandleAccentColor)

                            if (!hideSearchBar && searchBarAtBottom) {
                                Spacer(modifier = Modifier.height(8.dp))
                                PreviewAppDrawerSearchBar(
                                    uiColorMode = uiColorMode,
                                    drawerBlurEnabled = drawerBlurEnabled,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewAppIcon(
    app: PreviewDrawerApp?,
    iconSize: Dp,
    fallbackColor: Color,
    fallbackCorner: Dp,
) {
    if (app != null) {
        Image(
            bitmap = app.icon,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(iconSize),
        )
    } else {
        Box(
            modifier = Modifier
                .size(iconSize)
                .background(fallbackColor, RoundedCornerShape(fallbackCorner)),
        )
    }
}

/**
 * Miniature representation of Lawnchair's real App Drawer search bar (`AllAppsSearchInput`),
 * matching its pill background token, search/provider icon, hint text, and voice/lens icons.
 */
@Composable
private fun PreviewAppDrawerSearchBar(
    uiColorMode: UiColorMode,
    drawerBlurEnabled: Boolean,
) {
    val context = LocalContext.current
    val prefs = preferenceManager2()
    val searchProviderPref by prefs.hotseatQsbProvider.asState()
    val themedQsb by prefs.themedHotseatQsb.asState()
    val matchHotseatStyle by prefs.matchHotseatQsbStyle.asState()
    val searchAlgorithm by prefs.searchAlgorithm.asState()

    val searchProvider = remember(searchProviderPref, context) {
        getSearchProvider(context, searchProviderPref)
    }
    val supportsLens = searchProvider == Google || searchProvider == PixelSearch
    val hasVoice = remember(searchProvider, context) { getVoiceIntent(searchProvider, context) != null }
    val hasLens = remember(supportsLens, context) { supportsLens && getLensIntent(context) != null }

    val colorScheme = MaterialTheme.colorScheme
    val pillBgColor = remember(context, colorScheme, uiColorMode, drawerBlurEnabled) {
        val token = if (drawerBlurEnabled) {
            ColorTokens.SearchboxHighlightBlur
        } else {
            ColorTokens.SearchboxHighlight
        }
        Color(token.resolveColor(context, uiColorMode))
    }
    val hintRes = if (searchAlgorithm != LawnchairSearchAlgorithm.APP_SEARCH) {
        R.string.all_apps_device_search_hint
    } else {
        R.string.all_apps_search_bar_hint
    }
    val iconTint = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(CircleShape)
            .background(pillBgColor)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (matchHotseatStyle) {
            val iconRes = if (themedQsb) searchProvider.themedIcon else searchProvider.icon
            PreviewQsbDrawableIcon(
                resId = iconRes,
                tint = if (themedQsb) MaterialTheme.colorScheme.primary else null,
                size = 11.dp,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(11.dp),
            )
        }

        Text(
            text = stringResource(id = hintRes),
            color = iconTint.copy(alpha = 0.78f),
            fontSize = 7.5.sp,
            lineHeight = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (matchHotseatStyle && hasVoice) {
            val micRes = if (themedQsb) R.drawable.ic_mic_flat else R.drawable.ic_mic_color
            PreviewQsbDrawableIcon(
                resId = micRes,
                tint = if (themedQsb) MaterialTheme.colorScheme.primary else null,
                size = 10.dp,
            )
        }
        if (matchHotseatStyle && hasLens) {
            PreviewQsbDrawableIcon(
                resId = R.drawable.ic_lens_color,
                tint = if (themedQsb) MaterialTheme.colorScheme.primary else null,
                size = 10.dp,
            )
        }
    }
}

@Composable
private fun PreviewQsbDrawableIcon(
    resId: Int,
    tint: Color?,
    size: Dp,
) {
    val context = LocalContext.current
    val drawable = remember(context, resId) {
        androidx.appcompat.content.res.AppCompatResources.getDrawable(context, resId)
    }
    if (drawable != null) {
        Image(
            painter = com.google.accompanist.drawablepainter.rememberDrawablePainter(drawable),
            contentDescription = null,
            colorFilter = tint?.let { ColorFilter.tint(it) },
            modifier = Modifier.size(size),
        )
    }
}

@Composable
private fun PreviewPageIndicatorDots(primary: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(4.dp)
                .background(primary, RoundedCornerShape(2.dp)),
        )
        repeat(2) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .background(primary.copy(alpha = 0.45f), CircleShape),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DrawerExpandedGridSummary(
    columns: Int,
    rows: Int,
    modifier: Modifier = Modifier,
) {
    PreferenceTemplate(
        title = {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.grid),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
                ) {
                    Text(
                        text = stringResource(id = R.string.x_by_y, columns, rows),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        modifier = modifier,
        enabled = false,
    )
}
