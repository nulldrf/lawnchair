package app.lawnchair.deck

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherModel
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.AllAppsList
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.ModelTaskController
import com.android.launcher3.model.WorkspaceItemSpaceFinder
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.IntArray
import com.android.launcher3.util.PackageManagerHelper

/**
 * Model task that populates (or reconciles) the workspace with installed apps for the deck layout.
 *
 * Private Space apps are excluded because Launcher3 forbids Private Space items on the workspace.
 * Apps already present on the workspace are skipped, so this also serves as an idempotent
 * reconcile step after restoring a deck snapshot or loading the workspace: it only adds apps
 * that are currently missing.
 *
 * When [PreferenceManager2.deckAutoCategorize] is enabled, new apps join an existing folder with
 * a matching category name when there is one; otherwise categories with multiple apps become new
 * folders and single-app categories go directly on the workspace. When disabled (flat mode), all
 * missing apps are placed directly on the workspace in alphabetical order without folders.
 *
 * [onComplete] is always invoked exactly once, with `true` if anything was added.
 */
class AddAllAppsToWorkspaceTask(
    private val onProgress: ((String) -> Unit)? = null,
    private val onComplete: ((changed: Boolean) -> Unit)? = null,
) : LauncherModel.ModelUpdateTask {

    override fun execute(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
        apps: AllAppsList,
    ) {
        var changed = false
        try {
            changed = addAllApps(taskController, dataModel, apps)
        } finally {
            onComplete?.invoke(changed)
        }
    }

    private fun addAllApps(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
        apps: AllAppsList,
    ): Boolean {
        val context = taskController.context
        val eligibleApps = apps.data.toList().filterNot { isPrivateSpaceUser(context, it.user) }
        if (eligibleApps.isEmpty()) return false

        val autoCategorize = PreferenceManager2.getInstance(context).deckAutoCategorize.firstCached()
        val idp = InvariantDeviceProfile.INSTANCE.get(context)
        val model = LauncherAppState.getInstance(context).model
        val itemSpaceFinder = WorkspaceItemSpaceFinder(dataModel, idp, model)
        val iconCache = taskController.iconCache

        val addedItems = ArrayList<ItemInfo>()
        val addedScreens = IntArray()
        var modifiedExistingFolders = false

        if (!autoCategorize) {
            onProgress?.invoke(context.getString(R.string.deck_adding_apps))
            val sortedApps = eligibleApps.sortedBy { it.title?.toString()?.lowercase().orEmpty() }
            synchronized(dataModel) {
                val workspaceScreens = dataModel.itemsIdMap.collectWorkspaceScreens(context)
                val modelWriter = taskController.getModelWriter()
                sortedApps.forEach { app ->
                    val item = app.makeWorkspaceItem(context) ?: return@forEach
                    if (shortcutExists(dataModel, item.intent, item.user)) return@forEach
                    iconCache.getTitleAndIcon(item, DEFAULT_LOOKUP_FLAG)
                    val coords = itemSpaceFinder.findSpaceForItem(
                        workspaceScreens,
                        addedScreens,
                        addedItems,
                        item.spanX,
                        item.spanY,
                        context,
                    )
                    modelWriter.addItemToDatabase(
                        item,
                        LauncherSettings.Favorites.CONTAINER_DESKTOP,
                        coords[0],
                        coords[1],
                        coords[2],
                    )
                    addedItems.add(item)
                }
            }
            return addedItems.isNotEmpty()
        }

        onProgress?.invoke(context.getString(R.string.deck_categorizing_apps))
        val categorizedApps = categorizeAppsWithSystemAndGoogle(eligibleApps, context)
        if (categorizedApps.isEmpty()) return false

        onProgress?.invoke(context.getString(R.string.deck_adding_apps))

        synchronized(dataModel) {
            val workspaceScreens = dataModel.itemsIdMap.collectWorkspaceScreens(context)
            val modelWriter = taskController.getModelWriter()

            categorizedApps.forEach { (category, categoryApps) ->
                // Skip apps that are already on the workspace or inside a folder
                val newItems = categoryApps
                    .mapNotNull { it.makeWorkspaceItem(context) }
                    .filterNot { shortcutExists(dataModel, it.intent, it.user) }
                    .onEach { iconCache.getTitleAndIcon(it, DEFAULT_LOOKUP_FLAG) }
                if (newItems.isEmpty()) return@forEach

                val existingFolder = findFolderByCategory(dataModel, category)
                when {
                    existingFolder != null -> {
                        // Append to the folder this category already has
                        var rank = (existingFolder.getContents().maxOfOrNull { it.rank } ?: -1) + 1
                        newItems.forEach { item ->
                            item.rank = rank
                            existingFolder.add(item)
                            modelWriter.addOrMoveItemInDatabase(
                                item,
                                existingFolder.id,
                                0,
                                rank % 4,
                                rank / 4,
                            )
                            rank++
                        }
                        modifiedExistingFolders = true
                    }

                    newItems.size == 1 -> {
                        val item = newItems.first()
                        val coords = itemSpaceFinder.findSpaceForItem(
                            workspaceScreens,
                            addedScreens,
                            addedItems,
                            item.spanX,
                            item.spanY,
                            context,
                        )
                        modelWriter.addItemToDatabase(
                            item,
                            LauncherSettings.Favorites.CONTAINER_DESKTOP,
                            coords[0],
                            coords[1],
                            coords[2],
                        )
                        addedItems.add(item)
                    }

                    else -> {
                        val folderInfo = FolderInfo().apply { title = category }
                        newItems.forEach(folderInfo::add)

                        val coords = itemSpaceFinder.findSpaceForItem(
                            workspaceScreens,
                            addedScreens,
                            addedItems,
                            folderInfo.spanX,
                            folderInfo.spanY,
                            context,
                        )
                        modelWriter.addItemToDatabase(
                            folderInfo,
                            LauncherSettings.Favorites.CONTAINER_DESKTOP,
                            coords[0],
                            coords[1],
                            coords[2],
                        )

                        // Folder items are ordered by rank; cellX/cellY are secondary
                        newItems.forEachIndexed { rank, item ->
                            item.rank = rank
                            modelWriter.addItemToDatabase(
                                item,
                                folderInfo.id,
                                0,
                                rank % 4,
                                rank / 4,
                            )
                        }
                        addedItems.add(folderInfo)
                    }
                }
            }
        }

        // The caller triggers a model reload when anything changed, which rebinds both
        // the new top-level items and the contents of folders that were appended to
        return addedItems.isNotEmpty() || modifiedExistingFolders
    }
}

