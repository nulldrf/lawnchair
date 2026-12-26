package app.lawnchair.ui.preferences

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import app.lawnchair.allapps.DrawerWallpaperBlurHelper
import app.lawnchair.blur.glassRadiusDpToHokoIntensity
import app.lawnchair.blur.isGlassBlurSupported
import dev.blurengine.mrsluffy.core.BlurBackend
import dev.blurengine.mrsluffy.core.BlurConfig
import dev.blurengine.mrsluffy.core.blurConfig
import dev.blurengine.mrsluffy.platform.BitmapImage
import dev.blurengine.mrsluffy.platform.DeviceCapabilitiesDetector
import dev.blurengine.mrsluffy.platform.SoftwareBlurBackend
import dev.blurengine.mrsluffy.render.BlurBackendSelector
import kotlin.math.ceil

/**
 * Computes and caches a blurred wallpaper bitmap for settings screens,
 * keyed by wallpaper ID, blur engine mode, blur intensity/radius, viewport dimensions,
 * and display rotation.
 *
 * Uses `blur-engine` when Glass & blur's settings background surface is active on API 29+,
 * and automatically falls back to HokoBlur on older Android versions or if `blur-engine`
 * cannot render on the device.
 */
object SettingsWallpaperBlurHelper {

    private const val TAG = "SettingsWallpaperBlur"
    private const val CENTER_OFFSET = 0.5f

    @Volatile private var cachedBitmap: Bitmap? = null

    @Volatile private var cachedIntensity: Int = -1

    @Volatile private var cachedUseBlurEngine: Boolean = false

    @Volatile private var cachedWidth: Int = -1

    @Volatile private var cachedHeight: Int = -1

    @Volatile private var cachedRotation: Int = -1

    @Volatile private var cachedWallpaperId: Int = -1

    @JvmStatic
    fun getCachedBitmap(blurEnabled: Boolean, blurIntensity: Int, width: Int, height: Int): Bitmap? {
        return getCachedBitmap(
            blurEnabled = blurEnabled,
            blurIntensity = blurIntensity,
            width = width,
            height = height,
            displayRotation = cachedRotation,
            useBlurEngine = false,
        )
    }

    @JvmStatic
    fun getCachedBitmap(
        blurEnabled: Boolean,
        blurIntensity: Int,
        width: Int,
        height: Int,
        displayRotation: Int,
        useBlurEngine: Boolean = false,
    ): Bitmap? {
        if (!blurEnabled) return null
        val bmp = cachedBitmap
        return if (
            blurIntensity == cachedIntensity &&
            useBlurEngine == cachedUseBlurEngine &&
            width == cachedWidth &&
            height == cachedHeight &&
            displayRotation == cachedRotation &&
            bmp != null &&
            !bmp.isRecycled
        ) {
            bmp
        } else {
            null
        }
    }

    /**
     * Convenience overload using current orientation-aligned screen bounds.
     */
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun getBlurredBitmap(context: Context, blurIntensity: Int): Bitmap? {
        val bounds = screenBoundsForOrientation(context, context.resources.configuration.orientation)
        return getBlurredBitmap(
            context = context,
            blurIntensity = blurIntensity,
            targetWidth = bounds.width(),
            targetHeight = bounds.height(),
            displayRotation = displayRotation(context),
            forceReload = false,
            useBlurEngine = false,
        )
    }

