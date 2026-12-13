package app.lawnchair.ui.preferences.destinations

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.theme.ThemeProvider
import app.lawnchair.theme.color.Cmf
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.ColorStyle
import app.lawnchair.theme.color.LegacyKdrag
import app.lawnchair.theme.color.TonalSpot
import app.lawnchair.theme.color.resolveEffectiveSpec
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.layout.PreferenceLayoutLazyColumn
import app.lawnchair.wallpaper.WallpaperManagerCompat
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.android.systemui.monet.SpecVersion
import com.android.systemui.monet.Style
import com.google.android.msdl.data.model.MSDLToken
import dev.kdrag0n.colorkt.Color as KdragColor
import dev.kdrag0n.monet.theme.toComposeColor

private val OuterCorner = 20.dp
private val InnerCorner = 6.dp
private val SelectedCorner = 24.dp

@Composable
fun ColorStyleScreen(
    modifier: Modifier = Modifier,
    showLegacyKdrag: Boolean = false,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    val themeProvider = remember(context) { ThemeProvider.INSTANCE.get(context) }
    val prefs2 = preferenceManager2()
    val styleAdapter = prefs2.colorStyle.getAdapter()

    val currentStyle = styleAdapter.state.value
    val currentSpec = prefs2.colorSpec.asState().value
    val fallbackSpec = prefs2.colorSpecFallback.asState().value
    val effectiveCurrentStyle = when {
        !showLegacyKdrag && currentStyle is LegacyKdrag -> TonalSpot
        currentSpec != SpecVersion.SPEC_2026 && currentStyle is Cmf -> TonalSpot
        else -> currentStyle
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val accentColorValue = prefs2.accentColor.asState().value
    val fallbackSeed = MaterialTheme.colorScheme.primary.toArgb()
    val wallpaperColors = remember(accentColorValue) {
        WallpaperManagerCompat.INSTANCE.get(context).wallpaperColors
    }
    val rawWallpaperSeed: Int = remember(accentColorValue, wallpaperColors) {
        when (accentColorValue) {
            is ColorOption.CustomColor -> accentColorValue.color

            is ColorOption.WallpaperPrimary ->
                wallpaperColors?.primaryColor ?: fallbackSeed

            is ColorOption.WallpaperDerived -> accentColorValue.color

            else -> fallbackSeed
        }
    }
    val rawWallpaperSecondarySeed: Int? = remember(accentColorValue, wallpaperColors, rawWallpaperSeed) {
        when (accentColorValue) {
            is ColorOption.WallpaperPrimary -> wallpaperColors?.secondaryColor

            is ColorOption.WallpaperDerived -> {
                val liveSecondary = wallpaperColors?.secondaryColor
                val livePrimary = wallpaperColors?.primaryColor ?: accentColorValue.wallpaperPrimary
                when {
                    liveSecondary != null && liveSecondary != rawWallpaperSeed -> liveSecondary
                    livePrimary != rawWallpaperSeed -> livePrimary
                    else -> liveSecondary
                }
            }

            else -> null
        }
    }

    val styles = remember(showLegacyKdrag, currentSpec) {
        ColorStyle.values().filter { style ->
            when (style) {
                is LegacyKdrag -> showLegacyKdrag
                is Cmf -> currentSpec == SpecVersion.SPEC_2026
                else -> true
            }
        }
    }

    val allPreviewColors = remember(
        themeProvider,
        rawWallpaperSeed,
        rawWallpaperSecondarySeed,
        isDark,
        showLegacyKdrag,
        currentSpec,
        fallbackSpec,
    ) {
        styles.associateWith { style ->
            val cardSpec = resolveEffectiveSpec(currentSpec, fallbackSpec, style)
            buildStylePreviewColors(
                themeProvider = themeProvider,
                style = style,
                rawWallpaperSeed = rawWallpaperSeed,
                rawWallpaperSecondarySeed = rawWallpaperSecondarySeed,
                isDark = isDark,
                specVersion = cardSpec,
            )
        }
    }

    val specBadgeStyles = remember {
        setOf(Style.SPRITZ, Style.TONAL_SPOT, Style.VIBRANT, Style.EXPRESSIVE)
    }

    PreferenceLayoutLazyColumn(
        backArrowVisible = !LocalIsExpandedScreen.current,
        label = stringResource(id = R.string.color_style_label),
        modifier = modifier,
    ) {
        itemsIndexed(
            items = styles,
            key = { _, it -> it.toString() },
        ) { index, style ->
            // Show the effective spec as a badge on styles that support spec variants:
            // - CMF (Spec 2026 only) always displays "2026"
            // - Spritz, TonalSpot, Vibrant, Expressive display the active or fallback spec ("2025" / "2021")
            // - LegacyKdrag (ZCAM) and 2021-only styles show no spec badge.
            val cardSpec = resolveEffectiveSpec(currentSpec, fallbackSpec, style)
            val badgeSpec = when {
                style is Cmf -> SpecVersion.SPEC_2026
                specBadgeStyles.contains(style.style) && style !is LegacyKdrag -> cardSpec
                else -> null
            }

            if (index > 0) {
                Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
            }

            ColorStyleRow(
                style = style,
                isSelected = style == effectiveCurrentStyle,
                isFirst = index == 0,
                isLast = index == styles.lastIndex,
                previewColors = allPreviewColors.getValue(style),
                onClick = {
                    msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                    styleAdapter.onChange(style)
                },
                specBadge = badgeSpec,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
//  Segmented Row
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColorStyleRow(
    style: ColorStyle,
    isSelected: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    previewColors: StylePreviewColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    specBadge: SpecVersion? = null,
) {
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>()

    val topCorner by animateDpAsState(
        targetValue = when {
            isSelected -> SelectedCorner
            isFirst -> OuterCorner
            else -> InnerCorner
        },
        animationSpec = spatialSpec,
        label = "colorStyleTopCorner",
    )
    val bottomCorner by animateDpAsState(
        targetValue = when {
            isSelected -> SelectedCorner
            isLast -> OuterCorner
            else -> InnerCorner
        },
        animationSpec = spatialSpec,
        label = "colorStyleBottomCorner",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = effectsSpec,
        label = "colorStyleContainer",
    )
    val badgeBgColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = effectsSpec,
        label = "colorStyleSpecBadgeBg",
    )
    val badgeFgColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = effectsSpec,
        label = "colorStyleSpecBadgeFg",
    )

    val rowShape = RoundedCornerShape(
        topStart = topCorner,
        topEnd = topCorner,
        bottomStart = bottomCorner,
        bottomEnd = bottomCorner,
    )

    val titleColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val descColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(containerColor)
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        StylePreviewIcon(
            colors = previewColors,
            isSelected = isSelected,
            modifier = Modifier.size(46.dp),
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(id = style.nameResourceId),
                    style = if (isSelected) {
                        MaterialTheme.typography.bodyLargeEmphasized
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    color = titleColor,
                )
                if (specBadge != null) {
                    val badgeLabel = when (specBadge) {
                        SpecVersion.SPEC_2026 -> "2026"
                        SpecVersion.SPEC_2025 -> "2025"
                        else -> "2021"
                    }
                    Surface(
                        shape = CircleShape,
                        color = badgeBgColor,
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFgColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = stringResource(id = style.descriptionResourceId),
                style = MaterialTheme.typography.bodySmall,
                color = descColor,
            )
        }

        AnimatedVisibility(
            visible = isSelected,
            enter = scaleIn(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
            exit = scaleOut(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
//  Style preview icon — three-arc circle in a morphing swatch tile
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StylePreviewIcon(
    colors: StylePreviewColors,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tileCorner by animateDpAsState(
        targetValue = if (isSelected) 23.dp else 14.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "colorStyleSwatchCorner",
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(RoundedCornerShape(tileCorner)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = colors.container)

            val diameter = size.minDimension * 0.74f
            val radius = diameter / 2f
            val cx = size.width / 2f
            val cy = size.height / 2f
            val arcTopLeft = Offset(cx - radius, cy - radius)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = colors.primary,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = arcTopLeft,
                size = arcSize,
            )
            drawArc(
                color = colors.tertiary,
                startAngle = 90f,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = arcTopLeft,
                size = arcSize,
            )
            drawArc(
                color = colors.secondary,
                startAngle = 0f,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = arcTopLeft,
                size = arcSize,
            )
        }
    }
}

// ---------------------------------------------------------------------------
//  Per-style colour generation
// ---------------------------------------------------------------------------

private data class StylePreviewColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val container: Color,
)

private fun buildStylePreviewColors(
    themeProvider: ThemeProvider,
    style: ColorStyle,
    rawWallpaperSeed: Int,
    rawWallpaperSecondarySeed: Int? = null,
    isDark: Boolean,
    specVersion: SpecVersion = SpecVersion.SPEC_2021,
): StylePreviewColors {
    val scheme = themeProvider.previewColorScheme(
        seedColor = rawWallpaperSeed,
        colorStyle = style,
        specVersion = specVersion,
        isDark = isDark,
        secondarySeedColor = rawWallpaperSecondarySeed,
    )

    val containerKey = if (isDark) 700 else 100

    return StylePreviewColors(
        primary = scheme.accent1.composeColor(500),
        secondary = scheme.accent2.composeColor(400),
        tertiary = scheme.accent3.composeColor(300),
        container = scheme.neutral2.composeColor(containerKey),
    )
}

private fun Map<Int, KdragColor>.composeColor(key: Int): Color = this[key]?.toComposeColor() ?: Color.Gray
