package app.lawnchair.icons.iconpack

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import app.lawnchair.icons.CustomAdaptiveIconDrawable
import app.lawnchair.icons.ExtendedBitmapDrawable
import app.lawnchair.icons.picker.IconEntry
import app.lawnchair.icons.picker.IconPickerItem
import app.lawnchair.icons.picker.IconType
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Spec parsed from [IconEntry.name] / [IconPickerItem.drawableName] for custom image icons.
 */
data class CustomImageSpec(
    val fileName: String,
    val fitShape: Boolean = true,
)

/**
 * Pure transform parameters shared between the Compose crop editor preview and bitmap export,
 * guaranteeing pixel-for-pixel consistency between preview and saved icon.
 *
 * [panX] and [panY] are normalized offsets in units of the square crop viewport side length
 * (e.g., `panX = 0.25f` shifts the image right by 25% of the crop box width).
 */
data class CustomIconCropTransform(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationDegrees: Int = 0,
    val fitShape: Boolean = true,
)

/**
 * Manages storage, decoding, cropping, and drawable loading for user-picked custom image icons,
 * as well as synthetic [ComponentKey]s for custom folder, shortcut, and PWA overrides.
 */
object CustomImageIconHelper {
    private const val TAG = "CustomImageIconHelper"

    const val CUSTOM_IMAGE_PACK_PACKAGE = "app.lawnchair.custom_image"
    const val FOLDER_OVERRIDE_PACKAGE = "app.lawnchair.folder"
    const val WEBAPP_OVERRIDE_PACKAGE = "app.lawnchair.webapp"
    const val SHORTCUT_OVERRIDE_PACKAGE = "app.lawnchair.shortcut"

    private const val FOLDER_CLASS_PREFIX = "folder_"
    private const val WEBAPP_CLASS_PREFIX = "webapp_"
    private const val DEEP_SHORTCUT_CLASS_PREFIX = "deep_"
    private const val LEGACY_SHORTCUT_CLASS_PREFIX = "legacy_"
    private const val CUSTOM_ICONS_DIR = "custom_icons"
    private const val SHAPE_DISABLED_SUFFIX = "|shape=0"

    /**
     * Adaptive icons use a 108dp canvas with an inner 72dp visible viewport (1/6 inset per side).
     * 1080px = 108 * 10 -> inner visible square is 720px, outer bleed margin is 180px on each side,
     * keeping custom images sharp even when enlarged to a 2x2 workspace folder on high-DPI displays.
     */
    const val ADAPTIVE_OUTPUT_SIZE = 1080
    const val ADAPTIVE_VISIBLE_SIZE = 720f
    const val PLAIN_OUTPUT_SIZE = 768

    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 5f

    private const val MAX_EDITOR_DECODE_DIMENSION = 2048

    @JvmStatic
    fun folderOverrideKey(folderId: Int): ComponentKey = ComponentKey(
        ComponentName(FOLDER_OVERRIDE_PACKAGE, "$FOLDER_CLASS_PREFIX$folderId"),
        Process.myUserHandle(),
    )

    @JvmStatic
    fun isFolderOverrideKey(key: ComponentKey): Boolean = key.componentName.packageName == FOLDER_OVERRIDE_PACKAGE

    @JvmStatic
    fun extractFolderId(key: ComponentKey): Int? {
        if (!isFolderOverrideKey(key)) return null
        return key.componentName.className.removePrefix(FOLDER_CLASS_PREFIX).toIntOrNull()
    }

    @JvmStatic
    fun webAppId(sourcePackage: String, shortcutId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$sourcePackage\u0000$shortcutId".toByteArray(Charsets.UTF_8))
        return buildString(32) {
            for (i in 0 until 16) {
                append("%02x".format(Locale.ROOT, digest[i]))
            }
        }
    }

    @JvmStatic
    fun webAppOverrideKey(webAppId: String, user: UserHandle): ComponentKey = ComponentKey(
        ComponentName(WEBAPP_OVERRIDE_PACKAGE, "$WEBAPP_CLASS_PREFIX$webAppId"),
        user,
    )

    @JvmStatic
    fun webAppOverrideKey(
        sourcePackage: String,
        shortcutId: String,
        user: UserHandle,
    ): ComponentKey = webAppOverrideKey(webAppId(sourcePackage, shortcutId), user)

    @JvmStatic
    fun deepShortcutOverrideKey(
        sourcePackage: String,
        shortcutId: String,
        user: UserHandle,
    ): ComponentKey {
        val hash = webAppId(sourcePackage, shortcutId)
        return ComponentKey(
            ComponentName(SHORTCUT_OVERRIDE_PACKAGE, "$DEEP_SHORTCUT_CLASS_PREFIX$hash"),
            user,
        )
    }