    /**
     * Returns a blurred copy of the visible center-cropped wallpaper for the given
     * viewport ([targetWidth] × [targetHeight]) and [displayRotation], or null for
     * live wallpapers or failures. Call from a background thread.
     *
     * When [useBlurEngine] is true on API 29+, [blurIntensity] is interpreted as the
     * Glass & blur radius in dp and blurred via `blur-engine` (with automatic HokoBlur
     * fallback if `blur-engine` fails). Otherwise [blurIntensity] is the HokoBlur
     * percentage (10..150).
     */
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun getBlurredBitmap(
        context: Context,
        blurIntensity: Int,
        targetWidth: Int,
        targetHeight: Int,
        displayRotation: Int,
        forceReload: Boolean = false,
        useBlurEngine: Boolean = false,
    ): Bitmap? {
        val fallbackBounds = if (targetWidth <= 0 || targetHeight <= 0) {
            screenBoundsForOrientation(context, context.resources.configuration.orientation)
        } else {
            null
        }
        val w = if (targetWidth > 0) targetWidth else (fallbackBounds?.width() ?: 0)
        val h = if (targetHeight > 0) targetHeight else (fallbackBounds?.height() ?: 0)
        if (w <= 0 || h <= 0) {
            Log.e(TAG, "Invalid blur viewport ${w}x$h — aborting")
            return null
        }

        val wm = WallpaperManager.getInstance(context)
        val wallpaperId = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        val existing = cachedBitmap
        if (
            !forceReload &&
            wallpaperId == cachedWallpaperId &&
            blurIntensity == cachedIntensity &&
            useBlurEngine == cachedUseBlurEngine &&
            w == cachedWidth &&
            h == cachedHeight &&
            displayRotation == cachedRotation &&
            existing != null &&
            !existing.isRecycled
        ) {
            return existing
        }

        val src = DrawerWallpaperBlurHelper.loadCroppedWallpaperBitmap(
            wm = wm,
            targetW = w,
            targetH = h,
            xOffset = CENTER_OFFSET,
            yOffset = CENTER_OFFSET,
            tag = TAG,
        ) ?: return null

        val blurred = if (useBlurEngine && isGlassBlurSupported) {
            blurWithBlurEngine(context, src, blurIntensity) ?: run {
                // Automatic HokoBlur fallback if blur-engine fails on this device.
                DrawerWallpaperBlurHelper.blurCroppedBitmap(
                    context = context,
                    src = src,
                    blurIntensity = glassRadiusDpToHokoIntensity(blurIntensity),
                    tag = TAG,
                )
            }
        } else {
            DrawerWallpaperBlurHelper.blurCroppedBitmap(
                context = context,
                src = src,
                blurIntensity = blurIntensity,
                tag = TAG,
            )
        } ?: return null

        cachedBitmap = blurred
        cachedIntensity = blurIntensity
        cachedUseBlurEngine = useBlurEngine
        cachedWidth = w
        cachedHeight = h
        cachedRotation = displayRotation
        cachedWallpaperId = wallpaperId
        return blurred
    }

    @SuppressLint("NewApi")
    private fun blurWithBlurEngine(context: Context, src: Bitmap, radiusDp: Int): Bitmap? {
        val radiusPx = (radiusDp * context.resources.displayMetrics.density).coerceAtLeast(1f)
        val factor = (radiusPx / 3f).toInt().coerceIn(1, 4)
        val smallW = ceil(src.width / factor.toFloat()).toInt().coerceAtLeast(1)
        val smallH = ceil(src.height / factor.toFloat()).toInt().coerceAtLeast(1)
        val small = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
        Canvas(small).apply {
            scale(1f / factor, 1f / factor)
            drawBitmap(src, 0f, 0f, null)
        }

        val config = blurConfig(BlurConfig()) {
            this.radius = radiusPx / factor
            downsample = 1
        }
        val output = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
        val input = BitmapImage(small)
        val out = BitmapImage(output)
        val caps = DeviceCapabilitiesDetector.detect(context)
        val backends = sequence<() -> BlurBackend> {
            yield { SoftwareBlurBackend.fastFactory.create().also { it.initialize(config) } }
            yield { BlurBackendSelector().selectAndInitialize(config, caps) }
        }
        for (create in backends) {
            val backend = try {
                create()
            } catch (t: Throwable) {
                Log.w(TAG, "blur-engine backend unavailable", t)
                continue
            }
            try {
                if (!backend.supports(input, out)) continue
                backend.render(input, out)
                if (isOpaque(output)) {
                    small.recycle()
                    src.recycle()
                    return output
                }
                output.eraseColor(0)
            } catch (t: Throwable) {
                Log.w(TAG, "blur-engine backend ${backend.id} failed", t)
            } finally {
                backend.release()
            }
        }
        small.recycle()
        output.recycle()
        return null
    }

    private fun isOpaque(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false
        return (bitmap.getPixel(w / 2, h / 2) ushr 24) >= 0xF0 &&
            (bitmap.getPixel(w / 4, h / 4) ushr 24) >= 0xF0
    }

    /** Clears the cached bitmap so the next call recomputes it. */
    @JvmStatic
    fun clearCache() {
        cachedBitmap = null
        cachedIntensity = -1
        cachedUseBlurEngine = false
        cachedWidth = -1
        cachedHeight = -1
        cachedRotation = -1
        cachedWallpaperId = -1
    }

    /** Returns the current window bounds so callers can key cache lookups on screen size. */
    @JvmStatic
    fun screenBounds(context: Context): Rect = DrawerWallpaperBlurHelper.screenBounds(context)

    /** Returns window bounds aligned to [orientation]. */
    @JvmStatic
    fun screenBoundsForOrientation(context: Context, orientation: Int): Rect = DrawerWallpaperBlurHelper.screenBoundsForOrientation(context, orientation)

    /** Returns the current display rotation. */
    @JvmStatic
    fun displayRotation(context: Context): Int = DrawerWallpaperBlurHelper.displayRotation(context)
}