/** Returns true if [user] is Android's Private Space profile. */
fun isPrivateSpaceUser(context: Context, user: UserHandle?): Boolean {
    if (user == null) return false
    return UserCache.getInstance(context).getUserInfo(user).isPrivate()
}

/** Returns the workspace folder whose title matches the given category, if any. */
internal fun findFolderByCategory(dataModel: BgDataModel, category: String): FolderInfo? {
    synchronized(dataModel) {
        dataModel.itemsIdMap.forEach { item ->
            if (item is FolderInfo && item.title?.toString() == category) {
                return item
            }
        }
    }
    return null
}

/**
 * Counts how many workspace items (including inside folders) match the given [intent] and [user].
 */
fun countMatchingWorkspaceItems(
    dataModel: BgDataModel,
    intent: Intent?,
    user: UserHandle,
): Int {
    if (intent == null) {
        return 0
    }

    val compPkgName: String?
    val intentWithPkg: String
    val intentWithoutPkg: String

    if (intent.component != null) {
        compPkgName = intent.component!!.packageName
        if (intent.`package` != null) {
            intentWithPkg = intent.toUri(0)
            intentWithoutPkg = Intent(intent).apply { `package` = null }.toUri(0)
        } else {
            intentWithPkg = Intent(intent).apply { `package` = compPkgName }.toUri(0)
            intentWithoutPkg = intent.toUri(0)
        }
    } else {
        compPkgName = null
        intentWithPkg = intent.toUri(0)
        intentWithoutPkg = intent.toUri(0)
    }

    val isLauncherAppTarget = PackageManagerHelper.isLauncherAppTarget(intent)
    var count = 0

    synchronized(dataModel) {
        dataModel.itemsIdMap.forEach { existingItem ->
            if (existingItem is WorkspaceItemInfo) {
                val existingIntent = existingItem.intent
                if (existingIntent != null && existingItem.user == user) {
                    val copyIntent = Intent(existingIntent)
                    copyIntent.sourceBounds = intent.sourceBounds
                    val s = copyIntent.toUri(0)
                    if (intentWithPkg == s || intentWithoutPkg == s) {
                        count++
                        return@forEach
                    }

                    // Check for existing promise icon with same package name
                    if (isLauncherAppTarget &&
                        existingItem.isPromise() &&
                        existingItem.hasStatusFlag(WorkspaceItemInfo.FLAG_AUTOINSTALL_ICON) &&
                        existingItem.targetComponent != null &&
                        compPkgName != null &&
                        compPkgName == existingItem.targetComponent!!.packageName
                    ) {
                        count++
                    }
                }
            }
        }
    }
    return count
}

