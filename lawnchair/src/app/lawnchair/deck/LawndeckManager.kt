package app.lawnchair.deck

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.UserHandle
import android.util.Log
import app.lawnchair.flowerpot.Flowerpot
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.R
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.BgDataModel
import com.android.launcher3.model.DeviceGridState
import com.android.launcher3.model.ModelTaskController
import com.android.launcher3.model.WorkspaceItemSpaceFinder
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.ApplicationInfoWrapper
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.util.IntArray
import java.io.File
import java.util.Properties
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Manages the deck (drawerless) layout: switching between the regular and deck
 * workspace databases, populating the deck with categorized or flat apps, and keeping
 * newly installed apps placed on the workspace while the deck is active.
 */
class LawndeckManager(private val context: Context) {

    suspend fun enableLawndeck(
        onProgress: ((String) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        // Always refresh the regular-layout snapshot so disabling later restores the
        // layout the user had just now, not the one from the first time deck was enabled
        createBackup(BACKUP_DEFAULT)
        if (backupExists(BACKUP_LAWNDECK)) {
            onProgress?.invoke(context.getString(R.string.deck_restoring_layout))
            restoreBackup(BACKUP_LAWNDECK)
        }
        // Populate the deck. On first enable this adds every app; after restoring a
        // snapshot it adds the apps that were installed while the deck was disabled
        // (apps already on the workspace are skipped)
        addAllAppsToWorkspace(onProgress)
    }

    suspend fun disableLawndeck() = withContext(Dispatchers.IO) {
        if (backupExists(BACKUP_DEFAULT)) {
            createBackup(BACKUP_LAWNDECK)
            restoreBackup(BACKUP_DEFAULT)
        }
    }

    /**
     * Reorganizes the existing Deck workspace when the user toggles "Group apps into folders":
     * - When [enabled] is false, detaches all desktop folders into individual app icons on the home screen.
     * - When [enabled] is true, groups unfoldered desktop apps into category folders.
     */
    suspend fun setAutoCategorize(enabled: Boolean) = withContext(Dispatchers.IO) {
        val model = LauncherAppState.getInstance(context).model
        val changed = CompletableDeferred<Boolean>()
        model.loadAsync { dataModel ->
            if (dataModel == null) {
                Log.w(TAG, "Cannot reorganize deck folders: launcher model failed to load")
                changed.complete(false)
            } else {
                model.enqueueModelUpdateTask(
                    if (enabled) {
                        GroupDeckAppsIntoFoldersTask { changed.complete(it) }
                    } else {
                        UngroupDeckFoldersTask { changed.complete(it) }
                    },
                )
            }
        }
        if (changed.await()) {
            // Wait for all ModelWriter DB operations enqueued on MODEL_EXECUTOR to finish
            // before forcing a workspace reload.
            val flushed = CompletableDeferred<Unit>()
            MODEL_EXECUTOR.execute { flushed.complete(Unit) }
            flushed.await()
            withContext(Dispatchers.Main) { model.forceReload() }
        }
    }

    private suspend fun addAllAppsToWorkspace(onProgress: ((String) -> Unit)?) {
        val model = LauncherAppState.getInstance(context).model
        val changed = CompletableDeferred<Boolean>()
        // Make sure the model is loaded first (it is unloaded right after a restore):
        // enqueueModelUpdateTask silently drops tasks while the model is not loaded,
        // which would leave the deferred hanging forever
        model.loadAsync { dataModel ->
            if (dataModel == null) {
                Log.w(TAG, "Cannot populate deck: launcher model failed to load")
                changed.complete(false)
            } else {
                model.enqueueModelUpdateTask(
                    AddAllAppsToWorkspaceTask(onProgress) { changed.complete(it) },
                )
            }
        }
        if (changed.await()) {
            withContext(Dispatchers.Main) { model.forceReload() }
        }
    }

    /**
     * Runs [block] on [MODEL_EXECUTOR] so DB closing and file swapping cannot race with an
     * in-flight [com.android.launcher3.model.LoaderTask] or ModelWriter operation.
     */
    private suspend fun <T> runOnModelExecutor(block: () -> T): T {
        if (Looper.myLooper() == MODEL_EXECUTOR.looper) {
            return block()
        }
        val deferred = CompletableDeferred<T>()
        MODEL_EXECUTOR.execute {
            try {
                deferred.complete(block())
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            }
        }
        return deferred.await()
    }

    /**
     * Snapshots every grid database (the user may have several from grid-size changes)
     * along with the current [DeviceGridState], so a later restore knows which grid
     * this snapshot belongs to.
     */
    private suspend fun createBackup(suffix: String) = runCatching {
        runOnModelExecutor {
            LauncherAppState.getInstance(context).model.modelDbController.closeOpenHelper()
            val dir = databasesDir()
            deleteBackup(suffix)
            gridDbNames().forEach { name ->
                File(dir, name).copyTo(File(dir, "${suffix}_$name"), overwrite = true)
                DB_SIDE_SUFFIXES.forEach { side ->
                    val sideFile = File(dir, "$name$side")
                    if (sideFile.exists()) {
                        sideFile.copyTo(File(dir, "${suffix}_$name$side"), overwrite = true)
                    }
                }
            }
            writeGridState(suffix)
        }
    }.onFailure { Log.e(TAG, "Failed to create backup: $suffix", it) }

    private suspend fun restoreBackup(suffix: String) = runCatching {
        runOnModelExecutor {
            LauncherAppState.getInstance(context).model.modelDbController.closeOpenHelper()
            val dir = databasesDir()
            val prefix = "${suffix}_"
            val backups = dir.listFiles().orEmpty()
                .filter { it.name.startsWith(prefix) && GRID_DB_PATTERN.matches(it.name.removePrefix(prefix)) }
            check(backups.isNotEmpty()) { "No backup found for suffix: $suffix" }

            val restoredNames = backups.map { backup ->
                val name = backup.name.removePrefix(prefix)
                // Delete stale SQLite side files first: a leftover journal/wal could roll back
                // (and corrupt) the freshly restored database
                DB_SIDE_SUFFIXES.forEach { side -> File(dir, "$name$side").delete() }
                backup.copyTo(File(dir, name), overwrite = true)
                DB_SIDE_SUFFIXES.forEach { side ->
                    val backupSide = File(dir, "$prefix$name$side")
                    if (backupSide.exists()) {
                        backupSide.copyTo(File(dir, "$name$side"), overwrite = true)
                    }
                }
                name
            }

            val recordedState = readGridState(suffix)
            if (recordedState != null) {
                // Grid DBs created after this snapshot belong to the other layout mode;
                // remove them so launcher can't pick up a stale layout from them
                gridDbNames().filterNot { it in restoredNames }.forEach { context.deleteDatabase(it) }

                val idp = InvariantDeviceProfile.INSTANCE.get(context)
                if (recordedState.dbFile != idp.dbFile && recordedState.dbFile in restoredNames) {
                    // The grid changed while this snapshot was inactive. Point the migration
                    // source prefs at the restored grid so launcher migrates it into the
                    // current grid natively on the next workspace load.
                    recordedState.writeToPrefs(context)
                }
            }
        }

        // Do NOT run RestoreDbTask.performRestore here: it is for cross-device cloud backups
        // and marks every widget (including Smartspace) as FLAG_ID_NOT_VALID, causing LoaderTask
        // to drop them on reload. Local same-device snapshots already have valid widget IDs.
        withContext(Dispatchers.Main) {
            LauncherAppState.getInstance(context).model.forceReload()
        }
    }.onFailure { Log.e(TAG, "Failed to restore backup: $suffix", it) }

    private fun backupExists(suffix: String): Boolean {
        val dbName = readGridState(suffix)?.dbFile
            ?: InvariantDeviceProfile.INSTANCE.get(context).dbFile
        return File(databasesDir(), "${suffix}_$dbName").exists()
    }

    private fun deleteBackup(suffix: String) {
        databasesDir().listFiles().orEmpty()
            .filter { it.name.startsWith("${suffix}_launcher") }
            .forEach { it.delete() }
        gridStateFile(suffix).delete()
    }

    private fun databasesDir(): File = context.getDatabasePath(InvariantDeviceProfile.INSTANCE.get(context).dbFile).parentFile!!

    /** Grid databases present on disk, covering both AOSP and Lawnchair naming schemes. */
    private fun gridDbNames(): List<String> = databasesDir().listFiles().orEmpty()
        .map { it.name }
        .filter { GRID_DB_PATTERN.matches(it) }

    private fun writeGridState(suffix: String) {
        val state = DeviceGridState(InvariantDeviceProfile.INSTANCE.get(context))
        val props = Properties().apply {
            setProperty(KEY_COLUMNS, state.columns.toString())
            setProperty(KEY_ROWS, state.rows.toString())
            setProperty(KEY_HOTSEAT, state.numHotseat.toString())
            setProperty(KEY_DEVICE_TYPE, state.deviceType.toString())
            setProperty(KEY_DB_FILE, state.dbFile)
            setProperty(KEY_GRID_TYPE, state.gridType.toString())
        }
        gridStateFile(suffix).outputStream().use { props.store(it, null) }
    }

    private fun readGridState(suffix: String): DeviceGridState? {
        val file = gridStateFile(suffix)
        if (!file.exists()) return null
        return runCatching {
            val props = Properties().apply { file.inputStream().use(::load) }
            DeviceGridState(
                props.getProperty(KEY_COLUMNS).toInt(),
                props.getProperty(KEY_ROWS).toInt(),
                props.getProperty(KEY_HOTSEAT).toInt(),
                props.getProperty(KEY_DEVICE_TYPE).toInt(),
                props.getProperty(KEY_DB_FILE),
                props.getProperty(KEY_GRID_TYPE).toInt(),
            )
        }.onFailure { Log.e(TAG, "Failed to read grid state for backup: $suffix", it) }.getOrNull()
    }

    private fun gridStateFile(suffix: String): File = File(databasesDir(), "${suffix}_grid_state.properties")

    /**
     * Adds all missing launcher activities for a newly installed or re-enabled package
     * to the workspace (into a matching category folder when auto-categorize is on, or
     * directly onto the workspace otherwise) and rebinds the UI immediately.
     *
     * Called from the model thread while deck layout is enabled.
     */
    fun addNewlyInstalledApp(
        packageName: String,
        user: UserHandle,
        taskController: ModelTaskController,
        dataModel: BgDataModel,
    ) {
        // Private Space apps cannot live on the workspace
        if (isPrivateSpaceUser(context, user)) return

        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        val activities = launcherApps.getActivityList(packageName, user)
        if (activities.isEmpty()) return

        val autoCategorize = PreferenceManager2.getInstance(context).deckAutoCategorize.firstCached()
        val modelWriter = taskController.getModelWriter()
        val iconCache = taskController.iconCache
        val idp = InvariantDeviceProfile.INSTANCE.get(context)
        val model = LauncherAppState.getInstance(context).model
        val itemSpaceFinder = WorkspaceItemSpaceFinder(dataModel, idp, model)

        val addedTopLevelItems = ArrayList<ItemInfo>()
        val addedScreens = IntArray()
        var modifiedExistingFolder = false

        synchronized(dataModel) {
            val workspaceScreens = dataModel.itemsIdMap.collectWorkspaceScreens(context)

            for (activityInfo in activities) {
                val appInfo = AppInfo(context, activityInfo, user)
                val workspaceItem = appInfo.makeWorkspaceItem(context) ?: continue
                if (shortcutExists(dataModel, workspaceItem.intent, user)) continue

                iconCache.getTitleAndIcon(workspaceItem, DEFAULT_LOOKUP_FLAG)

                val existingFolder = if (autoCategorize) {
                    resolveCategory(appInfo, packageName)?.let { findFolderByCategory(dataModel, it) }
                } else {
                    null
                }

                if (existingFolder != null) {
                    // Folder items are ordered by rank; the new item goes last
                    val rank = (existingFolder.getContents().maxOfOrNull { it.rank } ?: -1) + 1
                    workspaceItem.rank = rank
                    existingFolder.add(workspaceItem)
                    modelWriter.addOrMoveItemInDatabase(
                        workspaceItem,
                        existingFolder.id,
                        0,
                        rank % 4,
                        rank / 4,
                    )
                    modifiedExistingFolder = true
                } else {
                    val coords = itemSpaceFinder.findSpaceForItem(
                        workspaceScreens,
                        addedScreens,
                        addedTopLevelItems,
                        workspaceItem.spanX,
                        workspaceItem.spanY,
                        context,
                    )
                    modelWriter.addItemToDatabase(
                        workspaceItem,
                        LauncherSettings.Favorites.CONTAINER_DESKTOP,
                        coords[0],
                        coords[1],
                        coords[2],
                    )
                    addedTopLevelItems.add(workspaceItem)
                }
            }
        }

        if (modifiedExistingFolder) {
            MAIN_EXECUTOR.execute { model.forceReload() }
        } else if (addedTopLevelItems.isNotEmpty()) {
            taskController.scheduleCallbackTask { cb -> cb.bindItemsAdded(addedTopLevelItems) }
        }
    }

    /** Determines the deck category: Google Apps > System Apps > Flowerpot categories. */
    private fun resolveCategory(appInfo: AppInfo, packageName: String): String? {
        val intent = appInfo.intent
        return when {
            packageName.startsWith("com.google.") -> "Google Apps"

            intent != null && ApplicationInfoWrapper(context, intent).isSystem() -> "System Apps"

            else -> Flowerpot.Manager.getInstance(context)
                .categorizeApps(listOf(appInfo))
                .keys
                .firstOrNull()
        }
    }

    companion object {
        private const val TAG = "LawndeckManager"
        private const val BACKUP_DEFAULT = "bk"
        private const val BACKUP_LAWNDECK = "lawndeck"
        private val DB_SIDE_SUFFIXES = listOf("-journal", "-wal", "-shm")

        private const val KEY_COLUMNS = "columns"
        private const val KEY_ROWS = "rows"
        private const val KEY_HOTSEAT = "hotseat"
        private const val KEY_DEVICE_TYPE = "deviceType"
        private const val KEY_DB_FILE = "dbFile"
        private const val KEY_GRID_TYPE = "gridType"

        /**
         * Matches grid db files in both naming schemes:
         * AOSP ("launcher.db", "launcher_4_by_5.db") and
         * Lawnchair ("launcher_<rows>_<columns>_<hotseat>.db")
         */
        private val GRID_DB_PATTERN = Regex("""launcher(_\d+_by_\d+|_\d+_\d+_\d+)?\.db""")
    }
}
