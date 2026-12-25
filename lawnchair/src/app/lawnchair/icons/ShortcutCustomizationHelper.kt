package app.lawnchair.icons

import android.content.Context
import android.content.pm.ShortcutInfo
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import android.os.UserHandle
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.data.webapp.WebAppInfo
import app.lawnchair.data.webapp.WebAppRepository
import app.lawnchair.gestures.ui.LawnchairShortcutActivity
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.icons.BaseIconFactory.IconOptions
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.CacheableShortcutInfo
import com.android.launcher3.icons.IconCache
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import com.android.launcher3.util.ComponentKey

object ShortcutCustomizationHelper {

    @JvmStatic
    fun resolveOverrideKey(context: Context, info: ItemInfo?): ComponentKey? {
        if (info == null) return null
        if (info is WebAppInfo) {
            return info.toComponentKey()
        }
        if (info.itemType == Favorites.ITEM_TYPE_DEEP_SHORTCUT && info is WorkspaceItemInfo) {
            val sk = ShortcutKey.fromItemInfo(info) ?: return null
            if (sk.packageName.isNullOrEmpty() || sk.id.isNullOrEmpty()) return null
            return if (WebAppRepository.INSTANCE.get(context)
                    .findWebAppForShortcut(sk.packageName, sk.id, sk.user) != null
            ) {
                CustomImageIconHelper.webAppOverrideKey(sk.packageName, sk.id, sk.user)
            } else {
                CustomImageIconHelper.deepShortcutOverrideKey(sk.packageName, sk.id, sk.user)
            }
        }
        if (info.itemType == Favorites.ITEM_TYPE_SHORTCUT && info is WorkspaceItemInfo) {
            return if (info.id != ItemInfo.NO_ID) {
                CustomImageIconHelper.legacyShortcutOverrideKey(info.id, info.user)
            } else {
                null
            }
        }
        return info.componentKey
    }

    @JvmStatic
    fun resolveOverrideKeyForShortcutInfo(context: Context, si: ShortcutInfo): ComponentKey {
        return if (WebAppRepository.INSTANCE.get(context)
                .isInstalledWebApp(si.`package`, si.id, si.userHandle)
        ) {
            CustomImageIconHelper.webAppOverrideKey(si.`package`, si.id, si.userHandle)
        } else {
            CustomImageIconHelper.deepShortcutOverrideKey(si.`package`, si.id, si.userHandle)
        }
    }

    @JvmStatic
    fun hasCustomIconOverride(context: Context, key: ComponentKey?): Boolean {
        if (key == null) return false
        val repo = IconOverrideRepository.INSTANCE.get(context)
        if (Looper.myLooper() != Looper.getMainLooper()) {
            repo.ensureLoadedBlocking()
        }
        return repo.overridesMap.containsKey(key)
    }

    @JvmStatic
    fun resolveCustomIconDrawable(
        context: Context,
        key: ComponentKey,
        iconDpi: Int,
    ): Drawable? {
        val repo = IconOverrideRepository.INSTANCE.get(context)
        if (Looper.myLooper() != Looper.getMainLooper()) {
            repo.ensureLoadedBlocking()
        }
        val provider = LauncherAppState.getInstance(context).iconProvider as? LawnchairIconProvider
            ?: return null
        return provider.resolveOverrideDrawable(key, iconDpi)
    }

    @JvmStatic
    fun resolveCustomIconDrawableForItem(
        context: Context,
        info: ItemInfo,
        iconDpi: Int,
    ): Drawable? {
        val key = resolveOverrideKey(context, info) ?: return null
        if (!CustomImageIconHelper.isCustomNonAppKey(key)) return null
        return resolveCustomIconDrawable(context, key, iconDpi)
    }

    @JvmStatic
    fun createBitmapInfoFromDrawable(
        context: Context,
        drawable: Drawable,
        user: UserHandle,
    ): BitmapInfo {
        val userInfo = UserCache.INSTANCE.get(context).getUserInfo(user)
        return LauncherIcons.obtain(context).use { li ->
            li.createBadgedIconBitmap(drawable, IconOptions().setUser(userInfo))
        }
    }

