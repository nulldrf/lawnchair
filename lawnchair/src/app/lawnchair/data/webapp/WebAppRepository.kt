package app.lawnchair.data.webapp

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import app.lawnchair.data.AppDatabase
import app.lawnchair.data.folder.service.FolderService
import app.lawnchair.data.iconoverride.IconOverrideRepository
import app.lawnchair.icons.ShortcutCustomizationHelper
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.setCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.icons.BaseIconFactory.IconOptions
import com.android.launcher3.icons.CacheableShortcutInfo
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import com.android.launcher3.util.ApplicationInfoWrapper
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.util.ItemInfoMatcher
import com.android.launcher3.util.SafeCloseable
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking

@LauncherAppSingleton
class WebAppRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : SafeCloseable {

    private val scope = MainScope() + CoroutineName("WebAppRepository")
    private val dao = AppDatabase.INSTANCE.get(context).webAppDao()
    private val entitiesLock = Any()

    @Volatile
    private var loaded = false

    private val entitiesByKey = ConcurrentHashMap<ComponentKey, WebAppEntity>()
    private val entitiesByShortcut = ConcurrentHashMap<ShortcutKey, WebAppEntity>()
    private val stagedShortcuts = ConcurrentHashMap.newKeySet<ShortcutKey>()

    init {
        scope.launch(Dispatchers.IO) {
            ensureLoadedBlocking()
        }
    }

    fun ensureLoadedBlocking() {
        if (loaded) return
        synchronized(entitiesLock) {
            if (loaded) return
            val rows = runBlocking(Dispatchers.IO) { dao.getAll() }
            val userCache = UserCache.INSTANCE.get(context)
            entitiesByKey.clear()
            entitiesByShortcut.clear()
            for (entity in rows) {
                val user = userCache.getUserForSerialNumber(entity.userSerial) ?: continue
                val key = CustomImageIconHelper.webAppOverrideKey(entity.id, user)
                val shortcutKey = ShortcutKey(entity.sourcePackage, user, entity.shortcutId)
                entitiesByKey[key] = entity
                entitiesByShortcut[shortcutKey] = entity
            }
            loaded = true
        }
    }

    private fun ensureLoadedIfBackground() {
        if (!loaded && Looper.myLooper() != Looper.getMainLooper()) {
            ensureLoadedBlocking()
        }
    }

    fun getAllEntitiesWithUsers(): List<Pair<WebAppEntity, UserHandle>> {
        ensureLoadedBlocking()
        val userCache = UserCache.INSTANCE.get(context)
        return entitiesByKey.values.mapNotNull { entity ->
            val user = userCache.getUserForSerialNumber(entity.userSerial) ?: return@mapNotNull null
            entity to user
        }
    }

    fun getWebApp(key: ComponentKey): WebAppEntity? {
        ensureLoadedIfBackground()
        return entitiesByKey[key]
    }

    fun findWebAppForShortcut(
        sourcePackage: String,
        shortcutId: String,
        user: UserHandle,
    ): WebAppEntity? {
        ensureLoadedIfBackground()
        return entitiesByShortcut[ShortcutKey(sourcePackage, user, shortcutId)]
    }

    fun findWebAppForShortcut(info: ItemInfo?): WebAppEntity? {
        if (info == null) return null
        if (info is WebAppInfo) {
            return getWebApp(info.toComponentKey())
        }
        if (info is WorkspaceItemInfo &&
            info.itemType == LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT
        ) {
            val sk = ShortcutKey.fromItemInfo(info) ?: return null
            return findWebAppForShortcut(sk.packageName, sk.id, sk.user)
        }
        return null
    }

    fun isInstalledWebApp(info: ItemInfo?): Boolean = findWebAppForShortcut(info) != null

    fun isInstalledWebApp(
        sourcePackage: String,
        shortcutId: String,
        user: UserHandle,
    ): Boolean = findWebAppForShortcut(sourcePackage, shortcutId, user) != null

    fun getPinnedShortcutKeys(user: UserHandle): List<ShortcutKey> {
        ensureLoadedBlocking()
        val keys = LinkedHashSet<ShortcutKey>()
        for (shortcutKey in entitiesByShortcut.keys) {
            if (shortcutKey.user == user) {
                keys.add(shortcutKey)
            }
        }
        for (shortcutKey in stagedShortcuts) {
            if (shortcutKey.user == user) {
                keys.add(shortcutKey)
            }
        }
        return keys.toList()
    }

    fun isEligibleWebAppShortcut(shortcutInfo: ShortcutInfo?): Boolean {
        if (shortcutInfo == null) return false
        if (shortcutInfo.isDeclaredInManifest || shortcutInfo.isDynamic) return false
        return isBrowserOrWebAppProviderPackage(shortcutInfo.`package`)
    }