/**
 * Returns true if [item] must not be removed from the workspace in Deck mode:
 * folders are always protected, and apps are protected when they are the only
 * remaining copy of that (intent, user) on the workspace (duplicates can be removed).
 */
fun isProtectedDeckItem(context: Context, item: ItemInfo): Boolean {
    if (item.itemType == LauncherSettings.Favorites.ITEM_TYPE_FOLDER) return true
    if (item.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION) return false
    if (item.id == ItemInfo.NO_ID) return false
    val workspaceItem = item as? WorkspaceItemInfo ?: return true
    val dataModel = LauncherAppState.getInstance(context).model.getBgDataModel()
    return countMatchingWorkspaceItems(dataModel, workspaceItem.intent, workspaceItem.user) <= 1
}

/**
 * Returns true if the shortcut already exists on the workspace (or inside a folder).
 * Based on AddWorkspaceItemsTask.shortcutExists
 */
internal fun shortcutExists(
    dataModel: BgDataModel,
    intent: Intent?,
    user: UserHandle,
): Boolean {
    if (intent == null) {
        return true
    }
    return countMatchingWorkspaceItems(dataModel, intent, user) > 0
}

/**
 * Detaches all desktop folders into individual app icons directly on the home screen.
 * Hotseat/dock items are left untouched.
 */
internal class UngroupDeckFoldersTask(
    private val onComplete: ((changed: Boolean) -> Unit)? = null,
) : LauncherModel.ModelUpdateTask {

    override fun execute(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
        apps: AllAppsList,
    ) {
        var changed = false
        try {
            changed = ungroupFolders(taskController, dataModel)
        } finally {
            onComplete?.invoke(changed)
        }
    }

    private fun ungroupFolders(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
    ): Boolean {
        val context = taskController.context
        val idp = InvariantDeviceProfile.INSTANCE.get(context)
        val model = LauncherAppState.getInstance(context).model
        val itemSpaceFinder = WorkspaceItemSpaceFinder(dataModel, idp, model)
        val modelWriter = taskController.getModelWriter()

        val addedItems = ArrayList<ItemInfo>()
        val addedScreens = IntArray()

        synchronized(dataModel) {
            val folders = ArrayList<FolderInfo>()
            dataModel.itemsIdMap.forEach { item ->
                if (item is FolderInfo &&
                    item.container == LauncherSettings.Favorites.CONTAINER_DESKTOP
                ) {
                    folders.add(item)
                }
            }
            if (folders.isEmpty()) return false

            val workspaceScreens = dataModel.itemsIdMap.collectWorkspaceScreens(context)

            val screenOrder = HashMap<Int, Int>()
            for (i in 0 until workspaceScreens.size()) {
                screenOrder[workspaceScreens.get(i)] = i
            }

            val freedPositions = folders
                .map { Triple(it.screenId, it.cellX, it.cellY) }
                .sortedWith(
                    compareBy<Triple<Int, Int, Int>>(
                        { screenOrder[it.first] ?: Int.MAX_VALUE },
                        { it.third },
                        { it.second },
                    ),
                )

            val detachedChildren = ArrayList<ItemInfo>()
            folders.forEach { folder ->
                detachedChildren.addAll(folder.getContents())
                folder.getContents().clear()
                modelWriter.deleteItemFromDatabase(folder, "Deck flat mode ungroup")
            }

            detachedChildren.sortWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { it.title?.toString().orEmpty() },
            )

            detachedChildren.forEachIndexed { index, child ->
                child.rank = 0
                if (index < freedPositions.size) {
                    val (screenId, cellX, cellY) = freedPositions[index]
                    modelWriter.moveItemInDatabase(
                        child,
                        LauncherSettings.Favorites.CONTAINER_DESKTOP,
                        screenId,
                        cellX,
                        cellY,
                    )
                } else {
                    val coords = itemSpaceFinder.findSpaceForItem(
                        workspaceScreens,
                        addedScreens,
                        addedItems,
                        child.spanX,
                        child.spanY,
                        context,
                    )
                    modelWriter.moveItemInDatabase(
                        child,
                        LauncherSettings.Favorites.CONTAINER_DESKTOP,
                        coords[0],
                        coords[1],
                        coords[2],
                    )
                }
                addedItems.add(child)
            }
        }
        return true
    }
}