    @JvmStatic
    fun applyCustomTitleToDeepShortcut(
        context: Context,
        info: ItemInfoWithIcon,
        si: ShortcutInfo,
    ) {
        val key = resolveOverrideKeyForShortcutInfo(context, si)
        val customTitle = PreferenceManager2.getInstance(context).getCustomAppName(key)
        if (!customTitle.isNullOrEmpty()) {
            info.title = customTitle
            info.contentDescription = customTitle
        }
    }

    @JvmStatic
    fun isShortcutBadgeHidden(context: Context): Boolean =
        PreferenceManager2.getInstance(context).hideShortcutBadges.firstCached()

    @JvmStatic
    fun shouldSkipShortcutBadge(
        context: Context,
        info: ItemInfoWithIcon,
        si: ShortcutInfo,
    ): Boolean {
        if (isShortcutBadgeHidden(context)) return true
        if (LawnchairShortcutActivity.shouldSkipShortcutBadge(context, si)) return true
        if (WebAppRepository.INSTANCE.get(context)
                .isInstalledWebApp(si.`package`, si.id, si.userHandle)
        ) {
            return true
        }
        return hasCustomIconOverride(context, resolveOverrideKeyForShortcutInfo(context, si))
    }

    @JvmStatic
    fun loadCustomOrWebAppShortcutBitmap(
        context: Context,
        info: ItemInfoWithIcon,
        si: ShortcutInfo,
    ): BitmapInfo? {
        val key = resolveOverrideKeyForShortcutInfo(context, si)
        val fillDpi = LauncherAppState.getIDP(context).fillResIconDpi
        resolveCustomIconDrawable(context, key, fillDpi)?.let { overrideDrawable ->
            return createBitmapInfoFromDrawable(context, overrideDrawable, si.userHandle)
        }

        val webAppRepo = WebAppRepository.INSTANCE.get(context)
        val entity = webAppRepo.findWebAppForShortcut(si.`package`, si.id, si.userHandle)
            ?: return null
        val provider = LauncherAppState.getInstance(context).iconProvider as? LawnchairIconProvider
        val liveDrawable = CacheableShortcutInfo.getIcon(context, si, fillDpi)
        if (liveDrawable != null) {
            val themed = provider?.applyThemedOverlayToDrawable(liveDrawable) ?: liveDrawable
            return createBitmapInfoFromDrawable(context, themed, si.userHandle)
        }
        val fallbackBytes = entity.fallbackIconPng ?: return null
        val bmp = BitmapFactory.decodeByteArray(fallbackBytes, 0, fallbackBytes.size)
            ?: return null
        return BitmapInfo.of(bmp, entity.iconColor)
    }

    @JvmStatic
    fun applyWebAppTitleAndIcon(
        context: Context,
        iconCache: IconCache,
        webApp: WebAppInfo,
    ) {
        val key = webApp.toComponentKey()
        val repo = WebAppRepository.INSTANCE.get(context)
        val entity = repo.getWebApp(key)
        val liveSi = repo.queryShortcutInfo(webApp.sourcePackage, webApp.shortcutId, webApp.user)
        val defaultLabel = liveSi?.shortLabel?.toString()?.takeIf { it.isNotBlank() }
            ?: entity?.label
            ?: webApp.defaultLabel
        val customLabel = PreferenceManager2.getInstance(context).getCustomAppName(key)
        val resolvedTitle = customLabel?.takeIf { it.isNotEmpty() } ?: defaultLabel
        webApp.title = resolvedTitle
        webApp.contentDescription = resolvedTitle

        val fillDpi = LauncherAppState.getIDP(context).fillResIconDpi
        val provider = LauncherAppState.getInstance(context).iconProvider as? LawnchairIconProvider
        val customDrawable = resolveCustomIconDrawable(context, key, fillDpi)
        if (customDrawable != null) {
            webApp.bitmap = createBitmapInfoFromDrawable(context, customDrawable, webApp.user)
            return
        }

        val liveDrawable = liveSi?.let { CacheableShortcutInfo.getIcon(context, it, fillDpi) }
        if (liveDrawable != null) {
            val themed = provider?.applyThemedOverlayToDrawable(liveDrawable) ?: liveDrawable
            webApp.bitmap = createBitmapInfoFromDrawable(context, themed, webApp.user)
            return
        }

        val fallbackBytes = entity?.fallbackIconPng ?: webApp.fallbackIconPng
        if (fallbackBytes != null) {
            val bmp = BitmapFactory.decodeByteArray(fallbackBytes, 0, fallbackBytes.size)
            if (bmp != null) {
                val color = entity?.iconColor ?: webApp.fallbackIconColor
                webApp.bitmap = BitmapInfo.of(bmp, color)
                return
            }
        }

        webApp.bitmap = iconCache.getDefaultIcon(webApp.user)
    }

