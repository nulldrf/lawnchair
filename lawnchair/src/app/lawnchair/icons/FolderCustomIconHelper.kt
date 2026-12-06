package app.lawnchair.icons

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.Log
import android.util.LruCache
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.icons.iconpack.IconPackProvider
import app.lawnchair.icons.picker.IconPickerItem
import app.lawnchair.icons.picker.IconType
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.R
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.FastBitmapDrawable
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.util.Executors
import java.util.Calendar
import java.util.function.Consumer

/**
 * Resolves and caches custom icon overrides (from icon packs or user-picked custom images)
 * applied to home-screen and dock folders via [IconOverrideRepository].
 */
object FolderCustomIconHelper {
    private const val TAG = "FolderCustomIconHelper"
    private const val MAX_CACHED_FOLDER_ICONS = 32

    data class FolderPreviewSnapshot(
        val previewDrawables: List<Drawable>,
        val coverDrawable: Drawable?,
        val isCoverMode: Boolean,
        val bgColor: Int? = null,
    )

    private val bitmapInfoCache = LruCache<String, BitmapInfo>(MAX_CACHED_FOLDER_ICONS)
    private val previewSnapshotCache = LruCache<Int, FolderPreviewSnapshot>(8)

    fun cacheFolderPreview(
        folderId: Int,
        previewDrawables: List<Drawable>,
        coverDrawable: Drawable?,
        isCoverMode: Boolean,
        bgColor: Int? = null,
    ) {
        if (folderId < 0) return
        previewSnapshotCache.put(
            folderId,
            FolderPreviewSnapshot(
                previewDrawables = previewDrawables,
                coverDrawable = coverDrawable,
                isCoverMode = isCoverMode,
                bgColor = bgColor,
            ),
        )
    }

    fun getCachedFolderPreview(folderId: Int): FolderPreviewSnapshot? {
        if (folderId < 0) return null
        return previewSnapshotCache.get(folderId)
    }

    @JvmStatic
    fun hasCustomIcon(context: Context, folderId: Int): Boolean {
        if (folderId < 0) return false
        return getOverrideItem(context, folderId) != null
    }

    @JvmStatic
    fun getOverrideItem(context: Context, folderId: Int): IconPickerItem? {
        if (folderId < 0) return null
        val key = CustomImageIconHelper.folderOverrideKey(folderId)
        return IconOverrideRepository.INSTANCE.get(context).overridesMap[key]
    }

    @JvmStatic
    fun invalidateCache() {
        bitmapInfoCache.evictAll()
    }