    @JvmStatic
    fun legacyShortcutOverrideKey(itemId: Int, user: UserHandle): ComponentKey = ComponentKey(
        ComponentName(SHORTCUT_OVERRIDE_PACKAGE, "$LEGACY_SHORTCUT_CLASS_PREFIX$itemId"),
        user,
    )

    @JvmStatic
    fun isWebAppKey(key: ComponentKey): Boolean = key.componentName.packageName == WEBAPP_OVERRIDE_PACKAGE

    @JvmStatic
    fun isShortcutOverrideKey(key: ComponentKey): Boolean = key.componentName.packageName == SHORTCUT_OVERRIDE_PACKAGE

    @JvmStatic
    fun isCustomNonAppKey(key: ComponentKey): Boolean = isWebAppKey(key) || isShortcutOverrideKey(key)

    @JvmStatic
    fun extractWebAppId(key: ComponentKey): String? {
        if (!isWebAppKey(key)) return null
        val className = key.componentName.className
        return if (className.startsWith(WEBAPP_CLASS_PREFIX)) {
            className.removePrefix(WEBAPP_CLASS_PREFIX).takeIf { it.isNotEmpty() }
        } else {
            null
        }
    }

    @JvmStatic
    fun extractLegacyShortcutId(key: ComponentKey): Int? {
        if (!isShortcutOverrideKey(key)) return null
        val className = key.componentName.className
        return if (className.startsWith(LEGACY_SHORTCUT_CLASS_PREFIX)) {
            className.removePrefix(LEGACY_SHORTCUT_CLASS_PREFIX).toIntOrNull()
        } else {
            null
        }
    }

    @JvmStatic
    fun isCustomImagePack(packPackageName: String): Boolean = packPackageName == CUSTOM_IMAGE_PACK_PACKAGE

    fun encodeSpec(fileName: String, fitShape: Boolean): String {
        val safeName = sanitizeFileName(fileName)
        return if (fitShape) safeName else "$safeName$SHAPE_DISABLED_SUFFIX"
    }

    fun decodeSpec(raw: String): CustomImageSpec {
        val fitShape = !raw.endsWith(SHAPE_DISABLED_SUFFIX)
        val rawName = if (fitShape) raw else raw.removeSuffix(SHAPE_DISABLED_SUFFIX)
        return CustomImageSpec(
            fileName = sanitizeFileName(rawName),
            fitShape = fitShape,
        )
    }

    internal fun sanitizeFileName(name: String): String {
        return name.substringAfterLast('/').substringAfterLast('\\')
    }

    fun getStorageDir(context: Context): File {
        return File(context.filesDir, CUSTOM_ICONS_DIR).apply {
            if (!exists()) mkdirs()
        }
    }

    fun resolveIconFile(context: Context, rawSpec: String): File? {
        val spec = decodeSpec(rawSpec)
        if (spec.fileName.isBlank()) return null
        val file = File(getStorageDir(context), spec.fileName)
        return if (file.exists() && file.isFile) file else null
    }

    /**
     * Loads a custom image [IconEntry] as a [Drawable]:
     * - When `fitShape == true`: wraps the 540x540 adaptive-bleed bitmap in
     *   [CustomAdaptiveIconDrawable] as an opaque background layer so the launcher masks the inner
     *   360x360 region (matching the user's crop box 1:1) to the active icon shape.
     * - When `fitShape == false`: returns an [ExtendedBitmapDrawable] with `isFromIconPack = true`
     *   so transparent PNGs stay unclipped without forced white adaptive boxing.
     */
    fun loadDrawable(context: Context, entry: IconEntry): Drawable? {
        if (!isCustomImagePack(entry.packPackageName)) return null
        val spec = decodeSpec(entry.name)
        val file = resolveIconFile(context, entry.name) ?: return null
        val bitmap = try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to decode custom icon file: ${file.name}", t)
            null
        } ?: return null