    @JvmStatic
    fun applyLegacyShortcutCustomization(
        context: Context,
        info: WorkspaceItemInfo,
    ) {
        if (info.itemType != Favorites.ITEM_TYPE_SHORTCUT || info.id == ItemInfo.NO_ID) return
        info.captureOriginalIconAndTitle()
        val key = CustomImageIconHelper.legacyShortcutOverrideKey(info.id, info.user)
        val customTitle = PreferenceManager2.getInstance(context).getCustomAppName(key)
        val resolvedTitle = customTitle?.takeIf { it.isNotEmpty() }
            ?: info.originalTitle
            ?: info.title
        info.title = resolvedTitle
        info.contentDescription = resolvedTitle

        val fillDpi = LauncherAppState.getIDP(context).fillResIconDpi
        val customDrawable = resolveCustomIconDrawable(context, key, fillDpi)
        if (customDrawable != null) {
            info.bitmap = createBitmapInfoFromDrawable(context, customDrawable, info.user)
        } else {
            info.originalBitmap?.let {
                info.bitmap = if (isShortcutBadgeHidden(context)) it.withBadgeInfo(null) else it
            }
        }
    }

    @JvmStatic
    fun resolveFullDrawableForWebApp(
        context: Context,
        webApp: WebAppInfo,
        iconDpi: Int,
    ): Drawable? {
        resolveCustomIconDrawable(context, webApp.toComponentKey(), iconDpi)?.let { return it }
        val repo = WebAppRepository.INSTANCE.get(context)
        val liveSi = repo.queryShortcutInfo(webApp.sourcePackage, webApp.shortcutId, webApp.user)
        if (liveSi != null) {
            CacheableShortcutInfo.getIcon(context, liveSi, iconDpi)?.let { return it }
        }
        val entity = repo.getWebApp(webApp.toComponentKey())
        val fallbackBytes = entity?.fallbackIconPng ?: webApp.fallbackIconPng
        if (fallbackBytes != null) {
            val bmp = BitmapFactory.decodeByteArray(fallbackBytes, 0, fallbackBytes.size)
            if (bmp != null) {
                return BitmapDrawable(context.resources, bmp)
            }
        }
        return webApp.bitmap.newIcon(context)
    }

