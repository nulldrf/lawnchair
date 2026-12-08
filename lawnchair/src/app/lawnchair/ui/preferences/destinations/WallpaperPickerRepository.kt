package app.lawnchair.ui.preferences.destinations

import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.service.wallpaper.WallpaperService as AndroidWallpaperService
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.util.decodeSampledBitmapFromFile
import com.android.launcher3.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

const val RECENT_BUCKET_ID = "__lawnchair_recent__"
private const val TAG = "WallpaperPickerRepo"
private const val MAX_FOLDER_SCAN_ROWS = 5000

@OptIn(ExperimentalCoroutinesApi::class)
private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(3)

private val thumbnailCache = LruCache<String, ImageBitmap>(180)

fun getCachedImageBitmap(key: String): ImageBitmap? = thumbnailCache.get(key)

fun clearThumbnailCache() {
    thumbnailCache.evictAll()
}

fun mediaThumbnailCacheKey(uri: Uri, reqWidth: Int, reqHeight: Int): String = "m:${uri}_${reqWidth}x$reqHeight"

fun fileThumbnailCacheKey(path: String, reqWidth: Int, reqHeight: Int): String = "f:${path}_${reqWidth}x$reqHeight"

data class GalleryAppInfo(
    val packageName: String?,
    val label: String,
    val icon: ImageBitmap?,
    val isDefault: Boolean,
)

data class MediaFolder(
    val bucketId: String,
    val name: String,
    val previewUris: List<Uri>,
    val imageCount: Int,
)

data class LiveWallpaperItem(
    val componentName: ComponentName,
    val label: String,
    val thumbnail: ImageBitmap?,
)

private val EXCLUDED_PICKER_PACKAGES = setOf(
    "com.android.providers.media",
    "com.android.providers.media.module",
    "com.google.android.providers.media.module",
    "com.android.documentsui",
    "com.google.android.documentsui",
)

suspend fun loadGalleryApps(context: Context, iconSizePx: Int): List<GalleryAppInfo> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val selfPkg = context.packageName
    val safeIconSize = iconSizePx.coerceIn(32, 128)

    val categoryIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
    val pickIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)

    val defaultPkg = pm.resolveActivity(categoryIntent, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName
        ?.takeIf { it != "android" && it != selfPkg && it !in EXCLUDED_PICKER_PACKAGES }
        ?: pm.resolveActivity(pickIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" && it != selfPkg && it !in EXCLUDED_PICKER_PACKAGES }

    val seen = LinkedHashMap<String, GalleryAppInfo>()

    fun addResolveInfos(intent: Intent) {
        val matches = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        for (ri in matches) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || pkg in EXCLUDED_PICKER_PACKAGES || seen.containsKey(pkg)) continue
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() }
                ?: ri.loadLabel(pm).toString()
            val iconBitmap = runCatching {
                val drawable = appInfo?.let { pm.getApplicationIcon(it) } ?: ri.loadIcon(pm)
                drawable.toBitmap(safeIconSize, safeIconSize).asImageBitmap()
            }.getOrNull()
            seen[pkg] = GalleryAppInfo(
                packageName = pkg,
                label = label,
                icon = iconBitmap,
                isDefault = pkg == defaultPkg,
            )
        }
    }

    addResolveInfos(categoryIntent)
    addResolveInfos(pickIntent)

    val sorted = seen.values.sortedWith(
        compareByDescending<GalleryAppInfo> { it.isDefault }
            .thenBy { it.label.lowercase() },
    )

    if (sorted.isNotEmpty()) {
        sorted
    } else {
        listOf(
            GalleryAppInfo(
                packageName = null,
                label = context.getString(R.string.wallpaper_picker_gallery),
                icon = null,
                isDefault = true,
            ),
        )
    }
}

suspend fun loadMediaFolders(context: Context, recentLabel: String): List<MediaFolder> = withContext(Dispatchers.IO) {
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.BUCKET_ID,
        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
    )
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

    val recentPreviews = ArrayList<Uri>(4)
    var totalCount = 0

    class BucketAcc(val name: String) {
        val previews = ArrayList<Uri>(4)
        var count = 0
    }

    val buckets = LinkedHashMap<String, BucketAcc>()

    runCatching {
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val bucketIdCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val bucketNameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)

            var scanned = 0
            while (cursor.moveToNext() && scanned < MAX_FOLDER_SCAN_ROWS) {
                scanned++
                totalCount++

                val bucketId = cursor.getString(bucketIdCol)
                val acc = if (bucketId != null) {
                    buckets.getOrPut(bucketId) {
                        val name = cursor.getString(bucketNameCol)?.takeIf { it.isNotBlank() } ?: recentLabel
                        BucketAcc(name)
                    }
                } else {
                    null
                }
                acc?.count = (acc?.count ?: 0) + 1

                val needRecent = recentPreviews.size < 4
                val needBucket = acc != null && acc.previews.size < 4
                if (needRecent || needBucket) {
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(idCol),
                    )
                    if (needRecent) recentPreviews.add(uri)
                    if (needBucket) acc.previews.add(uri)
                }
            }
        }
    }.onFailure {
        Log.d(TAG, "Unable to query MediaStore folders: ${it.message}")
    }

    if (totalCount == 0) return@withContext emptyList()

    buildList {
        add(
            MediaFolder(
                bucketId = RECENT_BUCKET_ID,
                name = recentLabel,
                previewUris = recentPreviews,
                imageCount = totalCount,
            ),
        )
        for ((bucketId, acc) in buckets) {
            if (acc.previews.isNotEmpty()) {
                add(
                    MediaFolder(
                        bucketId = bucketId,
                        name = acc.name,
                        previewUris = acc.previews,
                        imageCount = acc.count,
                    ),
                )
            }
        }
    }
}