        val res = context.resources
        return if (spec.fitShape) {
            val bg = BitmapDrawable(res, bitmap).apply { isFilterBitmap = true }
            CustomAdaptiveIconDrawable(bg, null, null)
        } else {
            ExtendedBitmapDrawable(res, bitmap, isFromIconPack = true).apply {
                isFilterBitmap = true
            }
        }
    }

    fun deleteIconFile(context: Context, item: IconPickerItem?) {
        if (item == null || !isCustomImagePack(item.packPackageName)) return
        val file = resolveIconFile(context, item.drawableName) ?: return
        try {
            file.delete()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to delete custom icon file: ${file.name}", t)
        }
    }

    fun deleteAllIconFiles(context: Context) {
        val dir = File(context.filesDir, CUSTOM_ICONS_DIR)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            try {
                file.delete()
            } catch (_: Throwable) {
                // Best-effort cleanup
            }
        }
    }

    /**
     * Decodes a user-selected image [Uri] at a bounded resolution and applies its EXIF orientation
     * so camera photos always appear upright in the crop editor.
     */
    fun decodeBitmapForEditor(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to read bounds for $uri", t)
            return null
        }

        val rawWidth = bounds.outWidth
        val rawHeight = bounds.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) return null

        var sampleSize = 1
        while (
            rawWidth / (sampleSize * 2) >= MAX_EDITOR_DECODE_DIMENSION ||
            rawHeight / (sampleSize * 2) >= MAX_EDITOR_DECODE_DIMENSION
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to decode bitmap for $uri", t)
            null
        } ?: return null

        val orientation = try {
            resolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        return applyExifOrientation(decoded, orientation)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)

            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)

            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)

            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return bitmap
        }
        return try {
            val transformed = Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                matrix,
                true,
            )
            if (transformed != bitmap) {
                bitmap.recycle()
            }
            transformed
        } catch (_: Throwable) {
            bitmap
        }
    }

    /**
     * Returns effective `(width, height)` after applying a 0/90/180/270-degree rotation.
     */
    fun rotatedDimensions(srcWidth: Int, srcHeight: Int, rotationDegrees: Int): Pair<Float, Float> {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return if (normalized == 90 || normalized == 270) {
            srcHeight.toFloat() to srcWidth.toFloat()
        } else {
            srcWidth.toFloat() to srcHeight.toFloat()
        }
    }

    /**
     * Computes the base scale factor (image px -> normalized crop-box units of side `1.0`)
     * at `zoom = 1f`.
     * - `fitShape == true`: fills the entire crop box (crop-cover).
     * - `fitShape == false`: fits the entire image inside the crop box (contain), ideal for
     *   non-square transparent PNG logos/stickers.
     */
    fun baseScaleNormalized(
        rotatedWidth: Float,
        rotatedHeight: Float,
        fitShape: Boolean,
    ): Float {
        if (rotatedWidth <= 0f || rotatedHeight <= 0f) return 1f
        return if (fitShape) {
            1f / min(rotatedWidth, rotatedHeight)
        } else {
            1f / max(rotatedWidth, rotatedHeight)
        }
    }

    /**
     * Clamps `(panX, panY)` in normalized crop-box units so the image never detaches outside
     * the crop viewport (when larger than the crop box) or drifts outside center bounds (when
     * smaller than the crop box in transparent-fit mode).
     */
    fun clampPan(
        srcWidth: Int,
        srcHeight: Int,
        transform: CustomIconCropTransform,
    ): Pair<Float, Float> {
        val (rotW, rotH) = rotatedDimensions(srcWidth, srcHeight, transform.rotationDegrees)
        val zoom = transform.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val scale = baseScaleNormalized(rotW, rotH, transform.fitShape) * zoom
        val drawnW = rotW * scale
        val drawnH = rotH * scale

        val maxPanX = if (transform.fitShape) {
            max(0f, (drawnW - 1f) / 2f)
        } else {
            max(0.5f - min(0.5f, drawnW / 2f), max(0f, (drawnW - 1f) / 2f))
        }
        val maxPanY = if (transform.fitShape) {
            max(0f, (drawnH - 1f) / 2f)
        } else {
            max(0.5f - min(0.5f, drawnH / 2f), max(0f, (drawnH - 1f) / 2f))
        }

        return transform.panX.coerceIn(-maxPanX, maxPanX) to
            transform.panY.coerceIn(-maxPanY, maxPanY)
    }

    /**
     * Downscales [source] to at most [maxDimension]px on its longest side for lightweight
     * interactive pan/zoom rendering on older GPUs while keeping [source] intact for export.
     * Returns [source] itself when already within [maxDimension].
     */
    fun createPreviewBitmap(source: Bitmap, maxDimension: Int = 1024): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxDimension || longest <= 0) return source
        val scale = maxDimension.toFloat() / longest.toFloat()
        val dstW = max(1, (source.width * scale).toInt())
        val dstH = max(1, (source.height * scale).toInt())
        return try {
            Bitmap.createScaledBitmap(source, dstW, dstH, true)
        } catch (_: Throwable) {
            source
        }
    }

    /**
     * Builds the [Matrix] mapping `(0..srcWidth, 0..srcHeight)` onto a destination canvas of size
     * `(canvasWidth, canvasHeight)` where the visible crop square has side [cropViewportSize]
     * centered at `(canvasWidth / 2f, canvasHeight / 2f)`.
     */
    fun computeDrawMatrix(
        srcWidth: Int,
        srcHeight: Int,
        transform: CustomIconCropTransform,
        canvasWidth: Float,
        canvasHeight: Float,
        cropViewportSize: Float,
        outMatrix: Matrix = Matrix(),
    ): Matrix {
        val (rotW, rotH) = rotatedDimensions(srcWidth, srcHeight, transform.rotationDegrees)
        val zoom = transform.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val scale = baseScaleNormalized(rotW, rotH, transform.fitShape) * zoom * cropViewportSize
        val (clampedX, clampedY) = clampPan(srcWidth, srcHeight, transform)

        return outMatrix.apply {
            reset()
            // Move source center to origin
            postTranslate(-srcWidth / 2f, -srcHeight / 2f)
            // Rotate around center
            val normRot = ((transform.rotationDegrees % 360) + 360) % 360
            if (normRot != 0) {
                postRotate(normRot.toFloat())
            }
            // Scale to destination crop viewport
            postScale(scale, scale)
            // Position at canvas center + normalized pan
            postTranslate(
                canvasWidth / 2f + clampedX * cropViewportSize,
                canvasHeight / 2f + clampedY * cropViewportSize,
            )
        }
    }

    /**
     * Renders the cropped icon bitmap according to [transform] without touching disk.
     */
    fun renderCroppedBitmap(
        source: Bitmap,
        transform: CustomIconCropTransform,
    ): Bitmap {
        val outputSize = if (transform.fitShape) ADAPTIVE_OUTPUT_SIZE else PLAIN_OUTPUT_SIZE
        val cropViewport = if (transform.fitShape) ADAPTIVE_VISIBLE_SIZE else PLAIN_OUTPUT_SIZE.toFloat()
        val output = createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val matrix = computeDrawMatrix(
            srcWidth = source.width,
            srcHeight = source.height,
            transform = transform,
            canvasWidth = outputSize.toFloat(),
            canvasHeight = outputSize.toFloat(),
            cropViewportSize = cropViewport,
        )

        if (transform.fitShape) {
            // Fill the adaptive 18dp bleed margin seamlessly by clamping edge pixels when the
            // source is opaque, so adaptive bounce/parallax never reveals dark/white seams.
            val hasEdgeAlpha = hasTransparentCorners(source)
            if (!hasEdgeAlpha) {
                val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shader.setLocalMatrix(matrix)
                val bleedPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    this.shader = shader
                }
                canvas.drawRect(0f, 0f, outputSize.toFloat(), outputSize.toFloat(), bleedPaint)
            }
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    /**
     * Renders [source] with [transform], writes it as a PNG into internal storage, and returns an
     * [IconPickerItem] ready for [app.lawnchair.data.iconoverride.IconOverrideRepository].
     */
    fun renderAndSaveCroppedIcon(
        context: Context,
        source: Bitmap,
        transform: CustomIconCropTransform,
    ): IconPickerItem? {
        val cropped = renderCroppedBitmap(source, transform)
        val fileName = "icon_${UUID.randomUUID()}.png"
        val targetFile = File(getStorageDir(context), fileName)
        return try {
            FileOutputStream(targetFile).use { out ->
                check(cropped.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    "Bitmap.compress returned false"
                }
            }
            IconPickerItem(
                packPackageName = CUSTOM_IMAGE_PACK_PACKAGE,
                drawableName = encodeSpec(fileName, transform.fitShape),
                label = context.getString(R.string.custom_image_icon_label),
                type = IconType.Normal,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to save custom icon PNG", t)
            targetFile.delete()
            null
        } finally {
            cropped.recycle()
        }
    }

    private fun hasTransparentCorners(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha() || bitmap.width <= 0 || bitmap.height <= 0) return false
        val lastX = bitmap.width - 1
        val lastY = bitmap.height - 1
        return Color.alpha(bitmap.getPixel(0, 0)) < 250 ||
            Color.alpha(bitmap.getPixel(lastX, 0)) < 250 ||
            Color.alpha(bitmap.getPixel(0, lastY)) < 250 ||
            Color.alpha(bitmap.getPixel(lastX, lastY)) < 250
    }
}
