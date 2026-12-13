/*
 * Copyright 2022, Lawnchair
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

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.annotation.Keep
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lawnchair.icons.shape.IconShape
import app.lawnchair.icons.shape.IconShapeManager
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalNavController
import app.lawnchair.ui.preferences.components.DummyLauncherBox
import app.lawnchair.ui.preferences.components.DummyLauncherLayout
import app.lawnchair.ui.preferences.components.WallpaperPreview
import app.lawnchair.ui.preferences.components.WithWallpaper
import app.lawnchair.ui.preferences.components.controls.ExpressivePlainTooltip
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.rememberInsetAwareTooltipPositionProvider
import app.lawnchair.ui.preferences.components.invariantDeviceProfile
import app.lawnchair.ui.preferences.components.layout.ConnectedButtonGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.navigation.GeneralCustomIconShapeCreator
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken
import kotlinx.coroutines.launch

@Keep
enum class ShapeRoute {
    APP_SHAPE,
    FOLDER_SHAPE,
}

private fun expressiveIconShapeEntries(): List<ListPreferenceEntry<IconShape>> = listOf(
    ListPreferenceEntry(IconShape.FourSidedCookie) { stringResource(id = R.string.icon_shape_four_sided_cookie) },
    ListPreferenceEntry(IconShape.SixSidedCookie) { stringResource(id = R.string.icon_shape_six_sided_cookie) },
    ListPreferenceEntry(IconShape.SevenSidedCookie) { stringResource(id = R.string.icon_shape_seven_sided_cookie) },
    ListPreferenceEntry(IconShape.NineSidedCookie) { stringResource(id = R.string.icon_shape_nine_sided_cookie) },
    ListPreferenceEntry(IconShape.TwelveSidedCookie) { stringResource(id = R.string.icon_shape_twelve_sided_cookie) },
    ListPreferenceEntry(IconShape.FourLeafClover) { stringResource(id = R.string.icon_shape_four_leaf_clover) },
    ListPreferenceEntry(IconShape.EightLeafClover) { stringResource(id = R.string.icon_shape_eight_leaf_clover) },
    ListPreferenceEntry(IconShape.ComplexClover) { stringResource(id = R.string.icon_shape_complex_clover) },
    ListPreferenceEntry(IconShape.Sunny) { stringResource(id = R.string.icon_shape_sunny) },
    ListPreferenceEntry(IconShape.VerySunny) { stringResource(id = R.string.icon_shape_very_sunny) },
    ListPreferenceEntry(IconShape.SoftBurst) { stringResource(id = R.string.icon_shape_soft_burst) },
    ListPreferenceEntry(IconShape.Burst) { stringResource(id = R.string.icon_shape_burst) },
    ListPreferenceEntry(IconShape.SoftBoom) { stringResource(id = R.string.icon_shape_soft_boom) },
    ListPreferenceEntry(IconShape.Puffy) { stringResource(id = R.string.icon_shape_puffy) },
    ListPreferenceEntry(IconShape.PuffyDiamond) { stringResource(id = R.string.icon_shape_puffy_diamond) },
    ListPreferenceEntry(IconShape.Arch) { stringResource(id = R.string.icon_shape_arch) },
    ListPreferenceEntry(IconShape.Pentagon) { stringResource(id = R.string.icon_shape_pentagon) },
    ListPreferenceEntry(IconShape.Gem) { stringResource(id = R.string.icon_shape_gem) },
    ListPreferenceEntry(IconShape.Slanted) { stringResource(id = R.string.icon_shape_slanted) },
    ListPreferenceEntry(IconShape.Ghostish) { stringResource(id = R.string.icon_shape_ghostish) },
    ListPreferenceEntry(IconShape.Bun) { stringResource(id = R.string.icon_shape_bun) },
    ListPreferenceEntry(IconShape.PixelCircle) { stringResource(id = R.string.icon_shape_pixel_circle) },
    ListPreferenceEntry(IconShape.Flower) { stringResource(id = R.string.icon_shape_flower) },
    ListPreferenceEntry(IconShape.Heart) { stringResource(id = R.string.icon_shape_heart) },
)

private fun classicIconShapeEntries(context: Context): List<ListPreferenceEntry<IconShape>> {
    val systemShape = IconShapeManager.getSystemIconShape(context)
    return listOf(
        ListPreferenceEntry(systemShape) { stringResource(id = R.string.icon_shape_system) },
        ListPreferenceEntry(IconShape.Circle) { stringResource(id = R.string.icon_shape_circle) },
        ListPreferenceEntry(IconShape.Squircle) { stringResource(id = R.string.icon_shape_squircle) },
        ListPreferenceEntry(IconShape.RoundedSquare) { stringResource(id = R.string.icon_shape_rounded_square) },
        ListPreferenceEntry(IconShape.Cupertino) { stringResource(id = R.string.icon_shape_cupertino) },
        ListPreferenceEntry(IconShape.Sammy) { stringResource(id = R.string.icon_shape_sammy) },
        ListPreferenceEntry(IconShape.Square) { stringResource(id = R.string.icon_shape_square) },
        ListPreferenceEntry(IconShape.SharpSquare) { stringResource(id = R.string.icon_shape_sharp_square) },
        ListPreferenceEntry(IconShape.Teardrop) { stringResource(id = R.string.icon_shape_teardrop) },
        ListPreferenceEntry(IconShape.Cylinder) { stringResource(id = R.string.icon_shape_cylinder) },
        ListPreferenceEntry(IconShape.Diamond) { stringResource(id = R.string.icon_shape_diamond) },
        ListPreferenceEntry(IconShape.Egg) { stringResource(id = R.string.icon_shape_egg) },
        ListPreferenceEntry(IconShape.Hexagon) { stringResource(id = R.string.icon_shape_hexagon) },
        ListPreferenceEntry(IconShape.Octagon) { stringResource(id = R.string.icon_shape_octagon) },
        ListPreferenceEntry(IconShape.RoundedHexagon) { stringResource(id = R.string.icon_shape_roundedhexagon) },
        ListPreferenceEntry(IconShape.Cloudy) { stringResource(id = R.string.icon_shape_cloudy) },
        ListPreferenceEntry(IconShape.Leaf) { stringResource(id = R.string.icon_shape_leaf) },
        ListPreferenceEntry(IconShape.Meow) { stringResource(id = R.string.icon_shape_meow) },
        ListPreferenceEntry(IconShape.Pebble) { stringResource(id = R.string.icon_shape_pebble) },
        ListPreferenceEntry(IconShape.Stretched) { stringResource(id = R.string.icon_shape_stretched) },
        ListPreferenceEntry(IconShape.Vessel) { stringResource(id = R.string.icon_shape_vessel) },
    )
}

fun iconShapeEntries(context: Context): List<ListPreferenceEntry<IconShape>> = classicIconShapeEntries(context) + expressiveIconShapeEntries()

// ---------------------------------------------------------------------------
// Top-level entry point
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapePreference(
    modifier: Modifier = Modifier,
    currentTab: ShapeRoute = ShapeRoute.APP_SHAPE,
) {
    // Folder shape customisation is now stable — always show both tabs.
    TwoTabShapePreference(
        modifier = modifier,
        currentTab = currentTab,
    )
}

// ---------------------------------------------------------------------------
// Two-tab variant (app shape + folder shape)
// Inlined instead of using TwoTabPreferenceLayout so the mockup can sit
// above the tab row and react to whichever tab is active.
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TwoTabShapePreference(
    modifier: Modifier = Modifier,
    currentTab: ShapeRoute = ShapeRoute.APP_SHAPE,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    val prefs2 = preferenceManager2()
    val expressiveEntries = remember { expressiveIconShapeEntries() }
    val classicEntries = remember(context) { classicIconShapeEntries(context) }
    val iconShapeAdapter = prefs2.iconShape.getAdapter()
    val folderShapeAdapter = prefs2.folderShape.getAdapter()
    val customIconShape = prefs2.customIconShape.asState()
    val customFolderShape = prefs2.customFolderShape.asState()

    val pagerState = rememberPagerState(
        initialPage = currentTab.ordinal,
        pageCount = { 2 },
    )
    val scope = rememberCoroutineScope()

    // The active adapter drives the mockup — switches when the user swipes tabs.
    val activeAdapter = if (pagerState.currentPage == 0) iconShapeAdapter else folderShapeAdapter

    PreferenceLayout(
        label = stringResource(id = R.string.icon_shape_label),
        modifier = modifier,
        backArrowVisible = !LocalIsExpandedScreen.current,
        isExpandedScreen = true,
    ) {
        // ── Mockup ───────────────────────────────────────────────────────────
        ShapeMockup(shapeAdapter = activeAdapter)

        Spacer(modifier = Modifier.height(12.dp))

        // ── Tab row ──────────────────────────────────────────────────────────
        ShapeTabRow(
            selectedPage = pagerState.targetPage,
            onSelectPage = { scope.launch { pagerState.animateScrollToPage(it) } },
        )

        Spacer(modifier = Modifier.height(12.dp))

        // ── Pager ────────────────────────────────────────────────────────────
        HorizontalPager(
            state = pagerState,
            verticalAlignment = Alignment.Top,
        ) { page ->
            Column {
                when (page) {
                    0 -> ShapeGridContent(
                        expressiveEntries = expressiveEntries,
                        classicEntries = classicEntries,
                        shapeAdapter = iconShapeAdapter,
                        customIconShape = customIconShape.value,
                        currentTab = ShapeRoute.APP_SHAPE,
                        msdlPlayer = msdlPlayer,
                    )

                    1 -> ShapeGridContent(
                        expressiveEntries = expressiveEntries,
                        classicEntries = classicEntries,
                        shapeAdapter = folderShapeAdapter,
                        customIconShape = customFolderShape.value,
                        currentTab = ShapeRoute.FOLDER_SHAPE,
                        msdlPlayer = msdlPlayer,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Phone-frame mockup
// ---------------------------------------------------------------------------

/**
 * Live phone-frame preview that re-renders whenever [shapeAdapter] changes,
 * using the same gap-free pattern established in IconPackPreferences:
 * width-only constraint + DummyLauncherBox internal aspectRatio owns the height.
 */
