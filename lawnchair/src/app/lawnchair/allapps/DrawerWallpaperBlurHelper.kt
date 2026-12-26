package app.lawnchair.allapps

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import app.lawnchair.blur.BLUR_RADIUS_MAX_PERCENT
import app.lawnchair.blur.BLUR_RADIUS_MIN_PERCENT
import app.lawnchair.blur.GlassSurface
import app.lawnchair.blur.isHokoBlurStyle
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.blur.BlurTokens
import app.lawnchair.theme.blur.HomeBackdrop
import com.android.systemui.shared.system.BlurUtils
import com.hoko.blur.HokoBlur
import java.io.FileDescriptor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computes and caches a HokoBlur-blurred wallpaper bitmap used as the
 * app-drawer background.
 *
 * Uses the exact same active system wallpaper source and viewport mapping as
 * Android's `ImageWallpaper` and [HomeBackdrop] (`CENTER_CROP` + `xOffset` +
 * `yOffset` + `config_wallpaperMaxScale` zoom), so portrait and landscape crops
 * match the live wallpaper behind Lawnchair 1:1.
 */
object DrawerWallpaperBlurHelper {

    private const val TAG = "DrawerWallpaperBlur"
    private const val DEFAULT_Y_OFFSET = 0.5f
    private const val BLUR_DOWNSCALE_FACTOR = 4

    @Volatile private var cachedBitmap: Bitmap? = null

    @Volatile private var cachedIntensity: Int = -1

    @Volatile private var cachedWidth: Int = -1

    @Volatile private var cachedHeight: Int = -1

    @Volatile private var cachedXOffsetKey: Int = -1

    @Volatile private var cachedRotation: Int = -1

    @Volatile private var cachedWallpaperId: Int = -1

    private val maxWallpaperScale: Float by lazy {
        try {
            val res = android.content.res.Resources.getSystem()
            val id = res.getIdentifier("config_wallpaperMaxScale", "dimen", "android")
            if (id != 0) res.getFloat(id).takeIf { it >= 1f } ?: 1f else 1f
        } catch (_: Throwable) {
            1f
        }
    }