    /**
     * Returns a human-readable subtitle describing the active custom folder icon,
     * or `null` if the folder uses the default folder icon.
     */
    fun describeOverride(context: Context, folderId: Int): String? {
        val item = getOverrideItem(context, folderId) ?: return null
        return when {
            CustomImageIconHelper.isCustomImagePack(item.packPackageName) ->
                context.getString(R.string.custom_image_icon_label)

            item.packPackageName.isEmpty() ->
                context.getString(R.string.system_icons)

            else -> {
                try {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(item.packPackageName, 0)).toString()
                } catch (_: Throwable) {
                    item.label.ifBlank { item.packPackageName }
                }
            }
        }
    }

    /**
     * Resolves the raw [Drawable] for a folder's custom icon override.
     * Safe to invoke from a background thread (may decode PNG or load icon-pack resources).
     */
    @JvmStatic
    @JvmOverloads
    fun resolveFullDrawable(
        context: Context,
        folderId: Int,
        iconDpi: Int = LauncherAppState.getIDP(context).fillResIconDpi,
    ): Drawable? {
        val item = getOverrideItem(context, folderId) ?: return null
        return resolveItemDrawable(context, item, iconDpi)
    }

    private fun resolveItemDrawable(
        context: Context,
        item: IconPickerItem,
        iconDpi: Int = LauncherAppState.getIDP(context).fillResIconDpi,
    ): Drawable? {
        val iconPackProvider = IconPackProvider.INSTANCE.get(context)
        var entry = item.toIconEntry()
        if (entry.type == IconType.Calendar) {
            val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH) - 1
            entry = entry.resolveDynamicCalendar(day)
        }
        return try {
            iconPackProvider.getDrawable(entry, iconDpi, Process.myUserHandle())
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to resolve custom folder icon drawable for $item", t)
            null
        }
    }

    private fun buildCacheKey(context: Context, item: IconPickerItem): String {
        val iconState = ThemeManager.INSTANCE.get(context).iconState.toUniqueId()
        val themed = PreferenceManager2.getInstance(context).themedIcons.firstCached()
        val forceMono = themed && PreferenceManager2.getInstance(context).forceIconMonochrome.firstCached()
        val daySuffix = if (item.type == IconType.Calendar) {
            "_d${Calendar.getInstance().get(Calendar.DAY_OF_MONTH)}"
        } else {
            ""
        }
        return "${item.packPackageName}/${item.drawableName}/${item.type}$daySuffix|$iconState|t=$themed|fm=$forceMono"
    }

    private fun creationFlags(context: Context): Int {
        val shouldTheme = PreferenceManager2.getInstance(context).themedIcons.firstCached()
        return if (shouldTheme) BitmapInfo.FLAG_THEMED else 0
    }

    /**
     * Synchronously returns a [FastBitmapDrawable] if already present in the in-memory cache.
     * Returns `null` on a cache miss so the caller can request an async load without blocking UI.
     */
    @JvmStatic
    fun getCachedFastBitmapDrawable(context: Context, folderId: Int): FastBitmapDrawable? {
        val item = getOverrideItem(context, folderId) ?: return null
        val key = buildCacheKey(context, item)
        val cached = bitmapInfoCache.get(key) ?: return null
        return cached.newIcon(context, creationFlags(context))
    }

    /**
     * Resolves and caches the shaped/themed [BitmapInfo] for a folder's custom icon on the
     * worker thread and delivers a ready-to-draw [FastBitmapDrawable] on the main thread.
     */
    @JvmStatic
    fun loadFastBitmapDrawableAsync(
        context: Context,
        folderId: Int,
        onLoaded: Consumer<FastBitmapDrawable?>,
    ) {
        val appContext = context.applicationContext
        val item = getOverrideItem(appContext, folderId)
        if (item == null) {
            onLoaded.accept(null)
            return
        }
        val cacheKey = buildCacheKey(appContext, item)
        bitmapInfoCache.get(cacheKey)?.let { cached ->
            onLoaded.accept(cached.newIcon(context, creationFlags(appContext)))
            return
        }

        Executors.MODEL_EXECUTOR.execute {
            val bitmapInfo = resolveBitmapInfoBlocking(appContext, item, cacheKey)
            Executors.MAIN_EXECUTOR.execute {
                // Verify override hasn't changed while loading
                val current = getOverrideItem(appContext, folderId)
                if (current != item) {
                    onLoaded.accept(null)
                } else {
                    val drawable = bitmapInfo?.newIcon(context, creationFlags(appContext))
                    onLoaded.accept(drawable)
                }
            }
        }
    }

    /**
     * Blocking helper suitable for Compose `produceState(Dispatchers.IO)` previews so the
     * preview matches the exact home-screen shape and theme treatment.
     */
    fun resolvePreviewDrawableBlocking(context: Context, folderId: Int): Drawable? {
        val item = getOverrideItem(context, folderId) ?: return null
        val cacheKey = buildCacheKey(context, item)
        val bitmapInfo = resolveBitmapInfoBlocking(context.applicationContext, item, cacheKey)
            ?: return resolveItemDrawable(context, item)
        return bitmapInfo.newIcon(context, creationFlags(context))
    }

    private fun resolveBitmapInfoBlocking(
        context: Context,
        item: IconPickerItem,
        cacheKey: String,
    ): BitmapInfo? {
        bitmapInfoCache.get(cacheKey)?.let { return it }
        val rawDrawable = resolveItemDrawable(context, item) ?: return null
        return try {
            val bitmapInfo = LauncherIcons.obtain(context).use { li ->
                val options = BaseIconFactory.IconOptions().setUser(Process.myUserHandle())
                li.createBadgedIconBitmap(rawDrawable, options)
            }
            bitmapInfoCache.put(cacheKey, bitmapInfo)
            bitmapInfo
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to build BitmapInfo for custom folder icon $item", t)
            null
        }
    }
}
