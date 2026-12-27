/*
 * Copyright 2026, Lawnchair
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

package app.lawnchair.blur

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.lawnchair.LawnchairApp
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.theme.blur.GlassDrawable
import app.lawnchair.theme.blur.HomeBackdrop
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import dev.blurengine.mrsluffy.compose.blurSurface
import kotlin.math.roundToInt
import kotlin.random.Random

const val GLASS_STYLE_STANDARD = "standard"
const val GLASS_STYLE_LIQUID = "liquid_glass"
const val GLASS_STYLE_HOKO = "hoko_blur"

const val BLUR_RADIUS_MIN_PERCENT = 10
const val BLUR_RADIUS_MAX_PERCENT = 150
const val BLUR_RADIUS_STEP_PERCENT = 5
const val BLUR_RADIUS_DEFAULT_PERCENT = 75

/** blur-engine needs API 29. Below that HokoBlur fallback stays in use where supported. */
val isGlassBlurSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/** Liquid glass refraction and dispersion need an AGSL shader (API 33). The rim light works everywhere. */
val isGlassRefractionSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

enum class GlassSurface {
    SETTINGS,
    SHEETS,
    FOLDERS,
    DOCK,
    SEARCH,
    DRAWER,
    POPUPS,
    WIDGETS,

    /** The wallpaper itself on the home screen, blurred behind the whole launcher window. */
    WALLPAPER,
}

/** Resolved glass settings for one surface. A null config means Glass & blur compositor/blur-engine does not apply. */
data class GlassBlurConfig(
    val radiusDp: Int,
    /**
     * Cap on each surface's own background opacity. Glass keeps the surface's default color and
     * opacity, so translucent defaults stay as they are and opaque ones let the blur through.
     */
    val maxOpacity: Float,
    val liquidGlass: Boolean,
    val textureIntensity: Float,
)

fun PreferenceManager2.isHokoBlurStyle(): Boolean = glassBlurStyle.firstCached() == GLASS_STYLE_HOKO

fun PreferenceManager2.isGlassSurfaceEnabled(surface: GlassSurface): Boolean = when (surface) {
    GlassSurface.SETTINGS -> glassSurfaceSettings.firstCached()
    GlassSurface.SHEETS -> glassSurfaceSheets.firstCached()
    GlassSurface.FOLDERS -> glassSurfaceFolders.firstCached()
    GlassSurface.DOCK -> glassSurfaceDock.firstCached()
    GlassSurface.SEARCH -> glassSurfaceSearch.firstCached()
    GlassSurface.DRAWER -> glassSurfaceDrawer.firstCached()
    GlassSurface.POPUPS -> glassSurfacePopups.firstCached()
    GlassSurface.WIDGETS -> glassSurfaceWidgets.firstCached()
    GlassSurface.WALLPAPER -> glassSurfaceWallpaper.firstCached()
}

/**
 * Launcher surfaces blur through the window compositor on API 31+. When it can't (API 29 and 30,
 * or a device with window blur off), they fall back to the launcher's own blurred wallpaper copy
 * (HomeBackdrop), plus a library blur of the launcher content behind floating surfaces.
 */
val isLauncherGlassSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/**
 * Whether launcher glass has a way to blur: the window compositor, or the cached wallpaper copy,
 * which needs wallpaper access for a static wallpaper and a Shizuku capture for a live one.
 * Without either (API 29 and 30, or a ROM without window blur or
 * with it turned off in developer options, and no access) the surfaces keep their normal
 * drawables, so the opacity caps and clear layers that assume a blur behind them don't apply.
 */
fun canBlurLauncherSurfaces(): Boolean = hasCompositorBlur() ||
    if (isLiveWallpaper()) LiveWallpaperCapture.canCapture(LawnchairApp.instance) else hasWallpaperAccess()

/**
 * Whether the wallpaper is live. A live wallpaper animates in its own window and can't be read as
 * an image, so without the compositor only a Shizuku capture can blur it (LiveWallpaperCapture).
 * Cached for a moment: lookups happen while views inflate.
 */