    @JvmStatic
    fun refreshItem(context: Context, key: ComponentKey) {
        val model = LauncherAppState.getInstance(context).model
        model.enqueueModelUpdateTask { taskController, dataModel, apps ->
            if (CustomImageIconHelper.isWebAppKey(key)) {
                val webApp = apps.data.firstOrNull {
                    it is WebAppInfo && it.toComponentKey() == key
                } as? WebAppInfo ?: return@enqueueModelUpdateTask

                applyWebAppTitleAndIcon(context, taskController.iconCache, webApp)
                apps.updateSectionName(webApp)
                apps.markDataChanged()
                taskController.bindApplicationsIfNeeded()

                val targetSk = ShortcutKey(webApp.sourcePackage, webApp.user, webApp.shortcutId)
                val updatedWorkspace = synchronized(dataModel) {
                    dataModel.updateAndCollectWorkspaceItemInfos(
                        webApp.user,
                        workspaceItemOp = { item ->
                            if (item.itemType != Favorites.ITEM_TYPE_DEEP_SHORTCUT) {
                                return@updateAndCollectWorkspaceItemInfos false
                            }
                            val sk = ShortcutKey.fromItemInfo(item)
                                ?: return@updateAndCollectWorkspaceItemInfos false
                            if (sk != targetSk) {
                                return@updateAndCollectWorkspaceItemInfos false
                            }
                            val liveSi = ShortcutRequest(context, webApp.user)
                                .forPackage(webApp.sourcePackage, listOf(webApp.shortcutId))
                                .query(ShortcutRequest.ALL)
                                .firstOrNull()
                            if (liveSi != null) {
                                item.updateFromDeepShortcutInfo(liveSi, context)
                                taskController.iconCache.getShortcutIcon(
                                    item,
                                    CacheableShortcutInfo(liveSi, context),
                                )
                            } else {
                                item.title = webApp.title
                                item.contentDescription = webApp.contentDescription
                                item.bitmap = webApp.bitmap.clone()
                            }
                            true
                        },
                    )
                }
                if (updatedWorkspace.isNotEmpty()) {
                    taskController.bindUpdatedWorkspaceItems(updatedWorkspace)
                }
            } else if (CustomImageIconHelper.isShortcutOverrideKey(key)) {
                val legacyId = CustomImageIconHelper.extractLegacyShortcutId(key)
                if (legacyId != null) {
                    val updatedWorkspace = synchronized(dataModel) {
                        dataModel.updateAndCollectWorkspaceItemInfos(
                            key.user,
                            workspaceItemOp = { item ->
                                if (item.id != legacyId || item.itemType != Favorites.ITEM_TYPE_SHORTCUT) {
                                    return@updateAndCollectWorkspaceItemInfos false
                                }
                                applyLegacyShortcutCustomization(context, item)
                                true
                            },
                        )
                    }
                    if (updatedWorkspace.isNotEmpty()) {
                        taskController.bindUpdatedWorkspaceItems(updatedWorkspace)
                    }
                } else {
                    val fillDpi = LauncherAppState.getIDP(context).fillResIconDpi
                    val customTitle = PreferenceManager2.getInstance(context).getCustomAppName(key)
                    val customDrawable = resolveCustomIconDrawable(context, key, fillDpi)
                    val updatedWorkspace = synchronized(dataModel) {
                        dataModel.updateAndCollectWorkspaceItemInfos(
                            key.user,
                            workspaceItemOp = { item ->
                                if (item.itemType != Favorites.ITEM_TYPE_DEEP_SHORTCUT) {
                                    return@updateAndCollectWorkspaceItemInfos false
                                }
                                if (resolveOverrideKey(context, item) != key) {
                                    return@updateAndCollectWorkspaceItemInfos false
                                }
                                val liveSi = ShortcutKey.fromItemInfo(item)
                                    ?.buildRequest(context)
                                    ?.query(ShortcutRequest.ALL)
                                    ?.firstOrNull()
                                if (liveSi != null) {
                                    item.updateFromDeepShortcutInfo(liveSi, context)
                                    taskController.iconCache.getShortcutIcon(
                                        item,
                                        CacheableShortcutInfo(liveSi, context),
                                    )
                                } else {
                                    if (!customTitle.isNullOrEmpty()) {
                                        item.title = customTitle
                                        item.contentDescription = customTitle
                                    }
                                    if (customDrawable != null) {
                                        item.bitmap = createBitmapInfoFromDrawable(
                                            context,
                                            customDrawable,
                                            key.user,
                                        )
                                    }
                                }
                                true
                            },
                        )
                    }
                    if (updatedWorkspace.isNotEmpty()) {
                        taskController.bindUpdatedWorkspaceItems(updatedWorkspace)
                    }
                }
            }
        }
    }
}
