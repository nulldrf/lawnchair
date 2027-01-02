package app.lawnchair.ui.popup

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.AppGlobals
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.SuspendDialogInfo
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.net.Uri
import android.os.RemoteException
import android.os.UserHandle
import android.util.Log
import android.view.View
import android.widget.Toast
import app.lawnchair.LawnchairLauncher
import app.lawnchair.data.webapp.WebAppInfo
import app.lawnchair.data.webapp.WebAppRepository
import app.lawnchair.icons.ShortcutCustomizationHelper
import app.lawnchair.override.CustomizeAppDialog
import app.lawnchair.override.CustomizeShortcutDialog
import app.lawnchair.override.showCustomizeFolderSheet
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.ui.preferences.PreferenceActivity
import app.lawnchair.ui.preferences.navigation.AppDrawerAppListToFolder
import app.lawnchair.views.ComposeBottomSheet
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_APPLICATION
import com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT
import com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_SHORTCUT
import com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_TASK
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.SecondaryDropTarget
import com.android.launcher3.Utilities
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.LauncherIcons
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.model.data.AppInfo as ModelAppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.popup.SystemShortcut
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import com.android.launcher3.touch.ItemClickHandler
import com.android.launcher3.util.ApplicationInfoWrapper
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.PackageManagerHelper
import com.android.launcher3.views.ActivityContext
import com.android.launcher3.views.OptionsPopupView

class LawnchairShortcut {