fun isLiveWallpaper(refresh: Boolean = false): Boolean {
    val now = android.os.SystemClock.uptimeMillis()
    if (refresh || now - liveWallpaperCheckedAt > LIVE_WALLPAPER_CACHE_MS) {
        liveWallpaper = try {
            android.app.WallpaperManager.getInstance(LawnchairApp.instance).wallpaperInfo != null
        } catch (t: Throwable) {
            false
        }
        liveWallpaperCheckedAt = now
    }
    return liveWallpaper
}

@Volatile private var liveWallpaper = false

@Volatile private var liveWallpaperCheckedAt = Long.MIN_VALUE / 2
private const val LIVE_WALLPAPER_CACHE_MS = 2_000L

/**
 * Whether the window compositor can blur behind the launcher. Battery saver turns it off only for
 * a while, and the surfaces show their plain tint meanwhile, so it counts as available then.
 */
fun hasCompositorBlur(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val app = LawnchairApp.instance
    val wm = app.getSystemService(WindowManager::class.java) ?: return false
    return wm.isCrossWindowBlurEnabled || (GlassPowerSave.isOn(app) && HomeBackdrop.deviceHasWindowBlur(app))
}

private fun hasWallpaperAccess(): Boolean = FileAccessManager.getInstance(LawnchairApp.instance)
    .wallpaperAccessState.value != FileAccessState.Denied

/**
 * Whether [surface] can use its Glass & blur pipeline on this device:
 * - [GlassSurface.SETTINGS]: always supported (blur-engine on API 29+, HokoBlur fallback below).
 * - [GlassSurface.SHEETS]: API 29+ (blur-engine Compose).
 * - Launcher surfaces: API 29+ when a blur path is available (compositor or HomeBackdrop).
 */
fun isGlassSupported(surface: GlassSurface): Boolean = when (surface) {
    GlassSurface.SETTINGS -> true
    GlassSurface.SHEETS -> isGlassBlurSupported
    else -> isLauncherGlassSupported && canBlurLauncherSurfaces()
}

/**
 * Battery saver state, which turns every glass blur off (the surfaces keep a plain tint). The
 * system compositor follows it on its own; the in-app fallback reads it here. Main thread.
 */
object GlassPowerSave {
    @Volatile
    private var on = false
    private var registered = false

    @JvmStatic
    fun isOn(context: Context): Boolean {
        if (!registered) register(context.applicationContext)
        return on
    }

    private fun register(app: Context) {
        registered = true
        val power = app.getSystemService(PowerManager::class.java) ?: return
        on = power.isPowerSaveMode
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val now = power.isPowerSaveMode
                if (now == on) return
                on = now
                // API 31+ also hears it from the cross-window blur listener; this covers 29 and 30.
                GlassDrawable.invalidateGlassHosts()
                HomeBackdrop.notifyWindowBlurChanged()
            }
        }
        ContextCompat.registerReceiver(
            app,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }
}

/**
 * Whether glass should use the in-app fallback right now: the compositor can't blur behind the
 * window (API 29 and 30, window blur unsupported or turned off in developer options), and battery
 * saver is off. With battery saver on, surfaces keep a plain tint instead.
 */
fun useGlassFallback(context: Context): Boolean {
    if (GlassPowerSave.isOn(context)) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val wm = context.getSystemService(WindowManager::class.java)
    return wm?.isCrossWindowBlurEnabled != true
}

/**
 * Maps the unified blur radius slider percentage (10..150, step 5) to the equivalent
 * compositor / blur-engine radius in dp (4..64).
 */
fun blurStrengthPercentToRadiusDp(percent: Int): Int {
    val clamped = percent.coerceIn(BLUR_RADIUS_MIN_PERCENT, BLUR_RADIUS_MAX_PERCENT)
    return ((clamped / BLUR_RADIUS_MAX_PERCENT.toFloat()) * 64f).roundToInt().coerceIn(4, 64)
}

/** Non-Compose lookup, for Launcher3 views. Returns null when HokoBlur style is selected. */
fun PreferenceManager2.glassConfigFor(surface: GlassSurface): GlassBlurConfig? {
    val style = glassBlurStyle.firstCached()
    if (style == GLASS_STYLE_HOKO || !isGlassSupported(surface) || !glassBlurEnabled.firstCached() || !isGlassSurfaceEnabled(surface)) {
        return null
    }
    return GlassBlurConfig(
        radiusDp = blurStrengthPercentToRadiusDp(glassBlurRadius.firstCached()),
        maxOpacity = glassMaxOpacity.firstCached() / 100f,
        liquidGlass = style == GLASS_STYLE_LIQUID,
        textureIntensity = if (glassTextureEnabled.firstCached()) glassTextureIntensity.firstCached() / 100f else 0f,
    )
}

