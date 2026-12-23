package app.lawnchair.ui.preferences.about

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import app.lawnchair.util.getApkVersionComparison
import com.android.launcher3.BuildConfig
import com.android.launcher3.Utilities
import java.io.File
import java.io.IOException
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.outputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class UpdateRepository(
    val applicationContext: Context,
    val api: GitHubService,
) {
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val updateState: StateFlow<UpdateState>
        field = MutableStateFlow<UpdateState>(UpdateState.Hidden)

    private var currentBuildNumber: Int = 0
    private var latestBuildNumber: Int = 0
    private var currentCommitHash: String = BuildConfig.COMMIT_HASH

    fun hasInternetConnection(): Boolean {
        val cm = applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun checkForUpdate(
        isManualRetry: Boolean = false,
        skipConnectivityCheck: Boolean = false,
    ) {
        if (updateState.value is UpdateState.Checking) return
        if (!skipConnectivityCheck && !hasInternetConnection()) {
            updateState.update { UpdateState.Hidden }
            return
        }

        coroutineScope.launch(Dispatchers.Default) {
            updateState.update { UpdateState.Checking }
            try {
                val releases = api.getReleases()
                val publishedReleases = releases.filter { !it.draft }
                val releaseEntries = publishedReleases.map { release ->
                    ReleaseNoteEntry(
                        title = release.name?.takeIf { it.isNotBlank() } ?: release.tagName,
                        tagName = release.tagName,
                        body = release.body?.trim()?.takeIf { it.isNotEmpty() },
                        url = release.htmlUrl,
                        publishedAt = release.publishedAt,
                    )
                }
                val latestRelease = publishedReleases.firstOrNull { release ->
                    release.assets.any { it.name.endsWith(".apk", ignoreCase = true) }
                }
                val asset = latestRelease?.let { selectApkAsset(it.assets) }

                if (latestRelease == null || asset == null) {
                    updateState.update { UpdateState.UpToDate(releases = releaseEntries) }
                    return@launch
                }

                val currentParsed = applicationContext.getApkVersionComparison().first
                val currentMajor = currentParsed.getOrNull(0) ?: 0
                val currentMinor = currentParsed.getOrNull(1) ?: 0
                val currentStage = currentParsed.getOrNull(2) ?: 0
                val currentRelease = currentParsed.getOrNull(3) ?: 0
                val currentPatch = currentParsed.getOrNull(4) ?: 0
                val currentCalVerDate = currentMinor * 10_000 + currentStage * 100 + currentRelease

                currentBuildNumber = BuildConfig.VERSION_DISPLAY_NAME
                    .substringAfterLast("#", "")
                    .removeSuffix(")")
                    .toIntOrNull() ?: currentPatch

                val releaseVersion = parseReleaseVersion(latestRelease.tagName, asset.name)
                latestBuildNumber = releaseVersion.patch

                val isNewer = isReleaseNewer(
                    releaseVersion = releaseVersion,
                    currentMajor = currentMajor,
                    currentMinor = currentMinor,
                    currentCalVerDate = currentCalVerDate,
                    currentBuild = currentBuildNumber,
                )

                if (isNewer) {
                    val releaseNotes = latestRelease.body?.trim()?.takeIf { it.isNotEmpty() }
                    val commitList = if (releaseNotes == null) {
                        getCommitsSinceCurrentVersion(latestRelease.targetCommitish)
                    } else {
                        emptyList()
                    }

                    updateState.update {
                        UpdateState.Available(
                            name = asset.name,
                            url = asset.browserDownloadUrl,
                            changelogState = ChangelogState(
                                releaseTitle = latestRelease.name?.takeIf { it.isNotBlank() } ?: latestRelease.tagName,
                                tagName = latestRelease.tagName,
                                releaseNotes = releaseNotes,
                                releaseUrl = latestRelease.htmlUrl,
                                publishedAt = latestRelease.publishedAt,
                                commits = commitList.orEmpty(),
                                currentBuildNumber = currentBuildNumber,
                                latestBuildNumber = latestBuildNumber,
                            ),
                            expectedSha256 = asset.sha256Hash,
                        )
                    }
                } else {
                    updateState.update { UpdateState.UpToDate(releases = releaseEntries) }
                }
            } catch (e: Exception) {
                when (e) {
                    is IOException -> {
                        Log.e(TAG, "Network error during update check", e)
                    }

                    else -> {
                        Log.e(TAG, "Failed to check for update", e)
                    }
                }
                if (!isManualRetry && !hasInternetConnection()) {
                    updateState.update { UpdateState.Hidden }
                } else {
                    updateState.update { UpdateState.Failed }
                }
            }
        }
    }

    private fun selectApkAsset(assets: List<GitHubRelease.GitHubAsset>): GitHubRelease.GitHubAsset? {
        val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAssets.isEmpty()) return null
        val channel = when {
            BuildConfig.APPLICATION_ID.endsWith(".play") -> "play"
            else -> "github"
        }
        return apkAssets.firstOrNull { it.name.contains(".$channel.", ignoreCase = true) }
            ?: apkAssets.firstOrNull { it.name.contains(channel, ignoreCase = true) }
            ?: apkAssets.first()
    }

    private data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val isCalVer: Boolean = false,
    )

    private fun parseReleaseVersion(tagName: String, assetName: String): ParsedVersion {
        val cleanedTag = tagName.trim().removePrefix("v").removePrefix("V")
        val tagNumbers = Regex("\\d+").findAll(cleanedTag).map { it.value.toIntOrNull() ?: 0 }.toList()
        val major = tagNumbers.getOrNull(0) ?: 0
        val minor = tagNumbers.getOrNull(1) ?: 0
        val isCalVer = minor >= 100_000
        val patchFromTag = tagNumbers.getOrNull(2)
        val patchFromAsset = assetName.substringAfter("_", "")
            .substringBefore("-")
            .toIntOrNull()
        val patch = patchFromTag ?: patchFromAsset ?: 0
        return ParsedVersion(major, minor, patch, isCalVer)
    }

    private fun isReleaseNewer(
        releaseVersion: ParsedVersion,
        currentMajor: Int,
        currentMinor: Int,
        currentCalVerDate: Int,
        currentBuild: Int,
    ): Boolean {
        if (releaseVersion.major != currentMajor) {
            return releaseVersion.major > currentMajor
        }
        val comparableCurrentMinor = if (releaseVersion.isCalVer) currentCalVerDate else currentMinor
        if (releaseVersion.minor != comparableCurrentMinor) {
            return releaseVersion.minor > comparableCurrentMinor
        }
        return releaseVersion.patch > currentBuild
    }

    fun downloadUpdate() {
        val currentState = updateState.value
        if (currentState !is UpdateState.Available) return

        coroutineScope.launch(Dispatchers.IO) {
            updateState.update { UpdateState.Downloading(0f) }
            try {
                val file = downloadApk(currentState.url, currentState.expectedSha256) { progress ->
                    updateState.update { UpdateState.Downloading(progress) }
                }
                if (file != null) {
                    updateState.update { UpdateState.Downloaded(file) }
                } else {
                    Log.e(TAG, "Downloaded file is null")
                    updateState.update { UpdateState.Failed }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Download failed", e)
                updateState.update { UpdateState.Failed }
            }
        }
    }

    fun installUpdate(file: File, forceInstall: Boolean = false) {
        if (!forceInstall && applicationContext.isApkMajorVersionNewer(file)) {
            updateState.update { UpdateState.MajorUpdate(file) }
            return
        }
        if (!applicationContext.hasInstallPermission()) {
            // todo expose proper permission UI instead of requesting immediately on click
            applicationContext.requestInstallPermission()
            return
        }
        val uri = FileProvider.getUriForFile(
            applicationContext,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        applicationContext.startActivity(intent)
    }

    fun resetToDownloaded(file: File) {
        updateState.update { UpdateState.Downloaded(file) }
    }

    private suspend fun getCommitsSinceCurrentVersion(targetBranch: String): List<GitHubCommit>? {
        return try {
            val majorVersion = applicationContext.getApkVersionComparison().first[0]
            val branch = targetBranch.takeIf { it.isNotBlank() } ?: "$majorVersion-dev"

            val commits = api.getRepositoryCommits(REPO_OWNER, REPO_NAME, branch)

            val currentIndex = commits.indexOfFirst { it.sha.startsWith(currentCommitHash) }

            if (currentIndex > 0) {
                commits.take(currentIndex)
            } else {
                commits.take(MAX_FALLBACK_COMMITS)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get commits", e)
            null
        }
    }

    private suspend fun downloadApk(url: String, expectedSha256: String?, onProgress: (Float) -> Unit): File? {
        return try {
            val cacheDir = applicationContext.cacheDir
            val apkDirPath = cacheDir.toPath().resolve("updates").createDirectories()
            val apkFilePath = apkDirPath.resolve("Lawnchair-update.apk").apply { deleteIfExists() }

            val responseBody = api.downloadFile(url)
            val totalBytes = responseBody.contentLength().toFloat()
            if (totalBytes <= 0) {
                Log.w(TAG, "Content length is invalid: $totalBytes")
                return null
            }

            val messageDigest = java.security.MessageDigest.getInstance("SHA-256")

            responseBody.byteStream().use { input ->
                apkFilePath.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var bytesDownloaded = 0L
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        messageDigest.update(buffer, 0, bytesRead)
                        bytesDownloaded += bytesRead
                        onProgress(bytesDownloaded / totalBytes)
                    }
                }
            }
            if (expectedSha256 != null) {
                val computedHash = messageDigest.digest().joinToString("") { "%02x".format(it) }
                if (!computedHash.equals(expectedSha256, ignoreCase = true)) {
                    Log.e(TAG, "SHA256 verification failed. Expected: $expectedSha256, Got: $computedHash")
                    apkFilePath.deleteIfExists()
                    return null
                }
                Log.d(TAG, "SHA256 verification passed: $computedHash")
            }

            apkFilePath.toFile()
        } catch (e: Exception) {
            Log.e(TAG, "APK download failed", e)
            null
        }
    }

    companion object {
        private const val TAG = "UpdateRepository"
        private const val REPO_OWNER = "nulldrf"
        private const val REPO_NAME = "lawnchair"
    }
}

private fun Context.hasInstallPermission(): Boolean {
    return if (Utilities.ATLEAST_O) {
        try {
            packageManager.canRequestPackageInstalls()
        } catch (_: SecurityException) {
            false
        }
    } else {
        true
    }
}

private fun Context.requestInstallPermission() {
    if (Utilities.ATLEAST_O) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:$packageName".toUri(),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }
}

/**
 * Checks if the downloaded APK file has a higher Major (AA) version than the currently
 * installed build.
 */
private fun Context.isApkMajorVersionNewer(apkFile: File): Boolean {
    val (currentParsed, apkParsed) = getApkVersionComparison(apkFile) ?: return false

    val apkMajor = apkParsed[0]
    val currentMajor = currentParsed[0]

    Log.d("UpdateCheck", "Current Major: $currentMajor, APK Major: $apkMajor")

    return apkMajor > currentMajor
}

private const val MAX_FALLBACK_COMMITS = 30
