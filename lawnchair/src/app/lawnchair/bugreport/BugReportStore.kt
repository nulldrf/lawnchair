package app.lawnchair.bugreport

import android.content.Context
import app.lawnchair.util.kotlinxJson
import java.io.File
import kotlinx.serialization.Serializable

object BugReportStore {

    private const val DIR_NAME = "crash_reports"
    private const val META_FILE_NAME = "meta.json"
    private const val MAX_REPORTS = 10

    @Serializable
    private data class ReportMeta(
        val id: Int,
        val timestamp: Long,
        val type: String,
        val description: String,
        val fileName: String,
        val link: String? = null,
    )

    private fun reportsDir(context: Context): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun reportFolder(context: Context, id: Int): File = File(reportsDir(context), String.format("%x", id))

    fun save(context: Context, report: BugReport): BugReport = synchronized(this) {
        val dir = reportFolder(context, report.id)
        dir.mkdirs()

        val targetFileName = report.file?.name?.takeIf { it.isNotBlank() }
            ?: "bug_report_${report.timestamp}.txt"
        val reportFile = File(dir, targetFileName)
        if (!reportFile.exists()) {
            reportFile.writeText(report.contents)
        }

        val meta = ReportMeta(
            id = report.id,
            timestamp = report.timestamp,
            type = report.type,
            description = report.description,
            fileName = targetFileName,
            link = report.link,
        )
        File(dir, META_FILE_NAME).writeText(kotlinxJson.encodeToString(ReportMeta.serializer(), meta))

        trimOldReports(context)

        report.copy(file = reportFile)
    }

    fun get(context: Context, id: Int): BugReport? = synchronized(this) {
        readReport(reportFolder(context, id))
    }

    fun list(context: Context): List<BugReport> = synchronized(this) {
        reportsDir(context)
            .listFiles()
            .orEmpty()
            .mapNotNull { readReport(it) }
            .sortedByDescending { it.timestamp }
    }

    fun hasPending(context: Context): Boolean = synchronized(this) {
        reportsDir(context)
            .listFiles()
            .orEmpty()
            .any { File(it, META_FILE_NAME).isFile }
    }

    fun updateLink(context: Context, id: Int, link: String): BugReport? = synchronized(this) {
        val dir = reportFolder(context, id)
        val metaFile = File(dir, META_FILE_NAME)
        if (!metaFile.isFile) return null
        val current = runCatching {
            kotlinxJson.decodeFromString(ReportMeta.serializer(), metaFile.readText())
        }.getOrNull() ?: return null
        val updated = current.copy(link = link)
        metaFile.writeText(kotlinxJson.encodeToString(ReportMeta.serializer(), updated))
        readReport(dir)
    }

    fun delete(context: Context, id: Int) = synchronized(this) {
        reportFolder(context, id).deleteRecursively()
    }

    fun deleteAll(context: Context) = synchronized(this) {
        reportsDir(context).listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    private fun readReport(dir: File): BugReport? {
        if (!dir.isDirectory) return null
        val metaFile = File(dir, META_FILE_NAME)
        if (!metaFile.isFile) return null
        val meta = runCatching {
            kotlinxJson.decodeFromString(ReportMeta.serializer(), metaFile.readText())
        }.getOrNull() ?: return null
        val reportFile = File(dir, meta.fileName)
        if (!reportFile.isFile) return null
        val contents = runCatching { reportFile.readText() }.getOrNull() ?: return null
        return BugReport(
            timestamp = meta.timestamp,
            id = meta.id,
            type = meta.type,
            description = meta.description,
            contents = contents,
            link = meta.link,
            uploadError = false,
            file = reportFile,
        )
    }

    private fun trimOldReports(context: Context) {
        val entries = reportsDir(context)
            .listFiles()
            .orEmpty()
            .mapNotNull { dir ->
                val metaFile = File(dir, META_FILE_NAME)
                if (!metaFile.isFile) return@mapNotNull null
                val meta = runCatching {
                    kotlinxJson.decodeFromString(ReportMeta.serializer(), metaFile.readText())
                }.getOrNull() ?: return@mapNotNull null
                dir to meta.timestamp
            }
            .sortedByDescending { it.second }

        entries.drop(MAX_REPORTS).forEach { (dir, _) ->
            dir.deleteRecursively()
        }
    }
}
