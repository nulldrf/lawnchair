package app.lawnchair.backup

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Process
import android.util.Log
import app.lawnchair.DeviceProfileOverrides
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.GridType
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.DatabaseHelper
import com.android.launcher3.model.DeviceGridState
import com.android.launcher3.model.ModelDbController
import com.android.launcher3.pm.UserCache
import com.android.launcher3.provider.RestoreDbTask
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URISyntaxException
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NovaBackupConverter(
    private val context: Context,
    private val uri: Uri,
) {

    companion object {
        private const val TAG = "NovaBackupConverter"
        private const val NOVA_XML = "nova.xml"
        private const val NOVA_DB = "nova.db"
        private const val NOVA_CONTAINER_DESKTOP = -100
        private const val NOVA_CONTAINER_HOTSEAT = -101
        private const val FOLDER_PAGE_RANK_OFFSET = 1_000
        private const val FOLDER_ROW_RANK_OFFSET = 100
        private const val NOVA_TEMP_DIR_PREFIX = "nova_"
        private const val NOVA_WORKSPACE_DB = "nova_workspace.db"
        private const val NOVA_TABLE_FAVORITES = "favorites"
        private const val NOVA_XML_TAG_STRING = "string"
        private const val NOVA_XML_TAG_INT = "int"
        private const val NOVA_XML_ATTR_NAME = "name"
        private const val NOVA_XML_ATTR_VALUE = "value"
        private const val NOVA_XML_KEY_DESKTOP_GRID = "desktop_grid"
        private const val NOVA_XML_KEY_ICON_PACK = "theme_icon_pack"
        private const val NOVA_XML_KEY_DOCK_COLS = "dock_grid_cols"
        private const val NOVA_ICON_PACK_MIN_PARTS = 3
        private const val NOVA_ICON_PACK_PACKAGE_INDEX = 2
        private const val NOVA_COL_ID = "_id"
        private const val NOVA_COL_CONTAINER = "container"
        private const val NOVA_COL_ITEM_TYPE = "itemType"
        private const val NOVA_COL_TITLE = "title"
        private const val NOVA_COL_INTENT = "intent"
        private const val NOVA_COL_CELL_X = "cellX"
        private const val NOVA_COL_CELL_Y = "cellY"
        private const val NOVA_COL_SCREEN = "screen"
        private const val NOVA_COL_SPAN_X = "spanX"
        private const val NOVA_COL_SPAN_Y = "spanY"
        private const val NOVA_COL_ICON = "icon"
        private const val NOVA_COL_APP_WIDGET_PROVIDER = "appWidgetProvider"
        private const val NOVA_SMART_FOLDER_MARKER = "FOLDER%3A-"
    }

    private val novaGridRegex = Regex("(\\d+)x(\\d+)")

    data class NovaBackupInfo(
        val columns: Int?,
        val rows: Int?,
        val hotseatCount: Int?,
        val appCount: Int,
        val widgetCount: Int,
        val folderCount: Int,
        val shortcutCount: Int,
        val iconPackPackage: String?,
        val iconPackLabel: String?,
    )

    private data class NovaConfig(
        val columns: Int?,
        val rows: Int?,
        val dockCols: Int?,
        val iconPackPackage: String?,
    )

    private data class ItemCounts(
        val apps: Int,
        val widgets: Int,
        val folders: Int,
        val shortcuts: Int,
    )

    private data class ImportedDeepShortcut(
        val packageName: String,
        val shortcutId: String,
    ) {
        fun toLauncherIntentUri(): String = ShortcutKey.makeIntent(shortcutId, packageName).toUri(0)
    }

    suspend fun parseInfo(): NovaBackupInfo = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "$NOVA_TEMP_DIR_PREFIX${UUID.randomUUID()}")
        tempDir.mkdirs()

        try {
            extractFromZip(uri, tempDir, setOf(NOVA_XML, NOVA_DB))

            val xmlFile = File(tempDir, NOVA_XML)
            val dbFile = File(tempDir, NOVA_DB)
            require(xmlFile.exists() && dbFile.exists()) { "Missing $NOVA_XML or $NOVA_DB" }

            val novaConfig = parseNovaConfig(xmlFile)
            val (apps, widgets, folders, shortcuts) = countItems(dbFile)

            NovaBackupInfo(
                columns = novaConfig.columns,
                rows = novaConfig.rows,
                hotseatCount = novaConfig.dockCols,
                appCount = apps,
                widgetCount = widgets,
                folderCount = folders,
                shortcutCount = shortcuts,
                iconPackPackage = novaConfig.iconPackPackage,
                iconPackLabel = novaConfig.iconPackPackage?.let { packageName ->
                    resolveIconPackLabel(packageName)
                },
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    suspend fun convertAndRestore(info: NovaBackupInfo) = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "$NOVA_TEMP_DIR_PREFIX${UUID.randomUUID()}")
        tempDir.mkdirs()

        try {
            extractFromZip(uri, tempDir, setOf(NOVA_DB))

            val novaDbFile = File(tempDir, NOVA_DB)
            require(novaDbFile.exists()) { "Missing $NOVA_DB" }

            val stagedDbFile = File(tempDir, NOVA_WORKSPACE_DB)
            val importedDeepShortcuts = createRestoredDb(novaDbFile, stagedDbFile)

            val prefs = PreferenceManager2.getInstance(context)
            val previousGridPrefs = GridPrefsSnapshot.capture(prefs, context)
            val effectiveColumns = info.columns ?: prefs.workspaceColumns.firstCached(prefs)
            val effectiveRows = info.rows ?: prefs.workspaceRows.firstCached(prefs)
            val effectiveHotseat = info.hotseatCount ?: prefs.hotseatColumns.firstCached(prefs)
            val gridInfo = DeviceProfileOverrides.DBGridInfo(
                numHotseatColumns = effectiveHotseat,
                numRows = effectiveRows,
                numColumns = effectiveColumns,
            )
            val gridState = DeviceGridState(
                effectiveColumns,
                effectiveRows,
                effectiveHotseat,
                InvariantDeviceProfile.TYPE_PHONE,
                gridInfo.dbFile,
                GridType.GRID_TYPE_ANY,
            )

            var dbInstalled = false
            val recovery = runOnModelExecutor {
                DatabaseRecovery.capture(context, InvariantDeviceProfile.INSTANCE.get(context).dbFile)
            }
            try {
                applyGridToLawnchairPrefs(effectiveColumns, effectiveRows, effectiveHotseat, gridState)
                runOnModelExecutor {
                    installRestoredDatabase(stagedDbFile, gridInfo.dbFile, recovery)
                }
                dbInstalled = true
                recovery.commit()
            } catch (t: Throwable) {
                runCatching {
                    runOnModelExecutor {
                        recovery.rollbackDatabases(context, t)
                        recovery.finishRollback(t)
                    }
                }
                previousGridPrefs.restore(prefs, context)
                throw t
            }

            if (dbInstalled) {
                prefs.batchEdit {
                    info.iconPackPackage?.let { this[prefs.iconPackPackage.key] = it }
                    // Disable Smartspace so imported top row does not overlap onboarding widget.
                    this[prefs.enableSmartspace.key] = false
                }
                prefs.flushBlocking()
                pinImportedDeepShortcuts(importedDeepShortcuts)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private suspend fun <T> runOnModelExecutor(block: () -> T): T {
        val executor = com.android.launcher3.util.Executors.MODEL_EXECUTOR
        if (android.os.Looper.myLooper() == executor.looper) {
            return block()
        }
        val deferred = kotlinx.coroutines.CompletableDeferred<T>()
        executor.execute {
            try {
                deferred.complete(block())
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            }
        }
        return deferred.await()
    }

    private data class GridPrefsSnapshot(
        val columns: Int?,
        val rows: Int?,
        val hotseat: Int?,
        val dbFile: String,
    ) {
        fun restore(prefs: PreferenceManager2, context: Context) {
            prefs.batchEdit {
                if (columns != null) this[prefs.workspaceColumns.key] = columns else remove(prefs.workspaceColumns.key)
                if (rows != null) this[prefs.workspaceRows.key] = rows else remove(prefs.workspaceRows.key)
                if (hotseat != null) this[prefs.hotseatColumns.key] = hotseat else remove(prefs.hotseatColumns.key)
            }
            prefs.flushBlocking()
            InvariantDeviceProfile.INSTANCE.get(context).onPreferencesChanged(context)
            InvariantDeviceProfile.INSTANCE.get(context).dbFile = dbFile
        }

        companion object {
            fun capture(prefs: PreferenceManager2, context: Context): GridPrefsSnapshot {
                val cached = prefs.getCachedPreferences()
                return GridPrefsSnapshot(
                    columns = cached[prefs.workspaceColumns.key],
                    rows = cached[prefs.workspaceRows.key],
                    hotseat = cached[prefs.hotseatColumns.key],
                    dbFile = InvariantDeviceProfile.INSTANCE.get(context).dbFile,
                )
            }
        }
    }

    private class DatabaseRecovery private constructor(
        private val previousDbFile: String,
        private val recovery: File,
        private val originalFiles: List<Pair<File, File>>,
        private val pendingRestoreFiles: List<Pair<File, File>>,
    ) {
        private val preservedTargetFiles = mutableListOf<Pair<File, File>>()
        private var targetDbFile: String? = null
        private var installed = false
        private var canCleanUp = true

        fun incomingFile(): File = File(recovery, "incoming.db")

        fun prepareTarget(context: Context, dbFile: String) {
            targetDbFile = dbFile
            val target = context.getDatabasePath(dbFile)
            val isOriginal = dbFile == previousDbFile
            DB_SUFFIXES.forEachIndexed { index, suffix ->
                val original = File(target.path + suffix)
                if (original.exists()) {
                    val saved = File(recovery, "target-$index")
                    check(original.renameTo(saved)) { "Unable to preserve launcher database: $original" }
                    if (!isOriginal) {
                        preservedTargetFiles += original to saved
                    }
                }
            }
        }

        fun markInstalled() {
            installed = true
        }

        fun commit() {
            runCatching { recovery.deleteRecursively() }
        }

        fun rollbackDatabases(context: Context, failure: Throwable) {
            runRollback(failure) {
                com.android.launcher3.LauncherAppState.getInstance(context).model.modelDbController.closeOpenHelper()
            }
            val dbNamesToClean = buildSet {
                add(previousDbFile)
                targetDbFile?.let { if (installed) add(it) }
            }
            dbNamesToClean.forEach { name ->
                val database = context.getDatabasePath(name)
                DB_SUFFIXES.forEach { suffix ->
                    runRollback(failure) {
                        val file = File(database.path + suffix)
                        check(!file.exists() || file.delete()) { "Unable to remove launcher database file: $file" }
                    }
                }
            }
            preservedTargetFiles.asReversed().forEach { (original, saved) ->
                runRollback(failure) { check(saved.renameTo(original)) { "Unable to recover $original" } }
            }
            originalFiles.asReversed().forEach { (original, saved) ->
                runRollback(failure) { check(saved.renameTo(original)) { "Unable to recover $original" } }
            }
        }

        fun finishRollback(failure: Throwable) {
            pendingRestoreFiles.asReversed().forEach { (original, saved) ->
                runRollback(failure) { check(saved.renameTo(original)) { "Unable to recover pending restore: $original" } }
            }
            if (canCleanUp) {
                runCatching { recovery.deleteRecursively() }
            } else {
                Log.e(TAG, "Launcher database rollback failed; recovery files kept at ${recovery.path}", failure)
            }
        }

        private fun runRollback(failure: Throwable, action: () -> Unit) {
            try {
                action()
            } catch (rollbackFailure: Throwable) {
                canCleanUp = false
                failure.addSuppressed(rollbackFailure)
            }
        }

        companion object {
            private val DB_SUFFIXES = listOf("", "-journal", "-wal", "-shm")

            fun capture(context: Context, previousDbFile: String): DatabaseRecovery {
                val directory = requireNotNull(context.getDatabasePath(previousDbFile).parentFile).apply { mkdirs() }
                val recovery = kotlin.io.path.createTempDirectory(directory.toPath(), ".nova-install-").toFile()
                val originalFiles = mutableListOf<Pair<File, File>>()
                val pendingRestoreFiles = mutableListOf<Pair<File, File>>()
                try {
                    com.android.launcher3.LauncherAppState.getInstance(context).model.modelDbController.closeOpenHelper()
                    val previousDatabase = context.getDatabasePath(previousDbFile)
                    DB_SUFFIXES.forEachIndexed { index, suffix ->
                        val original = File(previousDatabase.path + suffix)
                        if (original.exists()) {
                            val saved = File(recovery, "original-$index")
                            original.copyTo(saved)
                            originalFiles += original to saved
                        }
                    }
                    if (previousDbFile != LawnchairBackup.RESTORED_DB_FILE_NAME) {
                        val pendingRestore = context.getDatabasePath(LawnchairBackup.RESTORED_DB_FILE_NAME)
                        DB_SUFFIXES.forEachIndexed { index, suffix ->
                            val original = File(pendingRestore.path + suffix)
                            if (original.exists()) {
                                val saved = File(recovery, "pending-$index")
                                check(original.renameTo(saved)) { "Unable to preserve pending restore: $original" }
                                pendingRestoreFiles += original to saved
                            }
                        }
                    }
                    return DatabaseRecovery(previousDbFile, recovery, originalFiles, pendingRestoreFiles)
                } catch (failure: Throwable) {
                    DatabaseRecovery(previousDbFile, recovery, emptyList(), pendingRestoreFiles).finishRollback(failure)
                    throw failure
                }
            }
        }
    }

    private fun installRestoredDatabase(source: File, databaseName: String, recovery: DatabaseRecovery) {
        val target = context.getDatabasePath(databaseName)
        val incoming = recovery.incomingFile()
        source.copyTo(incoming, overwrite = true)
        com.android.launcher3.LauncherAppState.getInstance(context).model.modelDbController.closeOpenHelper()
        recovery.prepareTarget(context, databaseName)
        check(incoming.renameTo(target)) { "Unable to install imported launcher database" }
        recovery.markInstalled()
        val controller = ModelDbController(context)
        try {
            check(RestoreDbTask.performRestore(context, controller)) { "Unable to restore imported layout" }
            controller.clearEmptyDbFlag()
        } finally {
            controller.closeOpenHelper()
        }
    }

    private fun resolveIconPackLabel(packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    private fun applyGridToLawnchairPrefs(
        columns: Int,
        rows: Int,
        hotseatCount: Int,
        gridState: DeviceGridState,
    ) {
        val prefs = PreferenceManager2.getInstance(context)
        prefs.batchEdit {
            this[prefs.workspaceColumns.key] = columns
            this[prefs.workspaceRows.key] = rows
            this[prefs.hotseatColumns.key] = hotseatCount
        }
        prefs.flushBlocking()
        val idp = InvariantDeviceProfile.INSTANCE.get(context)
        idp.onPreferencesChanged(context)
        idp.dbFile = gridState.dbFile
        gridState.writeToPrefs(context, true)
        gridState.writeToPrefs(context)
    }

    private fun parseNovaConfig(xmlFile: File): NovaConfig {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val root = doc.documentElement
        var columns: Int? = null
        var rows: Int? = null
        var dockCols: Int? = null
        var iconPackPackage: String? = null

        val stringNodes = root.getElementsByTagName(NOVA_XML_TAG_STRING)
        for (i in 0 until stringNodes.length) {
            val node = stringNodes.item(i)
            val name = node.attributes.getNamedItem(NOVA_XML_ATTR_NAME)?.nodeValue ?: continue
            val text = node.textContent ?: continue
            when (name) {
                NOVA_XML_KEY_DESKTOP_GRID -> {
                    val match = novaGridRegex.find(text) ?: continue
                    rows = match.groupValues[1].toIntOrNull() ?: continue
                    columns = match.groupValues[2].toIntOrNull() ?: continue
                }

                NOVA_XML_KEY_ICON_PACK -> {
                    val parts = text.split(":")
                    if (parts.size >= NOVA_ICON_PACK_MIN_PARTS) iconPackPackage = parts[NOVA_ICON_PACK_PACKAGE_INDEX]
                }
            }
        }

        val intNodes = root.getElementsByTagName(NOVA_XML_TAG_INT)
        for (i in 0 until intNodes.length) {
            val node = intNodes.item(i)
            val name = node.attributes.getNamedItem(NOVA_XML_ATTR_NAME)?.nodeValue ?: continue
            val value = node.attributes.getNamedItem(NOVA_XML_ATTR_VALUE)?.nodeValue?.toIntOrNull() ?: continue
            if (name == NOVA_XML_KEY_DOCK_COLS) dockCols = value
        }

        return NovaConfig(columns, rows, dockCols, iconPackPackage)
    }

    private fun countItems(dbFile: File): ItemCounts {
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return db.use {
            it.rawQuery(
                """SELECT $NOVA_COL_ITEM_TYPE, COUNT(*) FROM $NOVA_TABLE_FAVORITES
                    WHERE $NOVA_COL_ITEM_TYPE != -1
                    AND ($NOVA_COL_CONTAINER = $NOVA_CONTAINER_DESKTOP
                        OR $NOVA_COL_CONTAINER = $NOVA_CONTAINER_HOTSEAT
                        OR $NOVA_COL_CONTAINER >= 0
                        OR $NOVA_COL_CONTAINER <= -200)
                    GROUP BY $NOVA_COL_ITEM_TYPE""",
                null,
            ).use { cursor ->
                var apps = 0
                var widgets = 0
                var folders = 0
                var shortcuts = 0
                while (cursor.moveToNext()) {
                    val type = cursor.getInt(0)
                    val count = cursor.getInt(1)
                    when (type) {
                        Favorites.ITEM_TYPE_APPLICATION -> apps += count
                        Favorites.ITEM_TYPE_APPWIDGET, Favorites.ITEM_TYPE_CUSTOM_APPWIDGET -> widgets += count
                        Favorites.ITEM_TYPE_FOLDER -> folders += count
                        Favorites.ITEM_TYPE_SHORTCUT, Favorites.ITEM_TYPE_DEEP_SHORTCUT -> shortcuts += count
                    }
                }
                ItemCounts(apps, widgets, folders, shortcuts)
            }
        }
    }

    private fun createRestoredDb(
        novaDbFile: File,
        targetDbFile: File,
    ): Map<String, Set<String>> {
        val profileId = UserCache.INSTANCE.get(context)
            .getSerialNumberForUser(Process.myUserHandle())
        val importedDeepShortcuts = mutableMapOf<String, MutableSet<String>>()

        val targetDb = SQLiteDatabase.openOrCreateDatabase(targetDbFile, null)
        targetDb.use { db ->
            db.version = DatabaseHelper.SCHEMA_VERSION
            Favorites.addTableToDb(db, profileId, false)

            val novaDb = SQLiteDatabase.openDatabase(
                novaDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
            )
            novaDb.use { src ->
                db.beginTransaction()
                try {
                    insertNovaItems(src, db, profileId, importedDeepShortcuts)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
        return importedDeepShortcuts.mapValues { (_, shortcutIds) -> shortcutIds.toSet() }
    }

    private fun insertNovaItems(
        src: SQLiteDatabase,
        db: SQLiteDatabase,
        profileId: Long,
        importedDeepShortcuts: MutableMap<String, MutableSet<String>>,
    ) {
        val smartFolderMap = buildSmartFolderMap(src)

        src.rawQuery(
            "SELECT * FROM $NOVA_TABLE_FAVORITES WHERE $NOVA_COL_ITEM_TYPE != -1",
            null,
        ).use { cursor ->
            val now = System.currentTimeMillis()

            while (cursor.moveToNext()) {
                val novaId = cursor.getInt(cursor.getColumnIndexOrThrow(NOVA_COL_ID))
                val novaContainer = cursor.getInt(cursor.getColumnIndexOrThrow(NOVA_COL_CONTAINER))
                val itemType = cursor.getInt(cursor.getColumnIndexOrThrow(NOVA_COL_ITEM_TYPE))

                val isDesktop = novaContainer == NOVA_CONTAINER_DESKTOP
                val isHotseat = novaContainer == NOVA_CONTAINER_HOTSEAT
                val isFolderChild = novaContainer >= 0
                val isSmartFolderChild = novaContainer in smartFolderMap

                if (!isDesktop && !isHotseat && !isFolderChild && !isSmartFolderChild) continue

                val container = when {
                    isDesktop -> Favorites.CONTAINER_DESKTOP
                    isHotseat -> Favorites.CONTAINER_HOTSEAT
                    isSmartFolderChild -> smartFolderMap.getValue(novaContainer)
                    else -> novaContainer
                }

                val title = getStringOrNull(cursor, NOVA_COL_TITLE)
                /* TODO: Lawnchair folder synchronization support
                 *        For nova parity:
                 *           Sync folder contents from allapps to workspace, or workspace to allapps
                 *        ImplNote:
                 *           Check folder with intent: #Intent;component=com.teslacoilsw.launcher/FOLDER%3A-20X;end
                 *           X being category ID that are defined in drawer_group table
                 */
                val rawIntent = getStringOrNull(cursor, NOVA_COL_INTENT)
                val component = rawIntent?.let { runCatching { Intent.parseUri(it, 0).component }.getOrNull() }
                if (component?.packageName == "com.teslacoilsw.launcher" &&
                    component.className == "com.teslacoilsw.launcher.preferences.SettingsActivity"
                ) {
                    continue
                }
                val importedDeepShortcut = if (itemType == Favorites.ITEM_TYPE_DEEP_SHORTCUT) {
                    parseNovaDeepShortcut(rawIntent)?.also { shortcut ->
                        importedDeepShortcuts.getOrPut(shortcut.packageName) { mutableSetOf() }
                            .add(shortcut.shortcutId)
                    }
                } else {
                    null
                }
                val intent = importedDeepShortcut?.toLauncherIntentUri() ?: rawIntent
                val cellX = cursor.getDouble(cursor.getColumnIndexOrThrow(NOVA_COL_CELL_X)).toInt()
                val cellY = cursor.getDouble(cursor.getColumnIndexOrThrow(NOVA_COL_CELL_Y)).toInt()
                val screen = if (isHotseat) cellX else cursor.getInt(cursor.getColumnIndexOrThrow(NOVA_COL_SCREEN))
                val spanX = cursor.getDouble(cursor.getColumnIndexOrThrow(NOVA_COL_SPAN_X)).toInt().coerceAtLeast(1)
                val spanY = cursor.getDouble(cursor.getColumnIndexOrThrow(NOVA_COL_SPAN_Y)).toInt().coerceAtLeast(1)
                val icon = getBlobOrNull(cursor, NOVA_COL_ICON)
                val appWidgetProvider = getStringOrNull(cursor, NOVA_COL_APP_WIDGET_PROVIDER)
                val rank = when {
                    isFolderChild || isSmartFolderChild -> calculateFolderRank(screen, cellX, cellY)
                    isHotseat -> screen
                    else -> 0
                }

                db.execSQL(
                    """INSERT INTO favorites (
                        _id, title, intent, container, screen, cellX, cellY,
                        spanX, spanY, itemType, appWidgetId, icon,
                        appWidgetProvider, modified, restored, profileId,
                        rank, options, appWidgetSource
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, -1, ?, ?, ?, 0, ?, ?, 0, -1)""",
                    arrayOf(
                        novaId,
                        title,
                        intent,
                        container,
                        screen,
                        cellX,
                        if (isHotseat) 0 else cellY,
                        spanX,
                        spanY,
                        itemType,
                        icon,
                        appWidgetProvider,
                        now,
                        profileId,
                        rank,
                    ),
                )
            }
        }
    }

    private fun pinImportedDeepShortcuts(importedDeepShortcuts: Map<String, Set<String>>) {
        if (importedDeepShortcuts.isEmpty()) return

        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        val user = Process.myUserHandle()

        importedDeepShortcuts.forEach { (packageName, shortcutIds) ->
            val pinnedShortcutIds = linkedSetOf<String>()
            val currentPinnedShortcuts = ShortcutRequest(context, user)
                .forPackage(packageName)
                .query(ShortcutRequest.PINNED or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
            if (currentPinnedShortcuts.wasSuccess()) {
                currentPinnedShortcuts.mapTo(pinnedShortcutIds) { it.id }
            }
            pinnedShortcutIds.addAll(shortcutIds)

            try {
                launcherApps.pinShortcuts(packageName, pinnedShortcutIds.toList(), user)
            } catch (e: SecurityException) {
                Log.w(TAG, "Failed to pin imported deep shortcuts for $packageName", e)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Failed to pin imported deep shortcuts for $packageName", e)
            }
        }
    }

    private fun getStringOrNull(cursor: android.database.Cursor, column: String): String? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
    }

    private fun getBlobOrNull(cursor: android.database.Cursor, column: String): ByteArray? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getBlob(idx) else null
    }

    private fun extractFromZip(uri: Uri, destDir: File, fileNames: Set<String>) {
        val normalizedTargets = fileNames.associateBy { it.lowercase() }
        val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: run {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Unable to open backup URI")
                object : FileInputStream(pfd.fileDescriptor) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            runCatching { pfd.close() }
                        }
                    }
                }
            }
        val destCanonical = destDir.canonicalPath
        stream.use { fis ->
            ZipInputStream(fis.buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val baseName = entry.name.substringAfterLast('/').lowercase()
                        val targetName = normalizedTargets[baseName]
                        if (targetName != null) {
                            val outFile = File(destDir, targetName)
                            require(outFile.canonicalPath.startsWith(destCanonical + File.separator)) {
                                "Zip entry outside target dir: ${entry.name}"
                            }
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        }
    }

    private fun calculateFolderRank(screen: Int, cellX: Int, cellY: Int): Int {
        return (screen * FOLDER_PAGE_RANK_OFFSET) + (cellY * FOLDER_ROW_RANK_OFFSET) + cellX
    }

    /**
     * Get smart folder header rows from favorites table and builds a mapping from the smart folder
     * container ID (-20X) to the folder row's _id.
     *
     * X being category ID that are defined in drawer_group table
     */
    private fun buildSmartFolderMap(src: SQLiteDatabase): Map<Int, Int> {
        val map = mutableMapOf<Int, Int>()
        src.rawQuery(
            """SELECT $NOVA_COL_ID, $NOVA_COL_INTENT FROM $NOVA_TABLE_FAVORITES
                WHERE $NOVA_COL_ITEM_TYPE = ${Favorites.ITEM_TYPE_FOLDER}
                AND $NOVA_COL_CONTAINER = $NOVA_CONTAINER_DESKTOP
                AND $NOVA_COL_INTENT LIKE '%$NOVA_SMART_FOLDER_MARKER%'""",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val folderId = cursor.getInt(0)
                val intentUri = cursor.getString(1) ?: continue
                val smartContainerId = extractSmartFolderContainerId(intentUri)
                if (smartContainerId != null) {
                    map[smartContainerId] = folderId
                }
            }
        }
        return map
    }

    /**
     * Get smart folder container ID from a Nova folder intent URI.
     * `#Intent;component=com.teslacoilsw.launcher/FOLDER%3A-208;end` -> -208
     */
    private fun extractSmartFolderContainerId(intentUri: String): Int? {
        val marker = "FOLDER%3A"
        val idx = intentUri.indexOf(marker)
        if (idx < 0) return null
        val afterMarker = intentUri.substring(idx + marker.length)
        val numStr = afterMarker.takeWhile { it == '-' || it.isDigit() }
        return numStr.toIntOrNull()
    }

    private fun parseNovaDeepShortcut(intentUri: String?): ImportedDeepShortcut? {
        if (intentUri.isNullOrEmpty()) return null

        val intent = try {
            Intent.parseUri(intentUri, 0)
        } catch (_: URISyntaxException) {
            return null
        }

        val packageName = intent.`package` ?: intent.component?.packageName ?: return null
        val shortcutId = intent.getStringExtra(ShortcutKey.EXTRA_SHORTCUT_ID) ?: return null
        return ImportedDeepShortcut(packageName, shortcutId)
    }

    /*
     * Glossary: drawer_group
     *
     * The drawer_group table define app drawer tabs (groups) in Nova.
     * This table is the following category from category_id in drawer_group table:
     * 1. null (known as: "Apps", for items that belong to main profile)
     * 2. null (known as: "Work", for items that belong to work profile)
     * 3. ENTERTAINMENT
     * 4. FINANCE
     * 5. FOOD
     * 6. GAMES
     * 7. SHOPPING
     * 8. SOCIAL
     * 9. TRAVEL
     *
     * Note: This table is related to the appgroups table which is a table that already assigns apps
     *       to these categories.
     *
     * Note: Nova assigns items to these categories by crowdsourcing,
     *       unlike our Flowerpot (v1) Azalea system that needs to be constantly updated manually.
     */
}