    private fun isBrowserOrWebAppProviderPackage(packageName: String): Boolean {
        if (packageName in KNOWN_WEBAPP_WRAPPER_PACKAGES) return true
        return try {
            val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val pm = context.packageManager
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, PackageManager.MATCH_ALL)
            }
            resolved.any { info ->
                val pkg = info.activityInfo?.packageName
                pkg == packageName && pkg != "android" && pkg != "com.android.intentresolver"
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed querying browser packages for $packageName", t)
            false
        }
    }

    fun queryShortcutInfo(
        sourcePackage: String,
        shortcutId: String,
        user: UserHandle,
    ): ShortcutInfo? {
        return try {
            ShortcutRequest(context, user)
                .forPackage(sourcePackage, listOf(shortcutId))
                .query(ShortcutRequest.ALL)
                .firstOrNull()
        } catch (t: SecurityException) {
            Log.w(TAG, "SecurityException querying shortcut $sourcePackage/$shortcutId", t)
            null
        } catch (t: IllegalStateException) {
            Log.w(TAG, "IllegalStateException querying shortcut $sourcePackage/$shortcutId", t)
            null
        } catch (t: RuntimeException) {
            Log.w(TAG, "Failed querying shortcut $sourcePackage/$shortcutId", t)
            null
        }
    }

    fun stageInstallBeforeAccept(shortcutInfo: ShortcutInfo) {
        stagedShortcuts.add(ShortcutKey.fromInfo(shortcutInfo))
    }

    fun rollbackStagedInstall(shortcutInfo: ShortcutInfo) {
        stagedShortcuts.remove(ShortcutKey.fromInfo(shortcutInfo))
    }

    fun commitInstalledWebApp(shortcutInfo: ShortcutInfo) {
        ensureLoadedIfBackground()
        val sourcePackage = shortcutInfo.`package`
        val shortcutId = shortcutInfo.id
        val user = shortcutInfo.userHandle
        val userSerial = UserCache.INSTANCE.get(context).getSerialNumberForUser(user)
        val id = CustomImageIconHelper.webAppId(sourcePackage, shortcutId)
        val label = shortcutInfo.shortLabel?.toString()?.takeIf { it.isNotBlank() }
            ?: shortcutInfo.longLabel?.toString().orEmpty()
        val longLabel = shortcutInfo.longLabel?.toString().orEmpty()
        val key = CustomImageIconHelper.webAppOverrideKey(id, user)
        val shortcutKey = ShortcutKey(sourcePackage, user, shortcutId)

        val initialEntity = WebAppEntity(
            id = id,
            sourcePackage = sourcePackage,
            shortcutId = shortcutId,
            userSerial = userSerial,
            label = label,
            longLabel = longLabel,
            fallbackIconPng = entitiesByKey[key]?.fallbackIconPng,
            iconColor = entitiesByKey[key]?.iconColor ?: 0,
        )
        entitiesByKey[key] = initialEntity
        entitiesByShortcut[shortcutKey] = initialEntity
        stagedShortcuts.remove(shortcutKey)

        MODEL_EXECUTOR.execute {
            ensureLoadedBlocking()
            val (fallbackPng, iconColor) = captureFallbackIcon(shortcutInfo, user)
            val finalEntity = initialEntity.copy(
                fallbackIconPng = fallbackPng ?: initialEntity.fallbackIconPng,
                iconColor = if (fallbackPng != null) iconColor else initialEntity.iconColor,
            )
            entitiesByKey[key] = finalEntity
            entitiesByShortcut[shortcutKey] = finalEntity
            runBlocking(Dispatchers.IO) {
                dao.upsert(finalEntity)
            }
            pushInstalledWebAppToModel(finalEntity, user)
        }
    }

    private fun captureFallbackIcon(
        shortcutInfo: ShortcutInfo,
        user: UserHandle,
    ): Pair<ByteArray?, Int> {
        return try {
            val fillDpi = LauncherAppState.getIDP(context).fillResIconDpi
            val drawable = CacheableShortcutInfo.getIcon(context, shortcutInfo, fillDpi)
                ?: return null to 0
            val userInfo = UserCache.INSTANCE.get(context).getUserInfo(user)
            val bitmapInfo = LauncherIcons.obtain(context).use { li ->
                li.createBadgedIconBitmap(drawable, IconOptions().setUser(userInfo))
            }
            val stream = ByteArrayOutputStream()
            if (bitmapInfo.icon.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                stream.toByteArray() to bitmapInfo.color
            } else {
                null to bitmapInfo.color
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed capturing fallback icon for ${shortcutInfo.id}", t)
            null to 0
        }
    }

    private fun pushInstalledWebAppToModel(entity: WebAppEntity, user: UserHandle) {
        val model = LauncherAppState.getInstance(context).model
        val userManager = context.getSystemService(UserManager::class.java)
        val isQuietUser = userManager?.isQuietModeEnabled(user) == true
        val isSuspended = ApplicationInfoWrapper(context, entity.sourcePackage, user).isSuspended()
        model.enqueueModelUpdateTask { taskController, dataModel, apps ->
            val webApp = WebAppInfo(entity, user)
            var flags = 0
            if (isQuietUser) {
                flags = flags or ItemInfoWithIcon.FLAG_DISABLED_QUIET_USER
            }
            if (isSuspended) {
                flags = flags or ItemInfoWithIcon.FLAG_DISABLED_SUSPENDED
            }
            webApp.runtimeStatusFlags = flags
            ShortcutCustomizationHelper.applyWebAppTitleAndIcon(
                context,
                taskController.iconCache,
                webApp,
            )
            apps.addWebApp(webApp)
            taskController.bindApplicationsIfNeeded()

            val targetShortcutKey = ShortcutKey(entity.sourcePackage, user, entity.shortcutId)
            val updatedWorkspace = synchronized(dataModel) {
                dataModel.updateAndCollectWorkspaceItemInfos(
                    user,
                    workspaceItemOp = { item ->
                        if (item.itemType != LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT) {
                            return@updateAndCollectWorkspaceItemInfos false
                        }
                        val sk = ShortcutKey.fromItemInfo(item)
                            ?: return@updateAndCollectWorkspaceItemInfos false
                        if (sk != targetShortcutKey) {
                            return@updateAndCollectWorkspaceItemInfos false
                        }
                        item.title = webApp.title
                        item.contentDescription = webApp.contentDescription
                        item.bitmap = webApp.bitmap.clone()
                        true
                    },
                )
            }
            if (updatedWorkspace.isNotEmpty()) {
                taskController.bindUpdatedWorkspaceItems(updatedWorkspace)
            }
        }
    }

    fun promoteShortcutToWebApp(shortcutInfo: ShortcutInfo) {
        val sourcePackage = shortcutInfo.`package`
        val shortcutId = shortcutInfo.id
        val user = shortcutInfo.userHandle
        val oldKey = CustomImageIconHelper.deepShortcutOverrideKey(sourcePackage, shortcutId, user)
        val newKey = CustomImageIconHelper.webAppOverrideKey(sourcePackage, shortcutId, user)

        val prefs2 = PreferenceManager2.getInstance(context)
        val oldCustomName = prefs2.getCustomAppName(oldKey)
        if (!oldCustomName.isNullOrEmpty()) {
            prefs2.setCustomAppName(newKey, oldCustomName)
            prefs2.setCustomAppName(oldKey, null)
        }

        val overrideRepo = IconOverrideRepository.INSTANCE.get(context)
        overrideRepo.ensureLoadedBlocking()
        if (overrideRepo.overridesMap.containsKey(oldKey)) {
            runBlocking(Dispatchers.IO) {
                overrideRepo.moveOverride(oldKey, newKey)
            }
        }

        runBlocking(Dispatchers.IO) {
            app.lawnchair.gestures.type.GestureType.entries.forEach { gestureType ->
                val cfg = prefs2.getGestureForAppCached(oldKey, gestureType)
                if (cfg !is app.lawnchair.gestures.config.GestureHandlerConfig.NoOp) {
                    prefs2.setGestureForApp(newKey, gestureType, cfg)
                }
            }
            prefs2.clearGesturesForApp(oldKey)
        }

        stageInstallBeforeAccept(shortcutInfo)
        commitInstalledWebApp(shortcutInfo)
    }

    fun showUninstallConfirmation(
        activityContext: Context,
        webAppId: String,
        user: UserHandle,
        label: String,
    ) {
        val displayLabel = label.ifBlank { context.getString(R.string.shortcut_fallback_label) }
        AlertDialog.Builder(activityContext)
            .setTitle(activityContext.getString(R.string.webapp_uninstall_title, displayLabel))
            .setMessage(R.string.webapp_uninstall_message)
            .setPositiveButton(R.string.uninstall_drop_target_label) { _, _ ->
                uninstallWebApp(webAppId, user)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun uninstallWebApp(webAppId: String, user: UserHandle) {
        val key = CustomImageIconHelper.webAppOverrideKey(webAppId, user)
        val userSerial = UserCache.INSTANCE.get(context).getSerialNumberForUser(user)
        MODEL_EXECUTOR.execute {
            ensureLoadedBlocking()
            val entity = entitiesByKey.remove(key) ?: runBlocking(Dispatchers.IO) {
                dao.getById(webAppId, userSerial)
            }
            if (entity != null) {
                val shortcutKey = ShortcutKey(entity.sourcePackage, user, entity.shortcutId)
                entitiesByShortcut.remove(shortcutKey)
                stagedShortcuts.remove(shortcutKey)
            }
            runBlocking(Dispatchers.IO) {
                dao.deleteById(webAppId, userSerial)
            }
            cleanupCustomizationForWebApp(key, entity, user)

            val model = LauncherAppState.getInstance(context).model
            model.enqueueModelUpdateTask { taskController, dataModel, apps ->
                apps.removeWebApp(webAppId, user)
                taskController.bindApplicationsIfNeeded()
                if (entity != null) {
                    val shortcutKey = ShortcutKey(entity.sourcePackage, user, entity.shortcutId)
                    taskController.deleteAndBindComponentsRemoved(
                        ItemInfoMatcher.ofShortcutKeys(setOf(shortcutKey)),
                        "user uninstalled web app",
                    )
                    dataModel.updateShortcutPinnedState(context, user)
                }
            }
        }
    }

    fun removeWebAppsForSourcePackage(sourcePackage: String, user: UserHandle) {
        ensureLoadedIfBackground()
        val userSerial = UserCache.INSTANCE.get(context).getSerialNumberForUser(user)
        val removed = mutableListOf<WebAppEntity>()
        val iterator = entitiesByKey.entries.iterator()
        while (iterator.hasNext()) {
            val (key, entity) = iterator.next()
            if (entity.sourcePackage == sourcePackage && entity.userSerial == userSerial) {
                iterator.remove()
                entitiesByShortcut.remove(ShortcutKey(entity.sourcePackage, user, entity.shortcutId))
                stagedShortcuts.remove(ShortcutKey(entity.sourcePackage, user, entity.shortcutId))
                removed.add(entity)
                cleanupCustomizationForWebApp(key, entity, user)
            }
        }
        if (removed.isNotEmpty()) {
            runBlocking(Dispatchers.IO) {
                dao.deleteBySourcePackage(sourcePackage, userSerial)
            }
        }
    }

    private fun cleanupCustomizationForWebApp(
        webAppKey: ComponentKey,
        entity: WebAppEntity?,
        user: UserHandle,
    ) {
        val overrideRepo = IconOverrideRepository.INSTANCE.get(context)
        val prefs2 = PreferenceManager2.getInstance(context)
        val folderService = FolderService.INSTANCE.get(context)
        val keyString = webAppKey.toString()

        prefs2.setCustomAppName(webAppKey, null)
        val hidden = prefs2.hiddenApps.firstCached()
        if (keyString in hidden) {
            prefs2.hiddenApps.setCached(hidden - keyString)
        }

        runBlocking(Dispatchers.IO) {
            overrideRepo.deleteOverride(webAppKey)
            prefs2.clearGesturesForApp(webAppKey)
            if (entity != null) {
                val deepKey = CustomImageIconHelper.deepShortcutOverrideKey(
                    entity.sourcePackage,
                    entity.shortcutId,
                    user,
                )
                overrideRepo.deleteOverride(deepKey)
                prefs2.setCustomAppName(deepKey, null)
                prefs2.clearGesturesForApp(deepKey)
            }
            val folders = folderService.getFoldersFlow().first()
            for (folder in folders) {
                if (keyString in folder.itemComponentKeys) {
                    folderService.removeItemFromFolder(folder.id, keyString)
                }
            }
        }
    }

    fun launchWebApp(
        launcherContext: Context,
        key: ComponentKey,
        sourceBounds: Rect?,
        optsBundle: Bundle?,
    ): Boolean {
        ensureLoadedIfBackground()
        val entity = entitiesByKey[key] ?: return false
        return try {
            val launcherApps = launcherContext.getSystemService(LauncherApps::class.java)
                ?: return false
            launcherApps.startShortcut(
                entity.sourcePackage,
                entity.shortcutId,
                sourceBounds,
                optsBundle,
                key.user ?: Process.myUserHandle(),
            )
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Failed launching web app ${entity.id}", e)
            false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Failed launching web app ${entity.id}", e)
            false
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Failed launching web app ${entity.id}", e)
            false
        } catch (e: NullPointerException) {
            Log.e(TAG, "Failed launching web app ${entity.id}", e)
            false
        }
    }

    override fun close() = Unit

    companion object {
        private const val TAG = "WebAppRepository"

        private val KNOWN_WEBAPP_WRAPPER_PACKAGES = setOf(
            "com.chimbori.hermitcrab",
            "com.cylonid.nativealpha",
            "com.tobykurien.webapps",
        )

        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getWebAppRepository)
    }
}