/** Compose lookup. Reads through the preference adapters so the UI updates when a setting changes. */
@Composable
fun rememberGlassConfig(surface: GlassSurface): GlassBlurConfig? {
    val prefs = preferenceManager2()
    val enabled = prefs.glassBlurEnabled.getAdapter().state.value
    val surfaceEnabled = when (surface) {
        GlassSurface.SETTINGS -> prefs.glassSurfaceSettings
        GlassSurface.SHEETS -> prefs.glassSurfaceSheets
        GlassSurface.FOLDERS -> prefs.glassSurfaceFolders
        GlassSurface.DOCK -> prefs.glassSurfaceDock
        GlassSurface.SEARCH -> prefs.glassSurfaceSearch
        GlassSurface.DRAWER -> prefs.glassSurfaceDrawer
        GlassSurface.POPUPS -> prefs.glassSurfacePopups
        GlassSurface.WIDGETS -> prefs.glassSurfaceWidgets
        GlassSurface.WALLPAPER -> prefs.glassSurfaceWallpaper
    }.getAdapter().state.value
    val radiusPercent = prefs.glassBlurRadius.getAdapter().state.value
    val maxOpacity = prefs.glassMaxOpacity.getAdapter().state.value
    val style = prefs.glassBlurStyle.getAdapter().state.value
    val textureOn = prefs.glassTextureEnabled.getAdapter().state.value
    val texture = prefs.glassTextureIntensity.getAdapter().state.value
    if (style == GLASS_STYLE_HOKO || !isGlassSupported(surface) || !enabled || !surfaceEnabled) return null
    return GlassBlurConfig(
        radiusDp = blurStrengthPercentToRadiusDp(radiusPercent),
        maxOpacity = maxOpacity / 100f,
        liquidGlass = style == GLASS_STYLE_LIQUID,
        textureIntensity = if (textureOn) texture / 100f else 0f,
    )
}

/**
 * Draws blur-engine glass behind this element, then the optional grain texture on top.
 *
 * [tint] keeps its own alpha, capped at the configured maximum opacity.
 *
 * [progress] is read while drawing, so animating it does not recompose.
 */
fun Modifier.glassBlur(
    config: GlassBlurConfig,
    tint: Color,
    cornerRadius: Dp = 0.dp,
    source: View? = null,
    progress: () -> Float = { 1f },
): Modifier = this
    .blurSurface {
        this.source = source
        this.radius = config.radiusDp.dp
        tint(tint.copy(alpha = minOf(tint.alpha, config.maxOpacity)))
        this.progress = progress()
        if (cornerRadius > 0.dp) cornerRadius(cornerRadius)
        if (config.liquidGlass) {
            saturation = 1.3f
            glass(
                refraction = 14.dp,
                edgeWidth = 20.dp,
                dispersion = 0.35f,
                highlight = 0.8f,
                gloss = 0.16f,
            )
        }
    }
    .glassTexture(config.textureIntensity, progress)

/** Tiled film grain. [intensity] is 0..1 and 0 draws nothing. */
fun Modifier.glassTexture(intensity: Float, progress: () -> Float = { 1f }): Modifier {
    if (intensity <= 0f) return this
    return drawWithCache {
        val brush = ShaderBrush(ImageShader(GlassNoise.bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
        onDrawBehind {
            drawRect(brush = brush, alpha = (intensity * progress()).coerceIn(0f, 1f))
        }
    }
}

/** A small tileable black and white noise bitmap. Black and white grains balance out, so the overlay does not shift brightness. */
object GlassNoise {
    private const val SIZE = 128

    val bitmap: android.graphics.Bitmap by lazy {
        val random = Random(SEED)
        val pixels = IntArray(SIZE * SIZE) {
            val alpha = random.nextInt(256)
            val channel = if (random.nextBoolean()) 255 else 0
            (alpha shl 24) or (channel shl 16) or (channel shl 8) or channel
        }
        android.graphics.Bitmap.createBitmap(pixels, SIZE, SIZE, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private const val SEED = 20260101
}
