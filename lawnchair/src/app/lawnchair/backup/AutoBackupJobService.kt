package app.lawnchair.backup

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.net.toUri
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.setCached
import app.lawnchair.util.FileAccessManager
import app.lawnchair.util.FileAccessState
import app.lawnchair.util.hasFlag
import app.lawnchair.util.removeFlag
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Periodically creates a backup in a user-selected SAF directory and prunes older
 * automatic backups so at most [PreferenceManager2.autoBackupMaxFiles] remain.
 *
 * Follows the same pattern as Mihon's `BackupCreateWorker`:
 * - configurable hourly interval (`0` disables scheduling)
 * - battery-not-low constraint
 * - lexicographical descending sort on ISO-formatted filenames to prune oldest backups
 */
class AutoBackupJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            var needsReschedule = false
            try {
                val prefs = PreferenceManager2.getInstance(applicationContext)
                val uriString = prefs.autoBackupDirectoryUri.firstCached(prefs)
                if (uriString.isBlank()) {
                    cancel(applicationContext)
                    return@launch
                }
                val maxBackups = prefs.autoBackupMaxFiles.firstCached(prefs).coerceAtLeast(1)
                val contents = prefs.autoBackupContents.firstCached(prefs)
                val result = runBackupNow(
                    context = applicationContext,
                    directoryUri = uriString.toUri(),
                    maxBackups = maxBackups,
                    contents = contents,
                )
                result.onFailure { t ->
                    Log.e(TAG, "Automatic backup failed", t)
                    needsReschedule = false
                }
            } finally {
                jobFinished(params, needsReschedule)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        activeJob = null
        return true
    }

    companion object {
        private const val TAG = "AutoBackupJobService"
        private const val JOB_ID = 0x4C43424B // "LCBK"

        const val INTERVAL_OFF = 0
        const val DEFAULT_MAX_BACKUPS = 4
        const val MIN_MAX_BACKUPS = 1
        const val MAX_MAX_BACKUPS = 20

        /**
         * Ensures the periodic job matches the saved preferences without resetting its timer
         * if it is already scheduled with the same interval.
         */
        fun ensureScheduled(context: Context) {
            val prefs = PreferenceManager2.getInstance(context)
            val intervalHours = prefs.autoBackupIntervalHours.firstCached(prefs)
            val uriString = prefs.autoBackupDirectoryUri.firstCached(prefs)
            if (intervalHours <= 0 || uriString.isBlank()) {
                cancel(context)
                return
            }
            val jobScheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val existing = jobScheduler.getPendingJob(JOB_ID)
            val expectedIntervalMillis = TimeUnit.HOURS.toMillis(intervalHours.toLong())
            if (existing != null && existing.intervalMillis == expectedIntervalMillis) {
                return
            }
            schedule(context, intervalHours, uriString)
        }

        fun schedule(
            context: Context,
            intervalHours: Int? = null,
            directoryUriString: String? = null,
        ) {
            val prefs = PreferenceManager2.getInstance(context)
            val resolvedInterval = intervalHours ?: prefs.autoBackupIntervalHours.firstCached(prefs)
            val resolvedUri = directoryUriString ?: prefs.autoBackupDirectoryUri.firstCached(prefs)
            val jobScheduler = context.getSystemService(JobScheduler::class.java) ?: return

            if (resolvedInterval <= 0 || resolvedUri.isBlank()) {
                jobScheduler.cancel(JOB_ID)
                return
            }

            val intervalMillis = TimeUnit.HOURS.toMillis(resolvedInterval.toLong())
            val jobInfo = JobInfo.Builder(
                JOB_ID,
                ComponentName(context, AutoBackupJobService::class.java),
            )
                .setPeriodic(intervalMillis)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build()

            val result = jobScheduler.schedule(jobInfo)
            if (result != JobScheduler.RESULT_SUCCESS) {
                Log.w(TAG, "Failed to schedule automatic backup job (result=$result)")
            }
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        }

        /**
         * Creates a new backup file in [directoryUri] and, only after it succeeds, deletes
         * older automatic backups beyond [maxBackups] (sorted newest-first by ISO filename).
         */
        suspend fun runBackupNow(
            context: Context,
            directoryUri: Uri,
            maxBackups: Int,
            contents: Int = LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS,
        ): Result<Uri> = runCatching {
            withContext(Dispatchers.IO) {
                val effectiveContents = sanitizeContents(context, contents)
                check(effectiveContents != 0) { "No backup contents selected" }

                val resolver = context.contentResolver
                val treeDocId = DocumentsContract.getTreeDocumentId(directoryUri)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(directoryUri, treeDocId)
                val fileName = LawnchairBackup.generateBackupFileName()
                // Use octet-stream instead of application/zip so ExternalStorageProvider keeps
                // the .lawnchairbackup extension instead of appending .zip.
                val newFileUri = DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    AUTO_BACKUP_MIME_TYPE,
                    fileName,
                ) ?: error("Unable to create backup file in selected folder")

                try {
                    LawnchairBackup.create(
                        context = context,
                        contents = effectiveContents,
                        screenshotBitmap = null,
                        fileUri = newFileUri,
                    )
                } catch (t: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(resolver, newFileUri) }
                    throw t
                }

                val newDocId = runCatching { DocumentsContract.getDocumentId(newFileUri) }.getOrNull()
                pruneOldBackups(
                    context = context,
                    directoryUri = directoryUri,
                    treeDocId = treeDocId,
                    maxBackups = maxBackups.coerceAtLeast(1),
                    keepDocId = newDocId,
                )

                val prefs = PreferenceManager2.getInstance(context)
                prefs.lastAutoBackupTimestamp.setCached(System.currentTimeMillis())
                prefs.flush()

                newFileUri
            }
        }

        private const val AUTO_BACKUP_MIME_TYPE = "application/octet-stream"

        private fun sanitizeContents(context: Context, requestedContents: Int): Int {
            if (!requestedContents.hasFlag(LawnchairBackup.INCLUDE_WALLPAPER)) {
                return requestedContents
            }
            val hasLiveWallpaper = WallpaperManager.getInstance(context).wallpaperInfo != null
            val fileAccessManager = FileAccessManager.getInstance(context)
            fileAccessManager.refresh()
            val hasWallpaperPermission = fileAccessManager.wallpaperAccessState.value != FileAccessState.Denied
            return if (hasLiveWallpaper || !hasWallpaperPermission) {
                requestedContents.removeFlag(LawnchairBackup.INCLUDE_WALLPAPER)
            } else {
                requestedContents
            }
        }

        private fun pruneOldBackups(
            context: Context,
            directoryUri: Uri,
            treeDocId: String,
            maxBackups: Int,
            keepDocId: String?,
        ) {
            val resolver = context.contentResolver
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(directoryUri, treeDocId)
            val backups = mutableListOf<Pair<String, String>>()

            runCatching {
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idIdx < 0 || nameIdx < 0) return@use
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: continue
                        if (LawnchairBackup.AUTO_BACKUP_FILENAME_REGEX.matches(name)) {
                            backups += name to docId
                        }
                    }
                }
            }.onFailure { t ->
                Log.w(TAG, "Failed to list backups for pruning", t)
                return
            }

            backups
                .sortedByDescending { it.first }
                .drop(maxBackups)
                .filter { (_, docId) -> keepDocId == null || docId != keepDocId }
                .forEach { (name, docId) ->
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(directoryUri, docId)
                    runCatching {
                        DocumentsContract.deleteDocument(resolver, docUri)
                    }.onFailure { t ->
                        Log.w(TAG, "Failed to delete old backup $name", t)
                    }
                }
        }

        /**
         * Formats a persisted SAF tree URI into a readable path for display in settings.
         */
        fun formatDirectoryLabel(uri: Uri): String {
            return runCatching {
                val docId = DocumentsContract.getTreeDocumentId(uri)
                val decoded = Uri.decode(docId)
                when {
                    decoded.startsWith("primary:") -> decoded.removePrefix("primary:")
                    decoded.contains(':') -> decoded.substringAfter(':')
                    else -> decoded
                }.ifBlank { docId }
            }.getOrElse { uri.lastPathSegment ?: uri.toString() }
        }
    }
}