    private fun currentWallpaperOffset(): Float = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) HomeBackdrop.lastWallpaperOffset() else 0.5f

    private fun currentWallpaperZoom(): Float = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) HomeBackdrop.lastWallpaperZoom() else 0f

    private fun isHomeBackdropDrawingDepthBlur(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && HomeBackdrop.drawsDepthBlur()

    /**
     * Returns whether HokoBlur drawer background should run:
     * - Off whenever Glass & blur or its App drawer surface is disabled.
     * - Active when Glass style is set to HokoBlur.
     * - Active as an automatic fallback when Standard/Liquid glass is chosen on Android < 12
     *   or when neither compositor blur nor in-app [HomeBackdrop] blur is active.
     */
    @JvmStatic
    fun shouldUseHokoDrawerBlur(context: Context): Boolean {
        val prefs2 = PreferenceManager2.getInstance(context)
        if (!prefs2.glassBlurEnabled.firstCached() || !prefs2.glassSurfaceDrawer.firstCached()) {
            return false
        }
        if (prefs2.isHokoBlurStyle()) return true
        val glassDrawerNative = BlurTokens.isGlass(context, GlassSurface.DRAWER) &&
            (BlurUtils.supportsBlursOnWindows() || isHomeBackdropDrawingDepthBlur())
        return !glassDrawerNative
    }

    /**
     * Resolves the HokoBlur intensity (10..150%) for the app drawer from the unified
     * Glass & blur radius preference.
     */
    @JvmStatic
    fun resolveHokoDrawerBlurIntensity(context: Context): Int {
        val prefs2 = PreferenceManager2.getInstance(context)
        return prefs2.glassBlurRadius.firstCached()
            .coerceIn(BLUR_RADIUS_MIN_PERCENT, BLUR_RADIUS_MAX_PERCENT)
    }

    /**
     * Computes a center-cropped HokoBlur wallpaper bitmap for the home screen without
     * mutating the app-drawer cache, matching Android's active wallpaper framing in both
     * portrait and landscape. Returns null for live wallpapers or failures.
     */
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun blurHomeWallpaper(context: Context, blurIntensity: Int, targetWidth: Int, targetHeight: Int): Bitmap? {
        if (targetWidth <= 0 || targetHeight <= 0) return null
        val wm = WallpaperManager.getInstance(context)
        if (wm.wallpaperInfo != null) return null
        val src = loadCroppedWallpaperBitmap(
            wm = wm,
            targetW = targetWidth,
            targetH = targetHeight,
            xOffset = currentWallpaperOffset(),
            yOffset = DEFAULT_Y_OFFSET,
            tag = TAG,
            wallpaperZoom = 0f,
        ) ?: return null
        return blurCroppedBitmap(
            context = context,
            src = src,
            blurIntensity = blurIntensity,
            tag = TAG,
        )
    }

    /**
     * Returns whether HokoBlur drawer background styling should be active:
     * the preference must be enabled and the current wallpaper must be static
     * (live wallpapers cannot be decoded to a bitmap for HokoBlur).
     */
    @JvmStatic
    fun isDrawerBlurActive(context: Context, blurEnabled: Boolean): Boolean {
        if (!blurEnabled) return false
        return runCatching {
            WallpaperManager.getInstance(context).wallpaperInfo == null
        }.getOrDefault(false)
    }

    /**
     * Returns whether HokoBlur drawer blur is active for the current static wallpaper.
     */
    @JvmStatic
    fun isEffectiveDrawerBlurActive(context: Context): Boolean = isDrawerBlurActive(context, shouldUseHokoDrawerBlur(context))

    /**
     * Returns whether any drawer blur is active (either native Glass & blur compositor/HomeBackdrop
     * blur on API 31+ or HokoBlur on a static wallpaper).
     */
    @JvmStatic
    fun isAnyDrawerBlurActive(context: Context): Boolean {
        val glassDrawerNative = BlurTokens.isGlass(context, GlassSurface.DRAWER) &&
            (BlurUtils.supportsBlursOnWindows() || isHomeBackdropDrawingDepthBlur())
        return glassDrawerNative || isEffectiveDrawerBlurActive(context)
    }

    @JvmStatic
    fun getCachedBitmap(blurEnabled: Boolean, blurIntensity: Int, width: Int, height: Int): Bitmap? {
        return getCachedBitmap(blurEnabled, blurIntensity, width, height, xOffset = 0.5f)
    }

    @JvmStatic
    fun getCachedBitmap(
        blurEnabled: Boolean,
        blurIntensity: Int,
        width: Int,
        height: Int,
        xOffset: Float,
    ): Bitmap? {
        return getCachedBitmap(
            blurEnabled = blurEnabled,
            blurIntensity = blurIntensity,
            width = width,
            height = height,
            xOffset = xOffset,
            displayRotation = cachedRotation,
        )
    }

    @JvmStatic
    fun getCachedBitmap(
        blurEnabled: Boolean,
        blurIntensity: Int,
        width: Int,
        height: Int,
        xOffset: Float,
        displayRotation: Int,
    ): Bitmap? {
        if (!blurEnabled) return null
        val bmp = cachedBitmap
        val xKey = quantizeOffset(xOffset)
        return if (
            blurIntensity == cachedIntensity &&
            width == cachedWidth &&
            height == cachedHeight &&
            xKey == cachedXOffsetKey &&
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
     * Convenience overload using current window bounds and centered horizontal offset.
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
            xOffset = 0.5f,
            displayRotation = displayRotation(context),
            forceReload = false,
        )
    }

    /**
     * Backwards-compatible overload using the current display rotation.
     */
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun getBlurredBitmap(
        context: Context,
        blurIntensity: Int,
        targetWidth: Int,
        targetHeight: Int,
        xOffset: Float,
    ): Bitmap? {
        return getBlurredBitmap(
            context = context,
            blurIntensity = blurIntensity,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            xOffset = xOffset,
            displayRotation = displayRotation(context),
            forceReload = false,
        )
    }

    /**
     * Returns a HokoBlur-blurred copy of the visible portion of the current wallpaper
     * for the given viewport ([targetWidth] × [targetHeight]), display rotation
     * ([displayRotation]), and horizontal wallpaper scroll offset ([xOffset] in `[0, 1]`),
     * or null if the wallpaper cannot be retrieved (e.g. live wallpaper) or blurring fails.
     *
     * Safe to call from any thread. Heavy — always call from a background thread.
     */
    @JvmStatic
    @SuppressLint("MissingPermission")
    fun getBlurredBitmap(
        context: Context,
        blurIntensity: Int,
        targetWidth: Int,
        targetHeight: Int,
        xOffset: Float,
        displayRotation: Int,
        forceReload: Boolean,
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
        val clampedX = xOffset.coerceIn(0f, 1f)
        val xKey = quantizeOffset(clampedX)

        // Fast path: return cached result only when wallpaper ID, intensity, size,
        // orientation/rotation, and offset all match and reload was not forced.
        val existing = cachedBitmap
        if (
            !forceReload &&
            wallpaperId == cachedWallpaperId &&
            blurIntensity == cachedIntensity &&
            w == cachedWidth &&
            h == cachedHeight &&
            displayRotation == cachedRotation &&
            xKey == cachedXOffsetKey &&
            existing != null &&
            !existing.isRecycled
        ) {
            return existing
        }

        val src = loadCroppedWallpaperBitmap(
            wm = wm,
            targetW = w,
            targetH = h,
            xOffset = clampedX,
            yOffset = DEFAULT_Y_OFFSET,
            tag = TAG,
            wallpaperZoom = currentWallpaperZoom(),
        ) ?: return null

        val blurred = blurCroppedBitmap(context, src, blurIntensity, TAG) ?: return null

        cachedBitmap = blurred
        cachedIntensity = blurIntensity
        cachedWidth = w
        cachedHeight = h
        cachedXOffsetKey = xKey
        cachedRotation = displayRotation
        cachedWallpaperId = wallpaperId
        return blurred
    }

    /**
     * Drops the cached bitmap, forcing a recompute on the next [getBlurredBitmap] call.
     * Called when blur intensity changes or screen rotates.
     */
    @JvmStatic
    fun clearCache() {
        cachedBitmap = null
        cachedIntensity = -1
        cachedWidth = -1
        cachedHeight = -1
        cachedXOffsetKey = -1
        cachedRotation = -1
        cachedWallpaperId = -1
    }

    /**
     * Loads a fresh crop of the active system wallpaper sized to [targetW] × [targetH],
     * matching Android's `ImageWallpaper` and [HomeBackdrop] framing 1:1 in both portrait
     * and landscape.
     *
     * Always reads the active cropped system wallpaper (`getWallpaperFile(FLAG_SYSTEM)` or
     * `wm.drawable` fallback) instead of bypassing to the uncropped original photo, so rotating
     * a portrait wallpaper into landscape produces the exact same center-zoomed region that
     * Android draws behind Lawnchair.
     */
    @SuppressLint("MissingPermission")
    internal fun loadCroppedWallpaperBitmap(
        wm: WallpaperManager,
        targetW: Int,
        targetH: Int,
        xOffset: Float,
        yOffset: Float,
        tag: String,
        wallpaperZoom: Float = 0f,
    ): Bitmap? {
        if (wm.wallpaperInfo != null) return null
        val (blurW, blurH) = blurDimensions(targetW, targetH)

        // Attempt 1: Active cropped system wallpaper file (exact bitmap ImageWallpaper renders).
        val activeFileBitmap = runCatching {
            wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { pfd ->
                decodeFileDescriptorCropped(
                    fd = pfd.fileDescriptor,
                    targetW = blurW,
                    targetH = blurH,
                    xOffset = xOffset,
                    yOffset = yOffset,
                    wallpaperZoom = wallpaperZoom,
                    tag = tag,
                    sourceLabel = "getWallpaperFile(system)",
                )
            }
        }.getOrElse { e ->
            Log.e(tag, "getWallpaperFile() threw: $e")
            null
        }
        if (activeFileBitmap != null) return activeFileBitmap

        // Attempt 2: WallpaperManager.drawable fallback. Clear WallpaperManager's in-process
        // drawable cache before and after so stale caches and full uncompressed bitmaps do not linger.
        return runCatching {
            runCatching { wm.forgetLoadedWallpaper() }
            try {
                val drawable = wm.drawable ?: run {
                    Log.e(tag, "getDrawable() null — likely live wallpaper")
                    return null
                }
                Log.d(tag, "wallpaper via getDrawable() — cropping to ${blurW}x$blurH (xOffset=$xOffset)")
                val bm = (drawable as? BitmapDrawable)?.bitmap
                if (bm != null && !bm.isRecycled) {
                    cropBitmapToViewport(
                        raw = bm,
                        targetW = blurW,
                        targetH = blurH,
                        xOffset = xOffset,
                        yOffset = yOffset,
                        wallpaperZoom = wallpaperZoom,
                        recycleSource = false,
                    )
                } else {
                    renderDrawableCropped(drawable, blurW, blurH, xOffset, yOffset, wallpaperZoom)
                }
            } finally {
                runCatching { wm.forgetLoadedWallpaper() }
            }
        }.getOrElse { e ->
            Log.e(tag, "getDrawable() threw: $e")
            null
        }
    }

    internal fun blurDimensions(targetW: Int, targetH: Int): Pair<Int, Int> {
        var bw = (targetW / BLUR_DOWNSCALE_FACTOR).coerceAtLeast(1)
        var bh = (targetH / BLUR_DOWNSCALE_FACTOR).coerceAtLeast(1)
        if (targetW > targetH && bw <= bh) bw = bh + 1
        if (targetH > targetW && bh <= bw) bh = bw + 1
        return bw to bh
    }

    internal fun blurCroppedBitmap(
        context: Context,
        src: Bitmap,
        blurIntensity: Int,
        tag: String,
    ): Bitmap? {
        val clamped = blurIntensity.coerceIn(10, 150)
        // Scale blur radius proportionally to BLUR_DOWNSCALE_FACTOR so the visual blur
        // strength when upscaled to the full viewport matches full-resolution blurring
        // while using ~1/16th the bitmap memory.
        val scaledIntensity = clamped / BLUR_DOWNSCALE_FACTOR.toFloat()
        val hokoRadius = min(scaledIntensity, 25f).roundToInt().coerceAtLeast(1)
        val sampleFactor = (scaledIntensity / 25f).coerceAtLeast(1f)

        val blurred: Bitmap? = runCatching<Bitmap?> {
            HokoBlur.with(context)
                .scheme(HokoBlur.SCHEME_NATIVE)
                .mode(HokoBlur.MODE_STACK)
                .radius(hokoRadius)
                .sampleFactor(sampleFactor)
                .forceCopy(false)
                .processor()
                .blur(src)
        }.getOrElse { e ->
            Log.e(tag, "HokoBlur threw: $e")
            null
        }

        if (blurred == null) {
            Log.e(tag, "HokoBlur returned null")
            src.recycle()
            return null
        }
        if (blurred !== src) src.recycle()

        Log.d(tag, "blur done — ${blurred.width}x${blurred.height} intensity=$blurIntensity")
        return blurred
    }

    private fun peekBounds(fd: FileDescriptor): Pair<Int, Int>? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(fd, null, opts)
            Os.lseek(fd, 0L, OsConstants.SEEK_SET)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                opts.outWidth to opts.outHeight
            } else {
                null
            }
        }.getOrNull()
    }

    private fun decodeFileDescriptorCropped(
        fd: FileDescriptor,
        targetW: Int,
        targetH: Int,
        xOffset: Float,
        yOffset: Float,
        wallpaperZoom: Float,
        tag: String,
        sourceLabel: String,
    ): Bitmap? {
        val opts = BitmapFactory.Options()
        val dims = peekBounds(fd)
        if (dims != null) {
            val (rawW, rawH) = dims
            val scale = max(targetW.toFloat() / rawW, targetH.toFloat() / rawH)
            val cropW = (targetW / scale).roundToInt().coerceIn(1, rawW)
            val cropH = (targetH / scale).roundToInt().coerceIn(1, rawH)
            var sampleSize = 1
            while (
                cropW / (sampleSize * 2) >= targetW &&
                cropH / (sampleSize * 2) >= targetH
            ) {
                sampleSize *= 2
            }
            opts.inSampleSize = sampleSize
        }

        val raw = BitmapFactory.decodeFileDescriptor(fd, null, opts)
        if (raw == null) {
            Log.e(tag, "decodeFileDescriptor($sourceLabel) returned null")
            return null
        }
        Log.d(
            tag,
            "wallpaper via $sourceLabel: ${raw.width}x${raw.height} → ${targetW}x$targetH (xOffset=$xOffset)",
        )
        return cropBitmapToViewport(
            raw = raw,
            targetW = targetW,
            targetH = targetH,
            xOffset = xOffset,
            yOffset = yOffset,
            wallpaperZoom = wallpaperZoom,
            recycleSource = true,
        )
    }

    /**
     * Crops, scales, pans, and applies system depth zoom to [raw] for [targetW] × [targetH]
     * using the exact same geometry as Android's `ImageWallpaper` and [HomeBackdrop].
     */
    private fun cropBitmapToViewport(
        raw: Bitmap,
        targetW: Int,
        targetH: Int,
        xOffset: Float,
        yOffset: Float,
        wallpaperZoom: Float,
        recycleSource: Boolean,
    ): Bitmap {
        val rawW = raw.width.toFloat()
        val rawH = raw.height.toFloat()
        val baseScale = max(targetW / rawW, targetH / rawH)
        val fullW = max(targetW.toFloat(), rawW * baseScale)
        val fullH = max(targetH.toFloat(), rawH * baseScale)
        val tx = -xOffset.coerceIn(0f, 1f) * (fullW - targetW)
        val ty = (targetH - fullH) * yOffset.coerceIn(0f, 1f)
        val maxScale = maxWallpaperScale
        val zoomScale = maxScale + (1f - maxScale) * wallpaperZoom.coerceIn(0f, 1f)

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.save()
        canvas.scale(zoomScale, zoomScale, targetW / 2f, targetH / 2f)
        canvas.translate(tx, ty)
        canvas.drawBitmap(raw, null, RectF(0f, 0f, fullW, fullH), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        if (recycleSource) {
            raw.recycle()
        }
        return out
    }

    private fun renderDrawableCropped(
        drawable: android.graphics.drawable.Drawable,
        targetW: Int,
        targetH: Int,
        xOffset: Float,
        yOffset: Float,
        wallpaperZoom: Float,
    ): Bitmap {
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val dw = drawable.intrinsicWidth.toFloat()
        val dh = drawable.intrinsicHeight.toFloat()
        val maxScale = maxWallpaperScale
        val zoomScale = maxScale + (1f - maxScale) * wallpaperZoom.coerceIn(0f, 1f)
        canvas.save()
        canvas.scale(zoomScale, zoomScale, targetW / 2f, targetH / 2f)
        if (dw > 0f && dh > 0f) {
            val baseScale = max(targetW / dw, targetH / dh)
            val fullW = max(targetW.toFloat(), dw * baseScale)
            val fullH = max(targetH.toFloat(), dh * baseScale)
            val tx = -xOffset.coerceIn(0f, 1f) * (fullW - targetW)
            val ty = (targetH - fullH) * yOffset.coerceIn(0f, 1f)
            canvas.translate(tx, ty)
            drawable.setBounds(0, 0, fullW.roundToInt(), fullH.roundToInt())
        } else {
            drawable.setBounds(0, 0, targetW, targetH)
        }
        drawable.draw(canvas)
        canvas.restore()
        return out
    }

    private fun quantizeOffset(offset: Float): Int = (offset.coerceIn(0f, 1f) * 100f).roundToInt()

    /**
     * Returns window bounds aligned with [orientation] so transient pre-rotation
     * `WindowMetrics` reads during `onConfigurationChanged` never return inverted dimensions.
     */
    @JvmStatic
    fun screenBoundsForOrientation(context: Context, orientation: Int): Rect {
        val bounds = screenBounds(context)
        val w = bounds.width()
        val h = bounds.height()
        return when {
            orientation == Configuration.ORIENTATION_LANDSCAPE && w < h -> Rect(0, 0, h, w)
            orientation == Configuration.ORIENTATION_PORTRAIT && w > h -> Rect(0, 0, h, w)
            else -> Rect(0, 0, w, h)
        }
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun displayRotation(context: Context): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val rotation = runCatching { context.display?.rotation }.getOrNull()
            if (rotation != null) return rotation
        }
        return runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.defaultDisplay.rotation
        }.getOrDefault(Surface.ROTATION_0)
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun screenBounds(context: Context): Rect {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }
}
