package app.lawnchair.backup

import android.content.Context
import android.util.Log
import java.io.File
import java.util.UUID

/**
 * Stable per-installation identity stored in [Context.getNoBackupFilesDir] so backup restores
 * and rollbacks never overwrite it. Lets restores preserve live AppWidget bindings when an
 * archive came from this exact installation.
 */
internal object BackupInstallationIdentity {
    private const val TAG = "BackupInstallIdentity"
    private const val FILE_NAME = "backup_installation_id"

    fun getOrNull(context: Context): String? = try {
        val file = File(context.noBackupFilesDir, FILE_NAME)
        val existing = if (file.isFile) file.readText().trim() else ""
        if (existing.isNotEmpty()) {
            existing
        } else {
            val generated = UUID.randomUUID().toString()
            file.parentFile?.mkdirs()
            file.writeText(generated)
            generated
        }
    } catch (t: Throwable) {
        Log.w(TAG, "Unable to read or create backup installation identity", t)
        null
    }
}
