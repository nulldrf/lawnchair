package app.lawnchair.ui.preferences.components.layout

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import app.lawnchair.blur.BLUR_RADIUS_MAX_PERCENT
import app.lawnchair.blur.BLUR_RADIUS_MIN_PERCENT
import app.lawnchair.blur.GLASS_STYLE_HOKO
import app.lawnchair.blur.GlassSurface
import app.lawnchair.blur.isGlassBlurSupported
import app.lawnchair.blur.rememberGlassConfig
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.SettingsWallpaperBlurHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEFAULT_SETTINGS_SCRIM_ALPHA = 0.72f

internal data class SettingsBlurState(
    val bitmap: Bitmap?,
    val sizeModifier: Modifier,
    val scrimAlpha: Float = DEFAULT_SETTINGS_SCRIM_ALPHA,
    val textureIntensity: Float = 0f,
)

private data class SettingsBlurViewportKey(
    val width: Int,
    val height: Int,
    val orientation: Int,
    val rotation: Int,
)

/**
 * Resolves settings background blur from Glass & blur:
 * - Standard / Liquid glass on API 29+: uses `blur-engine` (with automatic HokoBlur fallback),
 *   scrim alpha capped by `maxOpacity`, and optional glass grain texture.
 * - HokoBlur style (or Android < 10): uses HokoBlur directly with the standard 0.72f scrim.
 */
@Composable
internal fun rememberResolvedSettingsBlurState(
    enabled: Boolean = true,
): SettingsBlurState {
    val prefs = preferenceManager2()
    val glassEnabled = enabled && prefs.glassBlurEnabled.getAdapter().state.value
    val settingsSurfaceEnabled = prefs.glassSurfaceSettings.getAdapter().state.value
    val style = prefs.glassBlurStyle.getAdapter().state.value
    val radiusPercent = prefs.glassBlurRadius.getAdapter().state.value
        .coerceIn(BLUR_RADIUS_MIN_PERCENT, BLUR_RADIUS_MAX_PERCENT)
    val glass = if (enabled) rememberGlassConfig(GlassSurface.SETTINGS) else null

    val blurEnabled = glassEnabled && settingsSurfaceEnabled
    val isHokoStyle = style == GLASS_STYLE_HOKO
    val useBlurEngine = blurEnabled && !isHokoStyle && isGlassBlurSupported
    val scrimAlpha = if (glass != null) minOf(DEFAULT_SETTINGS_SCRIM_ALPHA, glass.maxOpacity) else DEFAULT_SETTINGS_SCRIM_ALPHA
    val textureIntensity = glass?.textureIntensity ?: 0f

    return rememberSettingsBlurState(
        blurEnabled = blurEnabled,
        blurIntensity = radiusPercent,
        useBlurEngine = useBlurEngine,
        scrimAlpha = scrimAlpha,
        textureIntensity = textureIntensity,
    )
}

/**
 * Loads and keeps a blurred wallpaper bitmap in sync with the settings container's
 * live pixel bounds and screen orientation.
 *
 * On every orientation or size change, any bitmap from the previous orientation is
 * immediately dropped (never stretched/re-cropped) and a fresh crop is computed from
 * the system wallpaper for the new orientation.
 */
@Composable
internal fun rememberSettingsBlurState(
    blurEnabled: Boolean,
    blurIntensity: Int,
    useBlurEngine: Boolean = false,
    scrimAlpha: Float = DEFAULT_SETTINGS_SCRIM_ALPHA,
    textureIntensity: Float = 0f,
): SettingsBlurState {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val orientation = configuration.orientation

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val fallbackBounds = remember(orientation, configuration.screenWidthDp, configuration.screenHeightDp) {
        SettingsWallpaperBlurHelper.screenBoundsForOrientation(context, orientation)
    }
    val targetWidth = if (containerSize.width > 0) containerSize.width else fallbackBounds.width()
    val targetHeight = if (containerSize.height > 0) containerSize.height else fallbackBounds.height()
    val displayRotation = remember(orientation, targetWidth, targetHeight) {
        SettingsWallpaperBlurHelper.displayRotation(context)
    }
    val viewportKey = SettingsBlurViewportKey(
        width = targetWidth,
        height = targetHeight,
        orientation = orientation,
        rotation = displayRotation,
    )

    // Pair the bitmap with the requested viewport key rather than checking exact
    // bitmap pixel dimensions: downscale/upscale rounding can shift output by 1–3 px.
    var loaded by remember {
        val cached = SettingsWallpaperBlurHelper.getCachedBitmap(
            blurEnabled = blurEnabled,
            blurIntensity = blurIntensity,
            width = targetWidth,
            height = targetHeight,
            displayRotation = displayRotation,
            useBlurEngine = useBlurEngine,
        )
        mutableStateOf(cached?.let { viewportKey to it })
    }

    LaunchedEffect(blurEnabled, blurIntensity, useBlurEngine, viewportKey) {
        if (!blurEnabled) {
            loaded = null
            SettingsWallpaperBlurHelper.clearCache()
            return@LaunchedEffect
        }

        val currentKey = loaded?.first
        val viewportChanged = currentKey != null && currentKey != viewportKey
        if (viewportChanged) {
            loaded = null
        }

        val fresh = withContext(Dispatchers.IO) {
            SettingsWallpaperBlurHelper.getBlurredBitmap(
                context = context,
                blurIntensity = blurIntensity,
                targetWidth = viewportKey.width,
                targetHeight = viewportKey.height,
                displayRotation = viewportKey.rotation,
                forceReload = viewportChanged,
                useBlurEngine = useBlurEngine,
            )
        }
        loaded = fresh?.let { viewportKey to it }
    }

    val validBitmap = loaded?.let { (loadedKey, bmp) ->
        val sameOrientation = targetWidth == targetHeight ||
            (bmp.width > bmp.height) == (targetWidth > targetHeight)
        if (blurEnabled && loadedKey == viewportKey && !bmp.isRecycled && sameOrientation) {
            bmp
        } else {
            null
        }
    }

    return SettingsBlurState(
        bitmap = validBitmap,
        sizeModifier = Modifier.onSizeChanged { newSize ->
            if (newSize.width > 0 && newSize.height > 0 && newSize != containerSize) {
                containerSize = newSize
            }
        },
        scrimAlpha = scrimAlpha,
        textureIntensity = textureIntensity,
    )
}