suspend fun loadFolderImages(
    context: Context,
    bucketId: String,
    limit: Int = 300,
): List<Uri> = withContext(Dispatchers.IO) {
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val selection = if (bucketId == RECENT_BUCKET_ID) null else "${MediaStore.Images.Media.BUCKET_ID} = ?"
    val selectionArgs = if (bucketId == RECENT_BUCKET_ID) null else arrayOf(bucketId)
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

    val result = ArrayList<Uri>()
    runCatching {
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idCol)
                result.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))
            }
        }
    }.onFailure {
        Log.d(TAG, "Unable to query folder images: ${it.message}")
    }
    result
}

suspend fun loadLiveWallpapers(
    context: Context,
    thumbWidthPx: Int,
    thumbHeightPx: Int,
): List<LiveWallpaperItem> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val safeW = thumbWidthPx.coerceIn(64, 320)
    val safeH = thumbHeightPx.coerceIn(64, 512)
    val services = runCatching {
        pm.queryIntentServices(
            Intent(AndroidWallpaperService.SERVICE_INTERFACE),
            PackageManager.GET_META_DATA,
        )
    }.getOrDefault(emptyList())

    services.mapNotNull { resolveInfo ->
        runCatching {
            val info = WallpaperInfo(context, resolveInfo)
            val drawable = runCatching { info.loadThumbnail(pm) }.getOrNull()
                ?: runCatching { info.loadIcon(pm) }.getOrNull()
            val thumbnail = drawable?.let {
                runCatching { it.toBitmap(safeW, safeH).asImageBitmap() }.getOrNull()
            }
            val label = runCatching { info.loadLabel(pm).toString() }
                .getOrDefault(resolveInfo.loadLabel(pm).toString())
            LiveWallpaperItem(
                componentName = info.component,
                label = label,
                thumbnail = thumbnail,
            )
        }.getOrNull()
    }.sortedBy { it.label.lowercase() }
}

suspend fun decodeMediaThumbnailCached(
    context: Context,
    uri: Uri,
    reqWidth: Int,
    reqHeight: Int,
): ImageBitmap? {
    val key = mediaThumbnailCacheKey(uri, reqWidth, reqHeight)
    thumbnailCache.get(key)?.let { return it }

    return withContext(thumbnailDispatcher) {
        thumbnailCache.get(key)?.let { return@withContext it }
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(reqWidth, reqHeight), null)
            }.getOrNull()
        } else {
            null
        } ?: runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var inSampleSize = 1
            while (bounds.outHeight / (inSampleSize * 2) >= reqHeight &&
                bounds.outWidth / (inSampleSize * 2) >= reqWidth
            ) {
                inSampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()

        bitmap?.asImageBitmap()?.also { thumbnailCache.put(key, it) }
    }
}

suspend fun decodeFileThumbnailCached(
    path: String,
    reqWidth: Int,
    reqHeight: Int,
): ImageBitmap? {
    val key = fileThumbnailCacheKey(path, reqWidth, reqHeight)
    thumbnailCache.get(key)?.let { return it }

    return withContext(thumbnailDispatcher) {
        thumbnailCache.get(key)?.let { return@withContext it }
        val bitmap = decodeSampledBitmapFromFile(path, reqWidth, reqHeight)
            ?: BitmapFactory.decodeFile(path)
        bitmap?.asImageBitmap()?.also { thumbnailCache.put(key, it) }
    }
}

fun createGalleryPickIntent(context: Context, packageName: String?): Intent {
    val pm = context.packageManager
    if (packageName != null) {
        val pick = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            .setPackage(packageName)
        if (pick.resolveActivity(pm) != null) return pick

        val getContent = Intent(Intent.ACTION_GET_CONTENT)
            .setType("image/*")
            .setPackage(packageName)
        if (getContent.resolveActivity(pm) != null) return getContent
    }
    return Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
}

fun launchCropAndSetWallpaper(
    context: Context,
    uri: Uri,
    preferredPackage: String? = null,
) {
    val pm = context.packageManager
    val wallpaperManager = WallpaperManager.getInstance(context)

    val cropIntent = runCatching {
        wallpaperManager.getCropAndSetWallpaperIntent(uri)
    }.getOrNull()

    if (cropIntent != null) {
        cropIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (preferredPackage != null) {
            val targeted = Intent(cropIntent).setPackage(preferredPackage)
            if (targeted.resolveActivity(pm) != null) {
                runCatching {
                    context.startActivity(targeted)
                    return
                }
            }
        }
        if (runCatching { context.startActivity(cropIntent) }.isSuccess) return
    }

    val attachIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
        setDataAndType(uri, "image/*")
        putExtra("mimeType", "image/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (preferredPackage != null) {
        val targeted = Intent(attachIntent).setPackage(preferredPackage)
        if (targeted.resolveActivity(pm) != null && runCatching { context.startActivity(targeted) }.isSuccess) {
            return
        }
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(attachIntent, context.getString(R.string.wallpaper_picker_apply_title)),
        )
    }
}

fun launchLiveWallpaperPreview(context: Context, componentName: ComponentName) {
    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
        putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, componentName)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { launchLiveWallpaperChooser(context) }
}

fun launchLiveWallpaperChooser(context: Context) {
    val intent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
    runCatching { context.startActivity(intent) }
}

fun launchMoreWallpapersChooser(context: Context) {
    val base = Intent(Intent.ACTION_SET_WALLPAPER)
    val chooser = Intent.createChooser(base, context.getString(R.string.wallpapers))
    runCatching { context.startActivity(chooser) }
}