/**
 * Groups unfoldered desktop app icons into category folders (matching existing folders
 * or creating new ones for categories with 2+ apps).
 */
internal class GroupDeckAppsIntoFoldersTask(
    private val onComplete: ((changed: Boolean) -> Unit)? = null,
) : LauncherModel.ModelUpdateTask {

    override fun execute(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
        apps: AllAppsList,
    ) {
        var changed = false
        try {
            changed = groupApps(taskController, dataModel, apps)
        } finally {
            onComplete?.invoke(changed)
        }
    }

    private fun groupApps(
        taskController: ModelTaskController,
        dataModel: BgDataModel,
        apps: AllAppsList,
    ): Boolean {
        val context = taskController.context
        val eligibleApps = apps.data.toList().filterNot { isPrivateSpaceUser(context, it.user) }
        val categorizedApps = categorizeAppsWithSystemAndGoogle(eligibleApps, context)
        if (categorizedApps.isEmpty()) return false

        val categoryByComponentUser = HashMap<Pair<android.content.ComponentName, UserHandle>, String>()
        categorizedApps.forEach { (category, appList) ->
            appList.forEach { app ->
                val component = app.componentName ?: return@forEach
                categoryByComponentUser[component to app.user] = category
            }
        }

        val modelWriter = taskController.getModelWriter()
        var changed = false

        synchronized(dataModel) {
            val groupedDesktopApps = LinkedHashMap<String, MutableList<WorkspaceItemInfo>>()
            dataModel.itemsIdMap.forEach { item ->
                if (item is WorkspaceItemInfo &&
                    item.container == LauncherSettings.Favorites.CONTAINER_DESKTOP &&
                    item.itemType == LauncherSettings.Favorites.ITEM_TYPE_APPLICATION
                ) {
                    val component = item.targetComponent ?: return@forEach
                    val category = categoryByComponentUser[component to item.user] ?: return@forEach
                    groupedDesktopApps.getOrPut(category) { mutableListOf() }.add(item)
                }
            }

            groupedDesktopApps.forEach { (category, items) ->
                val existingFolder = findFolderByCategory(dataModel, category)
                when {
                    existingFolder != null -> {
                        var rank = (existingFolder.getContents().maxOfOrNull { it.rank } ?: -1) + 1
                        items.forEach { item ->
                            item.rank = rank
                            existingFolder.add(item)
                            modelWriter.moveItemInDatabase(
                                item,
                                existingFolder.id,
                                0,
                                rank % 4,
                                rank / 4,
                            )
                            rank++
                        }
                        changed = true
                    }

                    items.size >= 2 -> {
                        val anchor = items.first()
                        val folderInfo = FolderInfo().apply { title = category }
                        modelWriter.addItemToDatabase(
                            folderInfo,
                            LauncherSettings.Favorites.CONTAINER_DESKTOP,
                            anchor.screenId,
                            anchor.cellX,
                            anchor.cellY,
                        )
                        items.forEachIndexed { rank, item ->
                            item.rank = rank
                            folderInfo.add(item)
                            modelWriter.moveItemInDatabase(
                                item,
                                folderInfo.id,
                                0,
                                rank % 4,
                                rank / 4,
                            )
                        }
                        changed = true
                    }
                }
            }
        }
        return changed
    }
}