    companion object {

        fun showAppDrawerFolderPopup(
            launcher: LawnchairLauncher,
            folderIcon: FolderIcon,
        ): Boolean {
            val folderId = folderIcon.mInfo.id
            if (folderId == ItemInfo.NO_ID) return false

            val prefs2 = PreferenceManager2.getInstance(launcher)
            val customTabs = prefs2.customDrawerTabs.firstCached()
            val activeCustomTab = launcher.appsView.activeCustomDrawerTab
            val customMatch = activeCustomTab?.folders
                ?.firstOrNull { it.stableFolderId() == folderId }
                ?.let { activeCustomTab to it }
                ?: customTabs.firstNotNullOfOrNull { tab ->
                    tab.folders.firstOrNull { it.stableFolderId() == folderId }?.let { tab to it }
                }

            val bounds = Rect()
            launcher.dragLayer.getDescendantRectRelativeToSelf(folderIcon, bounds)
            // Unlike regular app, folder does not have any code that would allow it to be showing
            // any popup we have to create our own.
            //
            // In the future we should perhaps move this entire code to a dedicated file like
            // LawnchairFolderShortcut.kt
            val options = mutableListOf<OptionsPopupView.OptionItem>()
            if (!prefs2.lockHomeScreen.firstCached() && folderIcon.mInfo.getContents().isNotEmpty()) {
                options.add(
                    OptionsPopupView.OptionItem(
                        launcher,
                        R.string.action_add_to_workspace,
                        R.drawable.ic_home_screen,
                        StatsLogManager.LauncherEvent.IGNORE,
                    ) {
                        addAppDrawerFolderToHomeScreen(launcher, folderIcon.mInfo)
                        true
                    },
                )
            }
            options.add(
                OptionsPopupView.OptionItem(
                    launcher,
                    R.string.action_customize,
                    R.drawable.ic_edit,
                    StatsLogManager.LauncherEvent.IGNORE,
                ) {
                    val intent = if (customMatch != null) {
                        val (tab, folder) = customMatch
                        PreferenceActivity.createIntent(
                            launcher,
                            app.lawnchair.ui.preferences.navigation.AppDrawerAppListToTab(
                                id = tab.id,
                                folderId = folder.id,
                            ),
                            parents = listOf(
                                app.lawnchair.ui.preferences.navigation.AppDrawer,
                                app.lawnchair.ui.preferences.navigation.AppDrawerTabs,
                                app.lawnchair.ui.preferences.navigation.AppDrawerTabFolders(tab.id),
                            ),
                        )
                    } else {
                        PreferenceActivity.createIntent(
                            launcher,
                            AppDrawerAppListToFolder(folderId),
                            parents = listOf(
                                app.lawnchair.ui.preferences.navigation.AppDrawer,
                                app.lawnchair.ui.preferences.navigation.AppDrawerFolder,
                            ),
                        )
                    }
                    launcher.startActivity(intent)
                    true
                },
            )
            return OptionsPopupView.show<LawnchairLauncher>(
                launcher,
                RectF(bounds),
                options,
                true,
            ) != null
        }

        private fun addAppDrawerFolderToHomeScreen(
            launcher: LawnchairLauncher,
            sourceFolder: FolderInfo,
        ) {
            val sourceItems = sourceFolder.getContents().toList()
            if (sourceItems.isEmpty()) return

            val workspace = launcher.workspace
            val cellXY = IntArray(2)
            var targetScreenId = -1
            var targetLayout: com.android.launcher3.CellLayout? = null

            // Prefer the current workspace page, then scan remaining pages left-to-right.
            val candidatePages = buildList {
                val current = workspace.currentPage
                if (current in 0 until workspace.pageCount) add(current)
                for (i in 0 until workspace.pageCount) {
                    if (i != current) add(i)
                }
            }
            for (pageIndex in candidatePages) {
                val screenId = workspace.getScreenIdForPageIndex(pageIndex)
                if (screenId < 0) continue
                val layout = workspace.getScreenWithId(screenId) ?: continue
                if (layout.findCellForSpan(cellXY, 1, 1)) {
                    targetScreenId = screenId
                    targetLayout = layout
                    break
                }
            }

            if (targetLayout == null || targetScreenId < 0) {
                var nextScreenId = 0
                for (i in 0 until workspace.pageCount) {
                    val existingId = workspace.getScreenIdForPageIndex(i)
                    if (existingId >= nextScreenId) nextScreenId = existingId + 1
                }
                targetScreenId = nextScreenId
                targetLayout = workspace.insertNewWorkspaceScreen(targetScreenId, workspace.pageCount)
                cellXY[0] = 0
                cellXY[1] = 0
            }

            val newFolderIcon = launcher.addFolder(
                targetLayout,
                LauncherSettings.Favorites.CONTAINER_DESKTOP,
                targetScreenId,
                cellXY[0],
                cellXY[1],
            )
            val newFolderInfo = newFolderIcon.mInfo
            newFolderInfo.title = sourceFolder.title
            launcher.modelWriter.updateItemInDatabase(newFolderInfo)

            val maxCols = launcher.deviceProfile.numFolderColumns.coerceAtLeast(1)
            sourceItems.forEachIndexed { index, item ->
                val workspaceItem = when (item) {
                    is ModelAppInfo -> item.makeWorkspaceItem(launcher)
                    is WorkspaceItemInfo -> item.clone()
                    else -> null
                } ?: return@forEachIndexed
                workspaceItem.rank = index
                workspaceItem.cellX = index % maxCols
                workspaceItem.cellY = index / maxCols
                newFolderInfo.add(workspaceItem)
                launcher.modelWriter.addItemToDatabase(
                    workspaceItem,
                    newFolderInfo.id,
                    0,
                    workspaceItem.cellX,
                    workspaceItem.cellY,
                )
            }

            launcher.stateManager.goToState(LauncherState.NORMAL)
            val targetPageIndex = workspace.getPageIndexForScreenId(targetScreenId)
            if (targetPageIndex >= 0) {
                workspace.snapToPage(targetPageIndex)
            }
        }

        val CUSTOMIZE =
            SystemShortcut.Factory { activity: LawnchairLauncher, itemInfo, originalView ->
                val prefs2 = PreferenceManager2.getInstance(activity)
                if (prefs2.lockHomeScreen.firstCached()) {
                    null
                } else if (itemInfo is FolderInfo && originalView is FolderIcon && !originalView.isInAppDrawer) {
                    CustomizeFolder(activity, itemInfo, originalView)
                } else if (itemInfo is WebAppInfo) {
                    CustomizeWebApp(activity, itemInfo, itemInfo, originalView)
                } else if (itemInfo is WorkspaceItemInfo && itemInfo.itemType == ITEM_TYPE_DEEP_SHORTCUT) {
                    val webAppEntity = WebAppRepository.INSTANCE.get(activity).findWebAppForShortcut(itemInfo)
                    if (webAppEntity != null) {
                        val webAppKey = ShortcutCustomizationHelper.resolveOverrideKey(activity, itemInfo)
                        val storeApp = webAppKey?.let { activity.appsView.appsStore.getApp(it) as? WebAppInfo }
                        val webAppInfo = storeApp ?: WebAppInfo(webAppEntity, itemInfo.user)
                        CustomizeWebApp(activity, webAppInfo, itemInfo, originalView)
                    } else {
                        CustomizeShortcut(activity, itemInfo, originalView)
                    }
                } else if (
                    itemInfo is WorkspaceItemInfo &&
                    itemInfo.itemType == ITEM_TYPE_SHORTCUT &&
                    itemInfo.id != ItemInfo.NO_ID
                ) {
                    CustomizeShortcut(activity, itemInfo, originalView)
                } else {
                    getAppInfo(activity, itemInfo)?.let { Customize(activity, it, itemInfo, originalView) }
                }
            }

        val OPEN_FOLDER =
            SystemShortcut.Factory { activity: LawnchairLauncher, itemInfo, originalView ->
                if (itemInfo is FolderInfo && originalView is FolderIcon && originalView.isCoverModeActive) {
                    OpenFolder(activity, itemInfo, originalView)
                } else {
                    null
                }
            }

        val ENLARGE_FOLDER =
            SystemShortcut.Factory { activity: LawnchairLauncher, itemInfo, originalView ->
                val prefs2 = PreferenceManager2.getInstance(activity)
                if (prefs2.lockHomeScreen.firstCached()) {
                    null
                } else if (
                    itemInfo is FolderInfo &&
                    originalView is FolderIcon &&
                    app.lawnchair.folder.EnlargedFolderController.canEnlarge(originalView)
                ) {
                    ToggleEnlargeFolder(activity, itemInfo, originalView)
                } else {
                    null
                }
            }

        private fun getAppInfo(launcher: LawnchairLauncher, itemInfo: ItemInfo): ModelAppInfo? {
            if (itemInfo is ModelAppInfo) return itemInfo
            if (itemInfo.itemType != ITEM_TYPE_APPLICATION) return null
            val key = ComponentKey(itemInfo.targetComponent, itemInfo.user)
            return launcher.appsView.appsStore.getApp(key)
        }

        val UNINSTALL =
            SystemShortcut.Factory { activity: ActivityContext, itemInfo: ItemInfo, view: View ->
                val prefs2 = PreferenceManager2.INSTANCE.get(activity.asContext())
                if (prefs2.lockHomeScreen.firstCached()) {
                    return@Factory null
                }
                if (itemInfo is WebAppInfo) {
                    val displayLabel = itemInfo.title?.toString()?.takeIf { it.isNotBlank() }
                        ?: itemInfo.defaultLabel
                    return@Factory UninstallWebApp(
                        activity,
                        itemInfo,
                        view,
                        itemInfo.webAppId,
                        itemInfo.user,
                        displayLabel,
                    )
                }
                if (itemInfo.itemType == ITEM_TYPE_DEEP_SHORTCUT) {
                    val webAppEntity = WebAppRepository.INSTANCE.get(activity.asContext())
                        .findWebAppForShortcut(itemInfo)
                        ?: return@Factory null
                    val displayLabel = itemInfo.title?.toString()?.takeIf { it.isNotBlank() }
                        ?: webAppEntity.label
                    return@Factory UninstallWebApp(
                        activity,
                        itemInfo,
                        view,
                        webAppEntity.id,
                        itemInfo.user,
                        displayLabel,
                    )
                }
                if (itemInfo.itemType == ITEM_TYPE_SHORTCUT) {
                    return@Factory null
                }
                if (itemInfo.targetComponent == null) {
                    return@Factory null
                }
                if (ApplicationInfoWrapper(
                        activity.asContext(),
                        itemInfo.targetComponent!!.packageName,
                        itemInfo.user,
                    ).isSystem()
                ) {
                    return@Factory null
                }
                UnInstall(activity, itemInfo, view)
            }

        private val SUPPORTED_STORES = setOf(
            "com.android.vending",
            "com.aurora.store",
            "org.fdroid.fdroid",
            "org.gdroid.gdroid",
            "com.looker.droidify",
            "com.github.librecaptcha.apps.fdroidclient",
        )

        private const val SUSPEND_APPS_PERMISSION = "android.permission.SUSPEND_APPS"
        private const val INTERACT_ACROSS_USERS_FULL_PERMISSION = "android.permission.INTERACT_ACROSS_USERS_FULL"

        val OPEN_IN_STORE =
            SystemShortcut.Factory { activity: ActivityContext, itemInfo: ItemInfo, originalView: View ->
                if (itemInfo is WebAppInfo || itemInfo.itemType != ITEM_TYPE_APPLICATION) {
                    return@Factory null
                }
                val packageName = itemInfo.targetComponent?.packageName ?: return@Factory null
                val context = activity.asContext()
                val installer = PackageManagerHelper.INSTANCE.get(context)
                    .getAppInstallerPackage(packageName) ?: return@Factory null
                if (installer !in SUPPORTED_STORES) return@Factory null
                OpenInStore(activity, itemInfo, originalView, packageName, installer)
            }

        val PAUSE_APPS = SystemShortcut.Factory { activity: LawnchairLauncher, itemInfo: ItemInfo, originalView: View ->
            if (itemInfo is WebAppInfo ||
                itemInfo.itemType == ITEM_TYPE_SHORTCUT ||
                itemInfo.itemType == ITEM_TYPE_DEEP_SHORTCUT
            ) {
                return@Factory null
            }
            val context = activity.asContext()
            if (context.checkCallingOrSelfPermission(SUSPEND_APPS_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                return@Factory null
            }
            // Work profile app can lose its Pause Apps shortcut.
            if (itemInfo.user.identifier != context.userId &&
                (
                    !Utilities.ATLEAST_U || context.checkCallingOrSelfPermission(INTERACT_ACROSS_USERS_FULL_PERMISSION)
                        != PackageManager.PERMISSION_GRANTED
                    )
            ) {
                return@Factory null
            }
            val targetCmp = itemInfo.targetComponent
            val packageName = targetCmp?.packageName ?: return@Factory null

            val unsuspendableApps = try {
                AppGlobals.getPackageManager().getUnsuspendablePackagesForUser(
                    arrayOf(packageName),
                    itemInfo.user.identifier,
                )
            } catch (e: RemoteException) {
                Log.e("LawnchairShortcut", "Fail to query suspension authority for $packageName", e)
                return@Factory null
            }
            if (packageName in unsuspendableApps) {
                return@Factory null
            }

            if (ApplicationInfoWrapper(
                    context,
                    packageName,
                    itemInfo.user,
                ).isSuspended()
            ) {
                return@Factory null
            }

            PauseApps(activity, itemInfo, originalView)
        }
    }

    class Customize(
        private val launcher: LawnchairLauncher,
        private val appInfo: ModelAppInfo,
        itemInfo: ItemInfo,
        originalView: View,
    ) : SystemShortcut<LawnchairLauncher>(R.drawable.ic_edit, R.string.action_customize, launcher, itemInfo, originalView) {

        override fun onClick(v: View) {
            val outObj = Array<Any?>(1) { null }
            var icon = Utilities.loadFullDrawableWithoutTheme(launcher, appInfo, 0, 0, outObj)
            if (mItemInfo.screenId != NO_ID && Utilities.ATLEAST_T) {
                val adaptiveIcon = icon as? AdaptiveIconDrawable
                    ?: LauncherIcons.obtain(launcher).use { it.wrapToAdaptiveIcon(icon) }
                if (adaptiveIcon != null) {
                    val themeController = ThemeManager.INSTANCE.get(launcher).themeController
                    themeController?.createThemedAdaptiveIcon(
                        launcher,
                        adaptiveIcon,
                        appInfo.bitmap,
                    )?.let {
                        icon = it
                    }
                }
            }
            val launcherActivityInfo = outObj[0] as LauncherActivityInfo?
            if (launcherActivityInfo != null) {
                val defaultTitle = launcherActivityInfo.label.toString()

                AbstractFloatingView.closeAllOpenViews(launcher)
                ComposeBottomSheet.show(
                    context = launcher,
                    allowPartialExpand = true,
                ) {
                    CustomizeAppDialog(
                        icon = icon,
                        defaultTitle = defaultTitle,
                        componentKey = appInfo.toComponentKey(),
                        onClose = { close(true) },
                    )
                }
            } else {
                Toast.makeText(launcher, R.string.activity_not_found, Toast.LENGTH_SHORT).show()
                AbstractFloatingView.closeAllOpenViews(launcher)
            }
        }
    }

    class CustomizeWebApp(
        private val launcher: LawnchairLauncher,
        private val webAppInfo: WebAppInfo,
        itemInfo: ItemInfo,
        originalView: View,
    ) : SystemShortcut<LawnchairLauncher>(
        R.drawable.ic_edit,
        R.string.action_customize,
        launcher,
        itemInfo,
        originalView,
    ) {
        override fun onClick(v: View) {
            val fillDpi = LauncherAppState.getIDP(launcher).fillResIconDpi
            val icon = ShortcutCustomizationHelper.resolveFullDrawableForWebApp(
                launcher,
                webAppInfo,
                fillDpi,
            ) ?: webAppInfo.bitmap.newIcon(launcher)
            val defaultTitle = webAppInfo.defaultLabel.ifBlank {
                webAppInfo.title?.toString().orEmpty()
            }
            AbstractFloatingView.closeAllOpenViews(launcher)
            ComposeBottomSheet.show(
                context = launcher,
                allowPartialExpand = true,
            ) {
                CustomizeAppDialog(
                    icon = icon,
                    defaultTitle = defaultTitle,
                    componentKey = webAppInfo.toComponentKey(),
                    onClose = { close(true) },
                    componentDescription = "${webAppInfo.sourcePackage} (${webAppInfo.shortcutId})",
                )
            }
        }
    }

    class CustomizeShortcut(
        private val launcher: LawnchairLauncher,
        private val workspaceItem: WorkspaceItemInfo,
        originalView: View,
    ) : SystemShortcut<LawnchairLauncher>(
        R.drawable.ic_edit,
        R.string.action_customize,
        launcher,
        workspaceItem,
        originalView,
    ) {
        override fun onClick(v: View) {
            val overrideKey = ShortcutCustomizationHelper.resolveOverrideKey(launcher, workspaceItem)
            if (overrideKey == null) {
                AbstractFloatingView.closeAllOpenViews(launcher)
                return
            }
            val fillDpi = LauncherAppState.getIDP(launcher).fillResIconDpi
            val shortcutInfo: ShortcutInfo? = if (workspaceItem.itemType == ITEM_TYPE_DEEP_SHORTCUT) {
                try {
                    ShortcutKey.fromItemInfo(workspaceItem)
                        ?.buildRequest(launcher)
                        ?.query(ShortcutRequest.ALL)
                        ?.firstOrNull()
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }
            val defaultTitle = if (workspaceItem.itemType == ITEM_TYPE_DEEP_SHORTCUT) {
                shortcutInfo?.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                    ?: workspaceItem.title?.toString().orEmpty()
            } else {
                (workspaceItem.originalTitle ?: workspaceItem.title)?.toString().orEmpty()
            }
            val icon = ShortcutCustomizationHelper.resolveCustomIconDrawable(launcher, overrideKey, fillDpi)
                ?: Utilities.loadFullDrawableWithoutTheme(launcher, workspaceItem, 0, 0, arrayOfNulls(1))
                ?: workspaceItem.bitmap.newIcon(launcher)
            val canPromoteToWebApp = shortcutInfo != null &&
                WebAppRepository.INSTANCE.get(launcher).isEligibleWebAppShortcut(shortcutInfo)

            AbstractFloatingView.closeAllOpenViews(launcher)
            ComposeBottomSheet.show(
                context = launcher,
                allowPartialExpand = true,
            ) {
                CustomizeShortcutDialog(
                    icon = icon,
                    defaultTitle = defaultTitle,
                    componentKey = overrideKey,
                    onClose = { close(true) },
                    shortcutInfo = shortcutInfo,
                    canPromoteToWebApp = canPromoteToWebApp,
                )
            }
        }
    }

    class UninstallWebApp(
        private val activity: ActivityContext,
        itemInfo: ItemInfo,
        originalView: View,
        private val webAppId: String,
        private val user: UserHandle,
        private val label: String,
    ) : SystemShortcut<ActivityContext>(
        R.drawable.ic_uninstall_no_shadow,
        R.string.uninstall_drop_target_label,
        activity,
        itemInfo,
        originalView,
    ) {
        override fun onClick(v: View) {
            AbstractFloatingView.closeAllOpenViews(activity)
            WebAppRepository.INSTANCE.get(activity.asContext())
                .showUninstallConfirmation(activity.asContext(), webAppId, user, label)
        }
    }

    class CustomizeFolder(
        private val launcher: LawnchairLauncher,
        private val folderInfo: FolderInfo,
        private val folderIcon: FolderIcon,
    ) : SystemShortcut<LawnchairLauncher>(
        R.drawable.ic_edit,
        R.string.action_customize,
        launcher,
        folderInfo,
        folderIcon,
    ) {
        override fun onClick(v: View) {
            AbstractFloatingView.closeAllOpenViews(launcher)
            showCustomizeFolderSheet(launcher, folderInfo, folderIcon)
        }
    }

    class ToggleEnlargeFolder(
        private val launcher: LawnchairLauncher,
        folderInfo: FolderInfo,
        private val folderIcon: FolderIcon,
    ) : SystemShortcut<LawnchairLauncher>(
        if (folderInfo.isEnlarged) R.drawable.ic_shrink_folder else R.drawable.ic_enlarge_folder,
        if (folderInfo.isEnlarged) R.string.shrink_folder_action else R.string.enlarge_folder_action,
        launcher,
        folderInfo,
        folderIcon,
    ) {
        override fun onClick(v: View) {
            AbstractFloatingView.closeAllOpenViews(launcher)
            app.lawnchair.folder.EnlargedFolderController.toggleEnlarge(launcher, folderIcon)
        }
    }

    class OpenFolder(
        private val launcher: LawnchairLauncher,
        folderInfo: FolderInfo,
        private val folderIcon: FolderIcon,
    ) : SystemShortcut<LawnchairLauncher>(
        R.drawable.ic_folder,
        R.string.open_folder_action,
        launcher,
        folderInfo,
        folderIcon,
    ) {
        override fun onClick(v: View) {
            AbstractFloatingView.closeAllOpenViews(launcher)
            ItemClickHandler.openFolder(folderIcon)
        }
    }

    class PauseApps(
        target: LawnchairLauncher,
        itemInfo: ItemInfo,
        originalView: View,
    ) : SystemShortcut<LawnchairLauncher>(
        R.drawable.ic_hourglass_top,
        R.string.paused_apps_drop_target_label,
        target,
        itemInfo,
        originalView,
    ) {
        @SuppressLint("NewApi")
        override fun onClick(view: View) {
            val context = view.context
            val packageName = mItemInfo.targetComponent?.packageName ?: return
            val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
            val appInfo = launcherApps.getApplicationInfo(packageName, 0, mItemInfo.user)
            val appLabel = context.packageManager.getApplicationLabel(appInfo)
            AlertDialog.Builder(context)
                .setIcon(R.drawable.ic_hourglass_top)
                .setTitle(context.getString(R.string.pause_apps_dialog_title, appLabel))
                .setMessage(context.getString(R.string.pause_apps_dialog_message, appLabel))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.pause) { _, _ ->
                    try {
                        AppGlobals.getPackageManager().setPackagesSuspendedAsUser(
                            arrayOf(mItemInfo.targetComponent?.packageName ?: ""),
                            true, null, null,
                            SuspendDialogInfo.Builder()
                                .setIcon(R.drawable.ic_hourglass_top)
                                .setTitle(R.string.paused_apps_dialog_title)
                                .setMessage(R.string.paused_apps_dialog_message)
                                .setNeutralButtonAction(SuspendDialogInfo.BUTTON_ACTION_UNSUSPEND)
                                .build(),
                            0,
                            context.opPackageName,
                            context.userId,
                            mItemInfo.user.identifier,
                        )
                    } catch (e: Throwable) {
                        Log.e("LawnchairShortcut", "Failed to pause app", e)
                    }
                }
                .show()
            AbstractFloatingView.closeAllOpenViews(mTarget)
        }
    }

    class UnInstall(private var target: ActivityContext?, private var itemInfo: ItemInfo?, originalView: View?) :
        SystemShortcut<ActivityContext>(
            R.drawable.ic_uninstall_no_shadow,
            R.string.uninstall_drop_target_label,
            target,
            itemInfo,
            originalView,
        ) {

        /**
         * @return the component name that should be uninstalled or null.
         */
        private fun getUninstallTarget(item: ItemInfo?, context: Context): ComponentName? {
            var intent: Intent? = null
            var user: UserHandle? = null
            if (item != null &&
                (item.itemType == ITEM_TYPE_APPLICATION || item.itemType == ITEM_TYPE_TASK)
            ) {
                intent = item.intent
                user = item.user
            }
            if (intent != null) {
                val info: LauncherActivityInfo? =
                    context.getSystemService(LauncherApps::class.java)
                        ?.resolveActivity(intent, user)
                if (info != null && (info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                    return info.componentName
                }
            }
            return null
        }

        override fun onClick(view: View) {
            val info = itemInfo ?: return
            val cn = getUninstallTarget(info, view.context)
            if (SecondaryDropTarget.performUninstall(view.context, cn, info) == null) {
                return
            }
            AbstractFloatingView.closeAllOpenViews(target)
        }
    }

    class OpenInStore(
        target: ActivityContext,
        itemInfo: ItemInfo,
        originalView: View,
        private val packageName: String,
        private val installerPackage: String,
    ) : SystemShortcut<ActivityContext>(
        R.drawable.ic_open_in_store,
        R.string.open_in_store_drop_target_label,
        target,
        itemInfo,
        originalView,
    ) {
        override fun onClick(v: View) {
            dismissTaskMenuView()
            val intent = buildIntent() ?: return
            mTarget.startActivitySafely(v, intent, mItemInfo)
        }

        private fun buildIntent(): Intent? {
            val uri = when (installerPackage) {
                "com.android.vending",
                "org.gdroid.gdroid",
                "com.aurora.store",
                -> "market://details?id=$packageName"

                "org.fdroid.fdroid" -> "https://f-droid.org/packages/$packageName/"

                "com.github.librecaptcha.apps.fdroidclient",
                "com.looker.droidify",
                -> "droidify://details?id=$packageName"

                else -> return null
            }
            return Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(installerPackage)
        }
    }
}