@Composable
private fun ShapeMockup(
    shapeAdapter: PreferenceAdapter<IconShape>,
) {
    val primary = MaterialTheme.colorScheme.primary
    val phoneShape = RoundedCornerShape(28.dp)
    val borderColor = primary.copy(alpha = 0.25f)
    val isLandscape = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE
    val widthFraction = if (isLandscape) 0.45f else 0.65f
    val idp = invariantDeviceProfile()

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(modifier = Modifier.fillMaxWidth(widthFraction)) {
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
                    // key() forces DummyLauncherLayout to recompose when the
                    // shape changes so the live preview updates immediately.
                    key(shapeAdapter.state.value) {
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

// ---------------------------------------------------------------------------
// Tab row (Material 3 Expressive connected button group)
// ---------------------------------------------------------------------------

@Composable
private fun ShapeTabRow(
    selectedPage: Int,
    onSelectPage: (Int) -> Unit,
) {
    ConnectedButtonGroup(
        options = listOf(
            stringResource(id = R.string.app_icon_shape_label),
            stringResource(id = R.string.folder_shape_label),
        ),
        selectedIndex = selectedPage,
        onSelect = onSelectPage,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

// ---------------------------------------------------------------------------
// Categorized M3E shape grid content
// ---------------------------------------------------------------------------

@Composable
private fun ShapeGridContent(
    expressiveEntries: List<ListPreferenceEntry<IconShape>>,
    classicEntries: List<ListPreferenceEntry<IconShape>>,
    shapeAdapter: PreferenceAdapter<IconShape>,
    customIconShape: IconShape?,
    currentTab: ShapeRoute,
    msdlPlayer: MSDLPlayerWrapper,
) {
    val selectedShape = shapeAdapter.state.value

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShapeCategorySection(
            heading = stringResource(id = R.string.icon_shape_category_expressive),
            entries = expressiveEntries,
            selectedShape = selectedShape,
            onSelect = { shape ->
                msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                shapeAdapter.onChange(shape)
            },
        )

        ShapeCategorySection(
            heading = stringResource(id = R.string.icon_shape_category_classic),
            entries = classicEntries,
            selectedShape = selectedShape,
            onSelect = { shape ->
                msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                shapeAdapter.onChange(shape)
            },
        )

        // Custom shape section
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(id = R.string.custom),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            if (customIconShape != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            ShapeTile(
                                iconShape = customIconShape,
                                label = stringResource(id = R.string.custom),
                                selected = IconShape.isCustomShape(selectedShape),
                                onClick = {
                                    msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                                    shapeAdapter.onChange(customIconShape)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        repeat(3) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            ModifyCustomIconShapePreference(
                customIconShape = customIconShape,
                currentTab = currentTab,
                msdlPlayer = msdlPlayer,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ShapeCategorySection(
    heading: String,
    entries: List<ListPreferenceEntry<IconShape>>,
    selectedShape: IconShape,
    onSelect: (IconShape) -> Unit,
) {
    val rows = remember(entries) { entries.chunked(4) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rows.forEach { rowEntries ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowEntries.forEach { entry ->
                            Box(modifier = Modifier.weight(1f)) {
                                ShapeTile(
                                    iconShape = entry.value,
                                    label = entry.label(),
                                    selected = entry.value == selectedShape,
                                    onClick = { onSelect(entry.value) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        repeat(4 - rowEntries.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Individual M3E shape tile
// ---------------------------------------------------------------------------

/**
 * M3E shape tile with morphing rounded highlight, preview canvas, and label.
 * Internal padding keeps both the shape canvas and the label comfortably inset
 * so the rounded selection highlight never clips the shape or text beneath it.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
private fun ShapeTile(
    iconShape: IconShape,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tooltipState = rememberTooltipState()
    val scope = rememberCoroutineScope()

    val tileCorner by animateDpAsState(
        targetValue = if (selected) 18.dp else 12.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shapeTileCorner",
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "shapeTileContainer",
    )
    val shapeScale by animateFloatAsState(
        targetValue = if (selected) 1.05f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shapeTileScale",
    )
    val fillColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "shapeTileFill",
    )
    val labelColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val tileShape = RoundedCornerShape(tileCorner)

    TooltipBox(
        positionProvider = rememberInsetAwareTooltipPositionProvider(
            preferredPosition = TooltipAnchorPosition.Above,
        ),
        tooltip = {
            ExpressivePlainTooltip(text = label)
        },
        state = tooltipState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(tileShape)
                .background(containerColor)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { scope.launch { tooltipState.show() } },
                )
                .semantics {
                    role = Role.RadioButton
                    this.selected = selected
                }
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconShapePreview(
                iconShape = iconShape,
                strokeColor = MaterialTheme.colorScheme.primary,
                fillColor = fillColor,
                strokeWidth = if (selected) 2.dp else 1.5.dp,
                modifier = Modifier
                    .size(38.dp)
                    .scale(shapeScale),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Create / Edit custom icon shape pill button (M3E)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModifyCustomIconShapePreference(
    customIconShape: IconShape?,
    currentTab: ShapeRoute,
    msdlPlayer: MSDLPlayerWrapper,
    modifier: Modifier = Modifier,
) {
    val navController = LocalNavController.current
    // Pass the active tab so the creator screen opens in the right context.
    val route = GeneralCustomIconShapeCreator(selectedId = currentTab)

    val created = customIconShape != null

    val text = stringResource(
        when (currentTab) {
            ShapeRoute.APP_SHAPE -> if (created) R.string.custom_icon_shape_edit else R.string.custom_icon_shape_create
            ShapeRoute.FOLDER_SHAPE -> if (created) R.string.custom_folder_shape_edit else R.string.custom_folder_shape_create
        },
    )

    val icon = if (created) Icons.Rounded.Edit else Icons.Rounded.Add

    FilledTonalButton(
        onClick = {
            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
            navController.navigate(route = route)
        },
        shapes = ButtonDefaults.shapes(),
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

// ---------------------------------------------------------------------------
// IconShapePreview canvas (reused by grid cards and GeneralPreferences)
// ---------------------------------------------------------------------------

@Composable
fun IconShapePreview(
    iconShape: IconShape,
    modifier: Modifier = Modifier,
    strokeColor: Color = MaterialTheme.colorScheme.primary,
    fillColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f),
    strokeWidth: androidx.compose.ui.unit.Dp = 1.5.dp,
) {
    // getMaskPath() on SystemBased delegates to nearestShape.getMaskPath(), which
    // approximates the system shape from a short list. On Samsung, the nearest
    // match is Circle — making the System card indistinguishable from Circle in
    // the preview even though actual icons use the real squircle path.
    //
    // Fix: for SystemBased, bypass getMaskPath() and read the raw iconMask from
    // AdaptiveIconDrawable directly. Android normalises this path to [0,100]×[0,100]
    // (MASK_SIZE = 100 in AOSP), so it slots into our scaling pipeline unchanged.
    // For all other shapes, getMaskPath() is correct as documented.
    val path = remember(iconShape) {
        if (iconShape is IconShape.SystemBased) {
            AdaptiveIconDrawable(null, null).iconMask.asComposePath()
        } else {
            iconShape.getMaskPath().asComposePath()
        }
    }

    Canvas(
        modifier = modifier.size(48.dp),
    ) {
        val pathBounds = path.getBounds()
        if (pathBounds.width <= 0f || pathBounds.height <= 0f) return@Canvas

        // Inset by full stroke width on both sides so thick strokes never clip
        val strokePx = strokeWidth.toPx()
        val strokeInset = strokePx * 2f
        val fitScale = minOf(
            (size.width - strokeInset) / pathBounds.width,
            (size.height - strokeInset) / pathBounds.height,
        )
        if (fitScale <= 0f) return@Canvas

        val offset = Offset(
            x = (size.width - pathBounds.width * fitScale) / 2f - pathBounds.left * fitScale,
            y = (size.height - pathBounds.height * fitScale) / 2f - pathBounds.top * fitScale,
        )

        translate(left = offset.x, top = offset.y) {
            scale(scaleX = fitScale, scaleY = fitScale, pivot = Offset.Zero) {
                drawPath(
                    path = path,
                    color = fillColor,
                )
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = strokePx / fitScale),
                )
            }
        }
    }
}
