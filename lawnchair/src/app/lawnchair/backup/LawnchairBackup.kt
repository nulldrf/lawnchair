package app.lawnchair.backup

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.util.Xml
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import app.lawnchair.DeviceProfileOverrides
import app.lawnchair.LawnchairProto.BackupInfo
import app.lawnchair.data.AppDatabase
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.util.hasFlag
import app.lawnchair.util.restartLauncher
import app.lawnchair.util.scaleDownTo
import app.lawnchair.util.scaleDownToDisplaySize
import app.lawnchair.wallpaper.WallpaperColorsCompat
import app.lawnchair.wallpaper.WallpaperManagerCompat
import app.lawnchair.widget.model.WidgetStackManager
import com.android.launcher3.BuildConfig
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherFiles
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.model.DeviceGridState
import com.android.launcher3.model.ModelDbController
import com.android.launcher3.provider.RestoreDbTask
import com.android.launcher3.qsb.QsbContainerView
import com.google.protobuf.Timestamp
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlSerializer

class LawnchairBackup(
    private val context: Context,
    private val uri: Uri,
) {
    lateinit var info: BackupInfo
    var screenshot: Bitmap? = null
    var wallpaper: Bitmap? = null
    private var isLegacyLcbkp: Boolean = false

    suspend fun readInfoAndPreview() {
        var parsedInfo: BackupInfo? = null
        var legacyMetaBytes: ByteArray? = null
        var tmpScreenshot: Bitmap? = null
        var tmpWallpaper: Bitmap? = null
        var hasLauncherDb = false
        var hasPrefsXml = false

        readZipEntries { entryName, input ->
            val baseName = entryName.substringAfterLast('/')
            when {
                entryName == INFO_FILE_NAME || baseName == INFO_FILE_NAME -> {
                    parsedInfo = BackupInfo.newBuilder().mergeFrom(input).build()
                }

                entryName == LegacyBackupCompat.LEGACY_META_FILE_NAME ||
                    baseName == LegacyBackupCompat.LEGACY_META_FILE_NAME -> {
                    legacyMetaBytes = input.readBytes()
                }

                entryName == SCREENSHOT_FILE_NAME || baseName == SCREENSHOT_FILE_NAME -> {
                    tmpScreenshot = BitmapFactory.decodeStream(input)
                }

                entryName == WALLPAPER_FILE_NAME || baseName == WALLPAPER_FILE_NAME -> {
                    tmpWallpaper = BitmapFactory.decodeStream(input)
                }

                baseName == LAUNCHER_DB_FILE_NAME -> {
                    hasLauncherDb = true
                }

                baseName == PREFS_FILE_NAME || LegacyBackupCompat.isLegacyPrefsXmlEntry(entryName) -> {
                    hasPrefsXml = true
                }
            }
        }

        val resolvedInfo = parsedInfo
            ?: legacyMetaBytes?.let { bytes ->
                isLegacyLcbkp = true
                LegacyBackupCompat.parseLegacyLcbkpInfo(
                    input = bytes.inputStream(),
                    previewWidth = tmpScreenshot?.width ?: 0,
                    previewHeight = tmpScreenshot?.height ?: 0,
                )
            }
            ?: if (hasLauncherDb || hasPrefsXml || tmpWallpaper != null) {
                // Fallback for minimal archives missing metadata header.
                isLegacyLcbkp = true
                var inferredContents = 0
                if (hasLauncherDb || hasPrefsXml) inferredContents = inferredContents or INCLUDE_LAYOUT_AND_SETTINGS
                if (tmpWallpaper != null) inferredContents = inferredContents or INCLUDE_WALLPAPER
                BackupInfo.newBuilder()
                    .setLawnchairVersion(9_00_00_00)
                    .setBackupVersion(0)
                    .setCreatedAt(Timestamp.newBuilder().setSeconds(System.currentTimeMillis() / 1000L).build())
                    .setContents(inferredContents)
                    .setPreviewWidth(tmpScreenshot?.width ?: 0)
                    .setPreviewHeight(tmpScreenshot?.height ?: 0)
                    .build()
            } else {
                throw IOException("Backup archive missing $INFO_FILE_NAME and ${LegacyBackupCompat.LEGACY_META_FILE_NAME}")
            }

        info = resolvedInfo
        val size = max(
            max(info.previewWidth, info.previewHeight),
            max(tmpScreenshot?.width ?: 0, tmpScreenshot?.height ?: 0),
        ).coerceIn(1, 4000)
        screenshot = tmpScreenshot?.scaleDownTo(size)
        wallpaper = tmpWallpaper?.scaleDownToDisplaySize(context)
    }

    /**
     * Restores the selected contents; the caller then restarts the app.
     *
     * The layout and settings are only staged here. [applyPendingRestore] moves them into place
     * when the app next starts, before anything has read them, like Launcher3's own restore: this
     * process holds them in memory (SharedPreferences, DataStore, open databases) and would write
     * that state back over files restored underneath it, losing e.g. the backup's grid size.
     */
    suspend fun restore(selectedContents: Int) {
        val contents = selectedContents and info.contents
        val stageLayout = contents.hasFlag(INCLUDE_LAYOUT_AND_SETTINGS)
        val stagingDir = pendingRestoreDir(context)
        if (stageLayout) {
            withContext(Dispatchers.IO) {
                stagingDir.deleteRecursively()
                stagingDir.mkdirs()
            }
        }
        val knownFiles = if (stageLayout) getFiles(context, forRestore = true).keys else emptySet()
        var wroteExactPrefs = false
        var stagedLegacyPrefsFile: File? = null

        readZipEntries { entryName, input ->
            if (!isSafeEntryName(entryName)) {
                Log.w(TAG, "Skipping unsafe ZIP entry: $entryName")
                return@readZipEntries
            }
            if (contents.hasFlag(INCLUDE_WALLPAPER) &&
                (entryName == WALLPAPER_FILE_NAME || entryName.substringAfterLast('/') == WALLPAPER_FILE_NAME)
            ) {
                val bitmap = BitmapFactory.decodeStream(input)
                if (bitmap != null) {
                    WallpaperManager.getInstance(context).setBitmap(bitmap)
                }
                return@readZipEntries
            }
            if (!stageLayout) return@readZipEntries

            when {
                entryName in knownFiles -> {
                    val outFile = File(stagingDir, entryName)
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out -> input.copyTo(out) }
                    if (entryName == PREFS_FILE_NAME) wroteExactPrefs = true
                }

                entryName.startsWith("$CUSTOM_ICONS_ARCHIVE_DIR/") -> {
                    val name = entryName.removePrefix("$CUSTOM_ICONS_ARCHIVE_DIR/")
                    if (isSingleSafeFileName(name)) {
                        val outFile = File(File(stagingDir, CUSTOM_ICONS_ARCHIVE_DIR), name)
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> input.copyTo(out) }
                    }
                }

                entryName.startsWith("$CUSTOM_FONTS_ARCHIVE_DIR/") -> {
                    val name = entryName.removePrefix("$CUSTOM_FONTS_ARCHIVE_DIR/")
                    if (isSingleSafeFileName(name)) {
                        val outFile = File(File(stagingDir, CUSTOM_FONTS_ARCHIVE_DIR), name)
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> input.copyTo(out) }
                    }
                }

                entryName.startsWith("$LAWNDECK_ARCHIVE_DIR/") -> {
                    val name = entryName.removePrefix("$LAWNDECK_ARCHIVE_DIR/")
                    if (isSingleSafeFileName(name)) {
                        val outFile = File(File(stagingDir, LAWNDECK_ARCHIVE_DIR), name)
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> input.copyTo(out) }
                    }
                }

                !wroteExactPrefs && LegacyBackupCompat.isLegacyPrefsXmlEntry(entryName) -> {
                    val rawLegacy = File(stagingDir, LEGACY_PREFS_TEMP_FILE_NAME)
                    rawLegacy.parentFile?.mkdirs()
                    rawLegacy.outputStream().use { out -> input.copyTo(out) }
                    stagedLegacyPrefsFile = rawLegacy
                }

                isLegacyLcbkp && entryName.substringAfterLast('/') == LAUNCHER_DB_FILE_NAME -> {
                    val outFile = File(stagingDir, LAUNCHER_DB_FILE_NAME)
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out -> input.copyTo(out) }
                }
            }
        }

        if (stageLayout) {
            withContext(Dispatchers.IO) {
                var effectiveInfo = info
                val legacyPrefs = stagedLegacyPrefsFile
                if (!wroteExactPrefs && legacyPrefs != null && legacyPrefs.exists()) {
                    val translatedPrefs = File(stagingDir, PREFS_FILE_NAME)
                    val xmlHint = runCatching {
                        LegacyBackupCompat.translateLegacyPrefsXml(legacyPrefs, translatedPrefs)
                    }.getOrElse {
                        Log.w(TAG, "Failed translating legacy prefs XML", it)
                        LegacyBackupCompat.LegacyGridHint()
                    }
                    legacyPrefs.delete()
                    effectiveInfo = enrichInfoWithGridHint(effectiveInfo, xmlHint)
                }

                val stagedDb = File(stagingDir, LAUNCHER_DB_FILE_NAME)
                if (stagedDb.exists() && effectiveInfo.workspaceColumns <= 0 &&
                    effectiveInfo.gridState.gridSize.isBlank()
                ) {
                    val dbHint = LegacyBackupCompat.inferGridFromDb(stagedDb)
                    effectiveInfo = enrichInfoWithGridHint(effectiveInfo, dbHint)
                }

                File(stagingDir, INFO_FILE_NAME).outputStream().use { effectiveInfo.writeTo(it) }
                // Written last, so only a completely staged restore is ever applied.
                // The marker holds an ID for this restore, see rollBackSwap.
                File(stagingDir, PENDING_RESTORE_READY_FILE_NAME).writeText(UUID.randomUUID().toString())
            }
        }
    }

    private fun enrichInfoWithGridHint(
        base: BackupInfo,
        hint: LegacyBackupCompat.LegacyGridHint,
    ): BackupInfo {
        val builder = base.toBuilder()
        if (builder.workspaceColumns <= 0 && hint.columns != null) {
            builder.workspaceColumns = hint.columns
        }
        if (builder.workspaceRows <= 0 && hint.rows != null) {
            builder.workspaceRows = hint.rows
        }
        if (builder.hotseatColumns <= 0 && hint.hotseatColumns != null) {
            builder.hotseatColumns = hint.hotseatColumns
        }
        if (builder.workspaceColumns > 0 && builder.workspaceRows > 0 && builder.gridState.gridSize.isBlank()) {
            builder.gridState = builder.gridState.toBuilder()
                .setGridSize("${builder.workspaceColumns},${builder.workspaceRows}")
                .setHotseatCount(builder.hotseatColumns.takeIf { it > 0 } ?: 4)
                .build()
        }
        return builder.build()
    }

    private suspend fun readZipEntries(onEntry: suspend (String, InputStream) -> Unit) {
        withContext(Dispatchers.IO) {
            val stream = openBackupInputStream()
            stream.use { inStream ->
                ZipInputStream(inStream.buffered()).use { zipIs ->
                    var entry: ZipEntry?
                    while (true) {
                        entry = zipIs.nextEntry
                        if (entry == null) break
                        if (entry.isDirectory) continue
                        onEntry(entry.name, zipIs)
                    }
                }
            }
        }
    }

    private fun openBackupInputStream(): InputStream {
        // Prefer openInputStream for cloud/virtual SAF providers (Drive, Dropbox, etc.).
        val direct = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        if (direct != null) return direct
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Unable to open backup URI: $uri")
        return object : FileInputStream(pfd.fileDescriptor) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    runCatching { pfd.close() }
                }
            }
        }
    }

    companion object {
        private const val BACKUP_VERSION = 2
        private const val PREFS_FILE_NAME = "${LauncherFiles.SHARED_PREFERENCES_KEY}.xml"
        private const val PREFS_DB_FILE_NAME = "preferences"
        private const val PREFS_DATASTORE_FILE_NAME = "preferences.preferences_pb"
        private const val LEGACY_PREFS_TEMP_FILE_NAME = "legacy_prefs_raw.xml"

        const val INFO_FILE_NAME = "info.pb"
        const val WALLPAPER_FILE_NAME = "wallpaper.png"
        const val SCREENSHOT_FILE_NAME = "screenshot.png"
        const val LAUNCHER_DB_FILE_NAME = "launcher.db"
        const val RESTORED_DB_FILE_NAME = "restored.db"

        private const val CUSTOM_ICONS_DIR_NAME = "custom_icons"
        private const val CUSTOM_FONTS_DIR_NAME = "customFonts"
        private const val CUSTOM_ICONS_ARCHIVE_DIR = "custom_icons"
        private const val CUSTOM_FONTS_ARCHIVE_DIR = "custom_fonts"
        private const val LAWNDECK_ARCHIVE_DIR = "lawndeck"
        private val LAWNDECK_SNAPSHOT_FILE_REGEX = Regex("""^(bk|lawndeck)_(launcher.*\.db|grid_state\.properties)$""")

        private const val TAG = "LawnchairBackup"
        private const val PENDING_RESTORE_DIR_NAME = "pending_restore"
        private const val PENDING_RESTORE_READY_FILE_NAME = "ready"
        private const val PENDING_RESTORE_FINISH_FILE_NAME = "pending_restore_finish.pb"
        private const val RESTORING_SUFFIX = ".restoring"
        private const val STARTED_SUFFIX = ".started"
        private const val FINISH_DONE = "done"
        private const val SWAP_DIR_NAME = "restore_swap"
        private const val SWAP_MOVED_FILE_NAME = "moved"
        private const val SWAP_COMMITTED_FILE_NAME = "committed"
        private const val SWAP_REPLACED_FILE_NAME = "replaced"
        private const val SWAP_STAGING_ID_FILE_NAME = "staging_id"
        private const val SWAP_RETRY_FILE_NAME = "retry"
        private const val SWAP_RETURNED_FILE_NAME = "returned"
        private const val SWAP_VERIFIED_FILE_NAME = "verified"
        private const val SWAP_FAILED_FILE_NAME = "failed"
        private val SQLITE_SIDE_FILE_SUFFIXES = listOf("-journal", "-wal", "-shm")

        // ModelDbController's record that it created an empty launcher database.
        private const val EMPTY_DATABASE_FLAG = "EMPTY_DATABASE_CREATED"
        private const val WORKSPACE_COLUMNS_PREF = "pref_workspaceColumns"
        private const val WORKSPACE_ROWS_PREF = "pref_workspaceRows"
        private const val HOTSEAT_COLUMNS_PREF = "pref_hotseatColumns"

        const val INCLUDE_LAYOUT_AND_SETTINGS = 1 shl 0
        const val INCLUDE_WALLPAPER = 1 shl 1

        const val MIME_TYPE = "application/zip"
        val EXTRA_MIME_TYPES = arrayOf(MIME_TYPE, "application/x-zip", "application/octet-stream")

        val contentOptions = listOf(
            INCLUDE_LAYOUT_AND_SETTINGS to R.string.backup_content_layout_and_settings,
            INCLUDE_WALLPAPER to R.string.backup_content_wallpaper,
        )

        val AUTO_BACKUP_FILENAME_REGEX = Regex(
            """^Lawnchair_Backup_\d{8}_\d{6}.*\.lawnchairbackup(\.zip)?$""",
            RegexOption.IGNORE_CASE,
        )

        fun generateBackupFileName(): String {
            val formatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
            val fileName = "Lawnchair_Backup_${LocalDateTime.now().format(formatter)}"
            return "$fileName.lawnchairbackup"
        }

        fun getFiles(context: Context, forRestore: Boolean): Map<String, File> {
            return mapOf(
                LAUNCHER_DB_FILE_NAME to launcherDbFile(context, forRestore),
                PREFS_FILE_NAME to prefsFile(context),
                PREFS_DB_FILE_NAME to prefsDbFile(context),
                PREFS_DATASTORE_FILE_NAME to prefsDataStoreFile(context),
            )
        }

        /**
         * Moves a restore staged by [restore] into place. Call it when the app starts, before
         * anything reads the launcher's settings or databases, then call [finishPendingRestore]
         * once the app is set up.
         *
         * It's all or nothing. Nothing is replaced unless the staged layout database passes
         * validation and every staged file was first copied next to its destination. The current
         * files are then moved aside, the copies renamed into place, and the moved files are
         * kept until [finishPendingRestore] verifies the restored layout (PR #7806).
         */
        fun applyPendingRestore(context: Context) {
            // Leave a staged restore for later while files from an earlier swap aren't settled.
            val swapSettled = try {
                rollBackSwap(context)
            } catch (t: Throwable) {
                Log.e(TAG, "Couldn't settle an earlier restore; trying again on the next start", t)
                false
            }
            if (!swapSettled) return
            val stagingDir = pendingRestoreDir(context)
            if (!stagingDir.exists()) return
            val replacements = mutableListOf<Pair<File, File>>()
            try {
                // Without the marker, the restore was interrupted while staging.
                if (!File(stagingDir, PENDING_RESTORE_READY_FILE_NAME).exists()) return
                val stagedLauncherDb = File(stagingDir, LAUNCHER_DB_FILE_NAME)
                if (stagedLauncherDb.exists()) {
                    try {
                        BackupLayoutDatabase.validate(context, stagedLauncherDb)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Not restoring the backup: its launcher database failed validation", t)
                        showRestoreFailed(context)
                        return
                    }
                }
                // This restore replaces whatever an earlier one installed, so that one's finishing
                // records must go first; otherwise they'd act on this one. Wait if they can't.
                if (!clearFinishRecords(context)) {
                    Log.e(TAG, "Couldn't clear an earlier restore's records; trying again on the next start")
                    return
                }
                val infoFile = File(stagingDir, INFO_FILE_NAME)
                val gridPrefs = gridPreferences(infoFile)
                getFiles(context, forRestore = true).forEach { (name, destination) ->
                    val staged = File(stagingDir, name)
                    val isPrefsXml = name == PREFS_FILE_NAME
                    val updateGrid = isPrefsXml && gridPrefs.isNotEmpty()
                    if (!staged.exists() && !updateGrid) return@forEach
                    destination.parentFile?.mkdirs()
                    val copy = File(destination.path + RESTORING_SUFFIX)
                    replacements += copy to destination
                    if (isPrefsXml) {
                        // With no preferences in the archive, retain the current settings.
                        val source = staged.takeIf { it.exists() } ?: readablePrefsFile(destination)
                        // Strip EMPTY_DATABASE_CREATED* flags so ModelDbController never wipes the restored DB.
                        rewritePreferences(
                            source = source,
                            destination = copy,
                            removeKey = { key ->
                                key == EMPTY_DATABASE_FLAG ||
                                    key.startsWith("$EMPTY_DATABASE_FLAG@") ||
                                    (updateGrid && key in gridPrefs.keys)
                            },
                        ) {
                            if (updateGrid) {
                                gridPrefs.forEach { (key, value) ->
                                    startTag(null, "int")
                                    attribute(null, "name", key)
                                    attribute(null, "value", value.toString())
                                    endTag(null, "int")
                                }
                            }
                        }
                    } else {
                        staged.copyTo(copy, overwrite = true)
                    }
                }

                // Stage Lawndeck inactive snapshots into databases/ if present in archive.
                val databasesDir = databasesDir(context)
                val stagedLawndeckDir = File(stagingDir, LAWNDECK_ARCHIVE_DIR)
                if (stagedLawndeckDir.isDirectory) {
                    stagedLawndeckDir.listFiles().orEmpty().forEach { staged ->
                        if (staged.isFile && LAWNDECK_SNAPSHOT_FILE_REGEX.matches(staged.name)) {
                            val destination = File(databasesDir, staged.name)
                            destination.parentFile?.mkdirs()
                            val copy = File(destination.path + RESTORING_SUFFIX)
                            staged.copyTo(copy, overwrite = true)
                            replacements += copy to destination
                        }
                    }
                }

                // Stage custom_icons/ and customFonts/ directories if present in archive.
                val stagedIconsDir = File(stagingDir, CUSTOM_ICONS_ARCHIVE_DIR)
                if (stagedIconsDir.isDirectory) {
                    val destIcons = customIconsDir(context)
                    val copyDir = File(destIcons.path + RESTORING_SUFFIX)
                    copyDir.deleteRecursively()
                    stagedIconsDir.copyRecursively(copyDir, overwrite = true)
                    replacements += copyDir to destIcons
                }
                val stagedFontsDir = File(stagingDir, CUSTOM_FONTS_ARCHIVE_DIR)
                if (stagedFontsDir.isDirectory) {
                    val destFonts = customFontsDir(context)
                    val copyDir = File(destFonts.path + RESTORING_SUFFIX)
                    copyDir.deleteRecursively()
                    stagedFontsDir.copyRecursively(copyDir, overwrite = true)
                    replacements += copyDir to destFonts
                }

                // Selectively move aside managed state for the sections included in this backup so
                // stale L16 DataStore/Room/sidecars never shadow older backups, while settings-only,
                // layout-only, and pre-v2 backups never wipe unrelated local state.
                val backupInfo = runCatching { infoFile.inputStream().use { BackupInfo.parseFrom(it) } }.getOrNull()
                val restoreLauncherDb = stagedLauncherDb.exists()
                val restorePrefsDb = File(stagingDir, PREFS_DB_FILE_NAME).exists()
                val restoreSettings = File(stagingDir, PREFS_FILE_NAME).exists() ||
                    File(stagingDir, PREFS_DATASTORE_FILE_NAME).exists() ||
                    restorePrefsDb
                val isV2OrNewer = (backupInfo?.backupVersion ?: 0) >= 2
                val prefsXml = prefsFile(context)
                val dataStorePb = prefsDataStoreFile(context)
                val current = buildList {
                    databasesDir.listFiles { file -> !file.name.endsWith(RESTORING_SUFFIX) }.orEmpty()
                        .filter { file ->
                            if (file.name.startsWith(PREFS_DB_FILE_NAME)) {
                                restoreSettings
                            } else {
                                restoreLauncherDb
                            }
                        }
                        .forEach { add(it) }
                    if (restoreSettings || gridPrefs.isNotEmpty()) {
                        listOf(prefsXml, File("${prefsXml.path}.bak"), dataStorePb, File("${dataStorePb.path}.bak"))
                            .filter { it.exists() }
                            .forEach { add(it) }
                    }
                    val iconsDir = customIconsDir(context)
                    if (iconsDir.exists() && (stagedIconsDir.isDirectory || (isV2OrNewer && restoreLauncherDb))) {
                        add(iconsDir)
                    }
                    val fontsDir = customFontsDir(context)
                    if (fontsDir.exists() && (stagedFontsDir.isDirectory || (isV2OrNewer && restoreLauncherDb))) {
                        add(fontsDir)
                    }
                }

                val swapDir = swapDir(context)
                swapDir.mkdirs()
                // Record what's being replaced first, so a rollback removes exactly those files.
                File(swapDir, SWAP_REPLACED_FILE_NAME).writeText(replacements.joinToString("\n") { it.second.path })
                current.forEach { file ->
                    val aside = File(swapDir, "${file.parentFile!!.name}/${file.name}")
                    aside.parentFile!!.mkdirs()
                    if (!file.renameTo(aside)) throw IOException("Can't move $file aside")
                }
                File(swapDir, SWAP_MOVED_FILE_NAME).createNewFile()
                replacements.forEach { (copy, destination) ->
                    destination.parentFile?.mkdirs()
                    if (!copy.renameTo(destination)) throw IOException("Can't move $copy into place")
                }
                replacements.clear()
                infoFile.copyTo(pendingFinishFile(context), overwrite = true)
                // Which restore this swap installed, so it's never applied again (see rollBackSwap).
                File(stagingDir, PENDING_RESTORE_READY_FILE_NAME).copyTo(
                    File(swapDir, SWAP_STAGING_ID_FILE_NAME),
                    overwrite = true,
                )
                File(swapDir, SWAP_COMMITTED_FILE_NAME).createNewFile()
                // Retire this restore so it can't be applied a second time. The moved files stay
                // until finishPendingRestore has verified the restored layout (PR #7806).
                retireStaging(stagingDir)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to apply the restored backup", t)
                runCatching { rollBackSwap(context) }.onFailure { Log.e(TAG, "Couldn't roll back the restore", it) }
                showRestoreFailed(context)
            } finally {
                replacements.forEach { (copy, _) -> copy.deleteRecursively() }
                // Without its marker, a staging directory that's only partly deleted is never applied.
                File(stagingDir, PENDING_RESTORE_READY_FILE_NAME).delete()
                stagingDir.deleteRecursively()
            }
        }

        /**
         * Settles a swap that [applyPendingRestore] didn't get to the end of. Once it was committed,
         * only the moved-aside files are left to delete, once [finishPendingRestore] has verified
         * the restored layout; until then they're kept. Otherwise (also after a failed
         * verification) the files the swap put in place are removed and the moved files go back
         * where they were. Returns false, keeping what isn't back yet for the next start, if a file
         * can't be moved back or the restored layout isn't verified yet.
         */
        private fun rollBackSwap(context: Context): Boolean {
            val swapDir = swapDir(context)
            if (!swapDir.exists()) return true
            if (swapDir.list().isNullOrEmpty()) return swapDir.delete()
            if (File(swapDir, SWAP_COMMITTED_FILE_NAME).exists()) {
                if (!retireInstalledStaging(context)) return false
                // Until the restored layout is verified, keep the moved originals for rollback.
                if (awaitingVerification(context)) return false
                if (File(swapDir, SWAP_VERIFIED_FILE_NAME).exists() && !clearFinishedRecord(context)) return false
                return deleteWithMarkerLast(swapDir, SWAP_COMMITTED_FILE_NAME)
            }
            if (File(swapDir, SWAP_RETURNED_FILE_NAME).exists()) {
                return deleteWithMarkerLast(swapDir, SWAP_RETURNED_FILE_NAME)
            }
            Log.w(TAG, "Rolling back a restore that didn't complete")
            val failedRestore = File(swapDir, SWAP_FAILED_FILE_NAME).exists()
            if (failedRestore && !retireInstalledStaging(context)) {
                Log.e(TAG, "Couldn't retire the failed restore; trying again on the next start")
                return false
            }
            val destinations = getFiles(context, forRestore = true).values
            destinations.forEach { File(it.path + RESTORING_SUFFIX).deleteRecursively() }
            listOf(customIconsDir(context), customFontsDir(context)).forEach {
                File(it.path + RESTORING_SUFFIX).deleteRecursively()
            }
            if (!clearFinishRecords(context)) {
                Log.e(TAG, "Couldn't clear the rolled-back restore's records; trying again on the next start")
                return false
            }
            val moved = File(swapDir, SWAP_MOVED_FILE_NAME)
            if (moved.exists()) {
                File(swapDir, SWAP_REPLACED_FILE_NAME).takeIf { it.exists() }?.readLines().orEmpty()
                    .filter { it.isNotBlank() }
                    .forEach { File(it).deleteRecursively() }
                if (!moved.delete()) {
                    Log.e(TAG, "Couldn't continue the rollback; trying again on the next start")
                    return false
                }
            }
            if (failedRestore) {
                val databasesDir = databasesDir(context)
                val originalNames = File(swapDir, databasesDir.name).list().orEmpty().toSet()
                val rejected = databasesDir.listFiles { file -> file.name !in originalNames }.orEmpty()
                if (!rejected.map { it.deleteRecursively() }.all { it }) {
                    Log.e(TAG, "Couldn't remove the failed restore's databases; trying again on the next start")
                    return false
                }
                val replacedBackups = File(swapDir, SWAP_REPLACED_FILE_NAME).takeIf { it.exists() }?.readLines().orEmpty()
                    .filter { it.isNotBlank() }
                    .map { File("$it.bak") }
                if (!replacedBackups.all { !it.exists() || it.delete() }) {
                    Log.e(TAG, "Couldn't remove the failed restore's settings backup; trying again on the next start")
                    return false
                }
            }
            val retry = File(swapDir, SWAP_RETRY_FILE_NAME)
            val isRetry = retry.exists() || failedRestore
            val swapStarted = File(swapDir, SWAP_REPLACED_FILE_NAME).takeIf { it.exists() }?.lastModified()
                ?: swapDir.lastModified()
            val originalDirs = (destinations.mapNotNull { it.parentFile } + databasesDir(context) + context.filesDir)
                .associateBy { it.name }
            val placed = mutableListOf<File>()
            var allBack = true
            swapDir.listFiles { file -> file.isDirectory }.orEmpty().forEach { movedDir ->
                val originalDir = originalDirs[movedDir.name] ?: return@forEach
                val movedNames = movedDir.list().orEmpty().toSet()
                movedDir.listFiles().orEmpty().forEach { aside ->
                    val target = File(originalDir, aside.name)
                    if (isRetry && aside.isFile) {
                        SQLITE_SIDE_FILE_SUFFIXES.map { File(target.path + it) }
                            .filter { it.name !in movedNames && it.exists() && it.lastModified() >= swapStarted }
                            .forEach { it.delete() }
                    }
                    if (copyIntoPlace(aside, target)) placed += target else allBack = false
                }
            }
            if (!allBack) {
                placed.forEach { it.deleteRecursively() }
                retry.createNewFile()
                Log.e(TAG, "Couldn't move every file back; trying again on the next start")
                return false
            }
            if (isRetry) clearEmptyDatabaseFlags(context)
            val returned = File(swapDir, SWAP_RETURNED_FILE_NAME)
            returned.createNewFile()
            if (!returned.exists()) return false
            if (failedRestore) showRestoreFailed(context)
            return deleteWithMarkerLast(swapDir, SWAP_RETURNED_FILE_NAME)
        }

        // Copies source over target through a temporary file next to it, so target is either the old
        // file or the complete copy.
        private fun copyIntoPlace(source: File, target: File): Boolean = try {
            val copy = File(target.path + RESTORING_SUFFIX)
            copy.deleteRecursively()
            target.parentFile?.mkdirs()
            source.copyRecursively(copy, overwrite = true)
            if (target.isDirectory) target.deleteRecursively()
            copy.renameTo(target)
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't copy $source back", e)
            false
        }

        private fun clearEmptyDatabaseFlags(context: Context) {
            val source = readablePrefsFile(prefsFile(context)) ?: return
            val copy = File(source.path + RESTORING_SUFFIX)
            try {
                rewritePreferences(
                    source,
                    copy,
                    { it == EMPTY_DATABASE_FLAG || it.startsWith("$EMPTY_DATABASE_FLAG@") },
                )
                if (!copy.renameTo(source)) throw IOException("Can't replace $source")
            } finally {
                copy.delete()
            }
        }

        private fun readablePrefsFile(file: File): File? = File(file.path + ".bak").takeIf { it.exists() } ?: file.takeIf { it.exists() }

        // Removes a staged restore, its "ready" marker first so a partly deleted one is never applied.
        private fun retireStaging(stagingDir: File): Boolean {
            val ready = File(stagingDir, PENDING_RESTORE_READY_FILE_NAME)
            if (ready.exists() && !ready.delete()) return false
            stagingDir.deleteRecursively()
            return true
        }

        /**
         * Deletes a directory with its marker file last, and only once everything else in it is
         * gone, so a deletion that fails or is cut short still has the marker.
         */
        private fun deleteWithMarkerLast(dir: File, marker: String): Boolean {
            val othersGone = dir.listFiles { file -> file.name != marker }.orEmpty()
                .map { it.deleteRecursively() }
                .all { it }
            return othersGone && dir.deleteRecursively()
        }

        private fun showRestoreFailed(context: Context) {
            runCatching { Toast.makeText(context, R.string.backup_restore_error, Toast.LENGTH_LONG).show() }
        }

        /**
         * Completes a restore applied by [applyPendingRestore], once the app is set up:
         * synchronizes DataStore prefs & cross-version default backfills, aligns IDP with the
         * restored grid, preserves verified same-install widget bindings, prepares and verifies
         * the restored launcher database, reconciles widget stacks, remaps Work/Private/Clone
         * profile references in Room and DataStore, and re-pins restored deep shortcuts/PWAs.
         *
         * Runs synchronously before the launcher Activity starts loading so the entire restore
         * completes in a single pass with zero configuration mismatch.
         */
        fun finishPendingRestore(context: Context) {
            val pending = pendingFinishFile(context)
            val started = File(pending.path + STARTED_SUFFIX)
            val swapDir = swapDir(context)
            if (!swapDir.list().isNullOrEmpty() && !File(swapDir, SWAP_COMMITTED_FILE_NAME).exists()) return
            if (started.exists()) {
                if (runCatching { started.readText().trim() }.getOrNull() == FINISH_DONE ||
                    File(swapDir, SWAP_VERIFIED_FILE_NAME).exists()
                ) {
                    if (clearFinishedRecord(context) && retireInstalledStaging(context)) {
                        deleteWithMarkerLast(swapDir, SWAP_COMMITTED_FILE_NAME)
                    }
                    return
                }
                Log.e(TAG, "The last attempt to finish the restore didn't complete; putting the previous layout back")
                failRestore(context)
                return
            }
            if (!pending.exists() || !pending.renameTo(started)) return

            var verified = false
            try {
                val info = started.inputStream().use { BackupInfo.parseFrom(it) }
                val restoredDbFile = launcherDbFile(context, forRestore = true)
                val hasRestoredDb = restoredDbFile.exists()
                val inferredGrid = if (hasRestoredDb && info.workspaceColumns <= 0 && info.gridState.gridSize.isBlank()) {
                    LegacyBackupCompat.inferGridFromDb(restoredDbFile)
                } else {
                    null
                }

                // 1. Apply grid dimensions & cross-version default backfills synchronously to DataStore + SP.
                LegacyBackupCompat.applyGridAndDefaultBackfill(context, info, inferredGrid)

                // 2. Align InvariantDeviceProfile with the restored grid before opening any database.
                val prefs2 = PreferenceManager2.getInstance(context)
                val idp = InvariantDeviceProfile.INSTANCE.get(context)
                val desiredDbFile = DeviceProfileOverrides.DBGridInfo(prefs2).dbFile
                if (idp.dbFile != desiredDbFile) {
                    idp.onPreferencesChanged(context)
                }
                val resolvedGridState = DeviceGridState(idp)
                resolvedGridState.writeToPrefs(context, true)

                if (hasRestoredDb) {
                    // 3. Capture verified same-install widget bindings BEFORE RestoreDbTask marks rows invalid.
                    val localIdentity = BackupInstallationIdentity.getOrNull(context).orEmpty()
                    val liveBindings = if (info.installationId.isNotEmpty() && info.installationId == localIdentity) {
                        RestorableWidgetBindings.capture(context)
                    } else {
                        emptyMap()
                    }
                    val preservedWidgets = if (liveBindings.isNotEmpty()) {
                        collectPreservedWidgets(context, info.installationId, localIdentity, liveBindings)
                    } else {
                        emptyList()
                    }

                    // 4. Perform RestoreDbTask with profile metadata context active so Work/Private/Clone survive.
                    val profileCtx = LegacyBackupCompat.beginRestoreProfileContext(info)
                    val controller = ModelDbController(context)
                    try {
                        check(RestoreDbTask.performRestore(context, controller)) {
                            "The restored launcher database failed verification"
                        }
                        controller.clearEmptyDbFlag()

                        val db = controller.db
                        // 5. Re-apply verified same-install live widget bindings (Google Clock, QSB, tasks.org, etc.).
                        if (preservedWidgets.isNotEmpty() && liveBindings.isNotEmpty()) {
                            runCatching {
                                RestorableWidgetBindings.apply(db, preservedWidgets, liveBindings, profileCtx.serialMapping)
                            }.onFailure { Log.w(TAG, "Failed re-applying preserved widget bindings", it) }
                        }

                        // 6. Reconcile widget stacks after screen-ID compaction & profile remapping.
                        runCatching {
                            WidgetStackManager.reconcileAllStacks(db)
                        }.onFailure { Log.w(TAG, "Failed reconciling widget stacks after restore", it) }

                        // 7. Remap auxiliary Work/Private/Clone references in Room and DataStore.
                        if (profileCtx.serialMapping.isNotEmpty() || profileCtx.userIdMapping.isNotEmpty()) {
                            LegacyBackupCompat.remapAuxiliaryProfileReferences(
                                context = context,
                                serialMapping = profileCtx.serialMapping,
                                userIdMapping = profileCtx.userIdMapping,
                            )
                        }

                        // 8. Re-pin deep shortcuts and restored WebApps when Lawnchair is default launcher.
                        runCatching {
                            LegacyBackupCompat.repinRestoredShortcuts(context, db)
                        }.onFailure { Log.w(TAG, "Failed re-pinning restored shortcuts", it) }

                        // 9. Verify the target DB file exists and opens cleanly.
                        val targetDbPath = context.getDatabasePath(idp.dbFile)
                        check(targetDbPath.exists() && opensAsLauncherDb(targetDbPath)) {
                            "Target launcher database ${idp.dbFile} failed final verification"
                        }
                        verified = true
                    } finally {
                        LegacyBackupCompat.endRestoreProfileContext()
                        runCatching { controller.closeOpenHelper() }
                    }
                } else {
                    verified = true
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to finish restoring the backup; putting the previous layout back", t)
                verified = false
            }

            if (!verified) {
                failRestore(context)
                return
            }

            // Record verified before deleting the finish record so an interrupted cleanup never rolls back.
            runCatching { File(swapDir, SWAP_VERIFIED_FILE_NAME).createNewFile() }
            if (clearFinishedRecord(context) && retireInstalledStaging(context)) {
                deleteWithMarkerLast(swapDir, SWAP_COMMITTED_FILE_NAME)
            }
        }

        private fun collectPreservedWidgets(
            context: Context,
            archivedInstallationId: String,
            localIdentity: String,
            ownedBindings: Map<Int, RestorableWidgetBindings.Binding>,
        ): List<RestorableWidgetBindings.Row> {
            val dbFile = launcherDbFile(context, forRestore = true)
            if (!dbFile.exists()) return emptyList()
            return try {
                SQLiteDatabase.openDatabase(
                    dbFile.path,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                ).use { restoredDb ->
                    RestorableWidgetBindings.collect(
                        restoredDb,
                        archivedInstallationId,
                        localIdentity,
                        ownedBindings,
                        QsbContainerView.getSearchComponentName(context)?.flattenToString(),
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read widget bindings from restored database; falling back to rebinding", e)
                emptyList()
            }
        }

        private fun retireInstalledStaging(context: Context): Boolean {
            val idFile = File(swapDir(context), SWAP_STAGING_ID_FILE_NAME)
            if (!idFile.exists()) return true
            val installedId = runCatching { idFile.readText() }.getOrNull() ?: return false
            val stagingDir = pendingRestoreDir(context)
            val stagedReady = File(stagingDir, PENDING_RESTORE_READY_FILE_NAME)
            if (!stagedReady.isFile) return true
            val stagedId = runCatching { stagedReady.readText() }.getOrNull() ?: return false
            return stagedId != installedId || retireStaging(stagingDir)
        }

        private fun clearFinishedRecord(context: Context): Boolean {
            val started = File(pendingFinishFile(context).path + STARTED_SUFFIX)
            if (started.delete() || !started.exists()) return true
            runCatching { started.writeText(FINISH_DONE) }
            return runCatching { started.readText().trim() }.getOrNull() == FINISH_DONE
        }

        private fun awaitingVerification(context: Context): Boolean {
            if (File(swapDir(context), SWAP_VERIFIED_FILE_NAME).exists()) return false
            val pending = pendingFinishFile(context)
            val started = File(pending.path + STARTED_SUFFIX)
            if (pending.exists()) return true
            return started.exists() && runCatching { started.readText().trim() }.getOrNull() != FINISH_DONE
        }

        private fun failRestore(context: Context) {
            val swapDir = swapDir(context)
            val committed = File(swapDir, SWAP_COMMITTED_FILE_NAME)
            val failed = File(swapDir, SWAP_FAILED_FILE_NAME)
            if (committed.exists() && File(swapDir, SWAP_MOVED_FILE_NAME).exists()) {
                val marked = runCatching { failed.exists() || failed.createNewFile() }.getOrDefault(false)
                if (marked && committed.delete()) {
                    runCatching { restartLauncher(context, flushPreferences = false) }
                        .onFailure { Log.e(TAG, "Couldn't restart for the rollback", it) }
                    return
                }
                Log.e(TAG, "Couldn't mark the failed restore for rollback; trying again on the next start")
                discardRestoredLayout(context)
                showRestoreFailed(context)
                return
            }
            discardRestoredLayout(context)
            showRestoreFailed(context)
            val started = File(pendingFinishFile(context).path + STARTED_SUFFIX)
            if (!clearFinishRecords(context)) runCatching { started.writeText(FINISH_DONE) }
        }

        private fun clearFinishRecords(context: Context): Boolean {
            val pending = pendingFinishFile(context)
            val started = File(pending.path + STARTED_SUFFIX)
            listOf(pending, started).forEach { it.delete() }
            return !pending.exists() && !started.exists()
        }

        private fun opensAsLauncherDb(file: File): Boolean = try {
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ).use { db ->
                db.rawQuery("SELECT COUNT(*) FROM favorites", null).use { it.moveToFirst() }
            }
        } catch (e: Exception) {
            false
        }

        private fun discardRestoredLayout(context: Context) {
            context.getDatabasePath(LAUNCHER_DB_FILE_NAME).parentFile
                ?.listFiles { file -> file.name.startsWith("launcher") || file.name.startsWith(RESTORED_DB_FILE_NAME) }
                ?.forEach { it.delete() }
        }

        private fun pendingFinishFile(context: Context) = File(context.filesDir, PENDING_RESTORE_FINISH_FILE_NAME)

        /**
         * Reads grid preferences from [infoFile], preferring explicit workspace/hotseat column
         * fields over [DeviceGridState.hotseatCount] (which encodes `numDatabaseHotseatIcons`
         * for multi-row / multi-page docks and foldables).
         */
        private fun gridPreferences(infoFile: File): Map<String, Int> {
            val info = infoFile.inputStream().use { BackupInfo.parseFrom(it) }
            val dimensions = info.gridState.gridSize.split(',')
            val columns = info.workspaceColumns.takeIf { it > 0 }
                ?: dimensions.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 }
                ?: return emptyMap()
            val rows = info.workspaceRows.takeIf { it > 0 }
                ?: dimensions.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
                ?: return emptyMap()
            val hotseat = info.hotseatColumns.takeIf { it in 1..12 }
                ?: info.gridState.hotseatCount.takeIf { it in 1..12 }
            return buildMap {
                put(WORKSPACE_COLUMNS_PREF, columns)
                put(WORKSPACE_ROWS_PREF, rows)
                hotseat?.let { put(HOTSEAT_COLUMNS_PREF, it) }
            }
        }

        // Edit the on-disk copy without populating Android's live SharedPreferences cache.
        private fun rewritePreferences(
            source: File?,
            destination: File,
            removeKey: (String) -> Boolean,
            append: XmlSerializer.() -> Unit = {},
        ) {
            destination.outputStream().use { output ->
                val writer = Xml.newSerializer()
                writer.setOutput(output, Charsets.UTF_8.name())
                writer.startDocument(Charsets.UTF_8.name(), true)
                writer.startTag(null, "map")
                source?.inputStream()?.use { input ->
                    val reader = Xml.newPullParser()
                    reader.setInput(input, null)
                    reader.nextTag()
                    reader.require(XmlPullParser.START_TAG, null, "map")
                    while (reader.next() != XmlPullParser.END_DOCUMENT) {
                        if (reader.eventType == XmlPullParser.END_TAG && reader.depth == 1) break
                        when (reader.eventType) {
                            XmlPullParser.START_TAG -> {
                                val key = reader.getAttributeValue(null, "name")
                                if (reader.depth == 2 && key != null && removeKey(key)) {
                                    while (reader.next() != XmlPullParser.END_DOCUMENT &&
                                        (reader.eventType != XmlPullParser.END_TAG || reader.depth != 2)
                                    ) {
                                        // Skip the entire old value, including any nested entries.
                                    }
                                } else {
                                    writer.startTag(null, reader.name)
                                    for (index in 0 until reader.attributeCount) {
                                        writer.attribute(
                                            null,
                                            reader.getAttributeName(index),
                                            reader.getAttributeValue(index),
                                        )
                                    }
                                }
                            }

                            XmlPullParser.END_TAG -> writer.endTag(null, reader.name)

                            XmlPullParser.TEXT -> writer.text(reader.text)
                        }
                    }
                    reader.require(XmlPullParser.END_TAG, null, "map")
                    if (reader.next() != XmlPullParser.END_DOCUMENT) throw IOException("Invalid preferences XML")
                }
                writer.append()
                writer.endTag(null, "map")
                writer.endDocument()
            }
        }

        private fun isSafeEntryName(name: String): Boolean = !name.startsWith("/") && !name.contains("..")

        private fun isSingleSafeFileName(name: String): Boolean = name.isNotEmpty() && !name.contains("/") && !name.contains("\\") && name != "." && name != ".."

        private fun swapDir(context: Context) = File(context.filesDir, SWAP_DIR_NAME)

        private fun databasesDir(context: Context) = context.getDatabasePath(LAUNCHER_DB_FILE_NAME).parentFile!!

        private fun pendingRestoreDir(context: Context) = File(context.filesDir, PENDING_RESTORE_DIR_NAME)

        private fun customIconsDir(context: Context) = File(context.filesDir, CUSTOM_ICONS_DIR_NAME)

        private fun customFontsDir(context: Context) = File(context.filesDir, CUSTOM_FONTS_DIR_NAME)

        @SuppressLint("MissingPermission")
        suspend fun create(context: Context, contents: Int, screenshotBitmap: Bitmap? = null, fileUri: Uri) {
            withContext(Dispatchers.IO) {
                val includeLayout = contents.hasFlag(INCLUDE_LAYOUT_AND_SETTINGS)
                val prefs2 = PreferenceManager2.getInstance(context)

                // Flush all in-memory stores BEFORE snapshotting databases or prefs files.
                if (includeLayout) {
                    prefs2.flush()
                    LauncherPrefs.getPrefs(context).edit().commit()
                    AppDatabase.INSTANCE.get(context).checkpoint()
                }

                val idp = LauncherAppState.getIDP(context)
                val createdAt = Timestamp.newBuilder()
                    .setSeconds(System.currentTimeMillis() / 1000)
                val colorHints = WallpaperManagerCompat.INSTANCE.get(context).wallpaperColors?.colorHints ?: 0
                val wallpaperSupportsDarkText = (colorHints and WallpaperColorsCompat.HINT_SUPPORTS_DARK_TEXT) != 0
                val installationId = if (includeLayout) {
                    BackupInstallationIdentity.getOrNull(context).orEmpty()
                } else {
                    ""
                }
                val infoBuilder = BackupInfo.newBuilder()
                    .setInstallationId(installationId)
                    .setLawnchairVersion(BuildConfig.VERSION_CODE)
                    .setBackupVersion(BACKUP_VERSION)
                    .setCreatedAt(createdAt)
                    .setContents(contents)
                    .setGridState(DeviceGridState(idp).toProtoMessage())
                    .setPreviewWidth(screenshotBitmap?.width ?: 0)
                    .setPreviewHeight(screenshotBitmap?.height ?: 0)
                    .setPreviewDarkText(wallpaperSupportsDarkText)

                if (includeLayout) {
                    infoBuilder
                        .setDbFile(idp.dbFile)
                        .setWorkspaceColumns(prefs2.workspaceColumns.firstCached(prefs2))
                        .setWorkspaceRows(prefs2.workspaceRows.firstCached(prefs2))
                        .setHotseatColumns(prefs2.hotseatColumns.firstCached(prefs2))
                        .setDrawerColumns(
                            prefs2.getCachedPreferences()[prefs2.drawerColumns.key]?.takeIf { it > 0 }
                                ?: idp.numAllAppsColumns,
                        )
                        .addAllProfiles(LegacyBackupCompat.captureProfiles(context))
                }
                val info = infoBuilder.build()

                val staging = createTempDirectory(context.cacheDir.toPath(), "backup-").toFile()
                try {
                    val snapshotFiles = linkedMapOf<String, File>()
                    if (includeLayout) {
                        val liveLauncherDb = launcherDbFile(context, forRestore = false)
                        check(liveLauncherDb.isFile) { "Launcher layout is not ready for backup" }
                        getFiles(context, forRestore = false).forEach { (name, source) ->
                            if (!source.exists()) return@forEach
                            val snapshot = File(staging, name)
                            if (name == LAUNCHER_DB_FILE_NAME || name == PREFS_DB_FILE_NAME) {
                                BackupDatabaseSnapshot.create(source, snapshot)
                            } else {
                                source.copyTo(snapshot, overwrite = true)
                            }
                            snapshotFiles[name] = snapshot
                        }

                        // Snapshot inactive Lawndeck databases & metadata.
                        val dbDir = databasesDir(context)
                        val lawndeckStaging = File(staging, LAWNDECK_ARCHIVE_DIR)
                        dbDir.listFiles().orEmpty()
                            .filter { it.isFile && LAWNDECK_SNAPSHOT_FILE_REGEX.matches(it.name) }
                            .forEach { source ->
                                lawndeckStaging.mkdirs()
                                val snapshot = File(lawndeckStaging, source.name)
                                if (source.name.endsWith(".db")) {
                                    runCatching { BackupDatabaseSnapshot.create(source, snapshot) }
                                        .onFailure { source.copyTo(snapshot, overwrite = true) }
                                } else {
                                    source.copyTo(snapshot, overwrite = true)
                                }
                                snapshotFiles["$LAWNDECK_ARCHIVE_DIR/${source.name}"] = snapshot
                            }

                        // Snapshot custom image icons.
                        val iconsDir = customIconsDir(context)
                        if (iconsDir.isDirectory) {
                            iconsDir.listFiles().orEmpty().filter { it.isFile }.forEach { iconFile ->
                                snapshotFiles["$CUSTOM_ICONS_ARCHIVE_DIR/${iconFile.name}"] = iconFile
                            }
                        }

                        // Snapshot custom fonts.
                        val fontsDir = customFontsDir(context)
                        if (fontsDir.isDirectory) {
                            fontsDir.listFiles().orEmpty().filter { it.isFile }.forEach { fontFile ->
                                snapshotFiles["$CUSTOM_FONTS_ARCHIVE_DIR/${fontFile.name}"] = fontFile
                            }
                        }
                    }

                    val output = openBackupOutputStream(context, fileUri)
                    output.use { stream ->
                        ZipOutputStream(stream.buffered()).use { out ->
                            out.putNextEntry(ZipEntry(INFO_FILE_NAME))
                            info.writeTo(out)

                            if (contents.hasFlag(INCLUDE_WALLPAPER)) {
                                val wallpaperManager = WallpaperManager.getInstance(context)
                                val wallpaperBitmap = wallpaperManager.drawable?.toBitmap()
                                if (wallpaperBitmap != null) {
                                    out.putNextEntry(ZipEntry(WALLPAPER_FILE_NAME))
                                    wallpaperBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                }
                            }
                            if (includeLayout && screenshotBitmap != null) {
                                out.putNextEntry(ZipEntry(SCREENSHOT_FILE_NAME))
                                screenshotBitmap.compress(Bitmap.CompressFormat.PNG, 85, out)
                            }
                            if (includeLayout) {
                                snapshotFiles.forEach { (archiveName, file) ->
                                    if (!file.exists()) return@forEach
                                    out.putNextEntry(ZipEntry(archiveName))
                                    file.inputStream().use { input -> input.copyTo(out) }
                                }
                            }
                        }
                    }
                } finally {
                    staging.deleteRecursively()
                }
            }
        }

        private fun openBackupOutputStream(context: Context, fileUri: Uri): java.io.OutputStream {
            val direct = runCatching { context.contentResolver.openOutputStream(fileUri, "wt") }.getOrNull()
            if (direct != null) return direct
            val pfd = context.contentResolver.openFileDescriptor(fileUri, "w")
                ?: throw IOException("Unable to open backup destination: $fileUri")
            return object : FileOutputStream(pfd.fileDescriptor) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        runCatching { pfd.close() }
                    }
                }
            }
        }

        private fun launcherDbFile(context: Context, forRestore: Boolean): File {
            val dbName = if (forRestore) RESTORED_DB_FILE_NAME else LauncherAppState.getIDP(context).dbFile
            return context.getDatabasePath(dbName)
        }

        private fun prefsFile(context: Context): File {
            val dir = context.cacheDir.parent
            return File(dir, "shared_prefs/$PREFS_FILE_NAME")
        }

        private fun prefsDbFile(context: Context): File {
            return context.getDatabasePath(PREFS_DB_FILE_NAME)
        }

        private fun prefsDataStoreFile(context: Context): File {
            return File(context.filesDir, "datastore/$PREFS_DATASTORE_FILE_NAME")
        }
    }
}
