package app.lawnchair.data.wallpaper.service

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.Log
import app.lawnchair.data.AppDatabase
import app.lawnchair.data.wallpaper.Wallpaper
import app.lawnchair.util.bitmapToByteArray
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.SafeCloseable
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@LauncherAppSingleton
class WallpaperService @Inject constructor(
    @ApplicationContext private val context: Context,
) : SafeCloseable {

    val dao = AppDatabase.Companion.INSTANCE.get(context).wallpaperDao()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val initialized = AtomicBoolean(false)

    private val cachePrefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var userClearedCache: Boolean
        get() = cachePrefs.getBoolean(KEY_USER_CLEARED, false)
        set(value) {
            cachePrefs.edit().putBoolean(KEY_USER_CLEARED, value).apply()
        }

    private val _topWallpapers = MutableStateFlow<List<Wallpaper>>(emptyList())
    val topWallpapers: StateFlow<List<Wallpaper>> = _topWallpapers.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    /**
     * Loads cached wallpapers from Room off the main thread and seeds the current static
     * wallpaper if history is empty and the user has not explicitly cleared the cache.
     */
    fun ensureInitialized() {
        if (!initialized.compareAndSet(false, true)) return
        scope.launch {
            mutex.withLock {
                val existing = loadValidWallpapersLocked()
                _topWallpapers.value = existing
                _isLoaded.value = true
                if (existing.isEmpty() && !userClearedCache) {
                    saveCurrentWallpaperLocked(WallpaperManager.getInstance(context), fromExplicitChange = false)
                }
            }
        }
    }

    /**
     * Checks the current static wallpaper in the background and records it if it changed.
     * Skipped when the user explicitly cleared the cache unless [force] is true.
     */
    fun syncCurrentWallpaperInBackground(force: Boolean = false) {
        scope.launch {
            mutex.withLock {
                if (!_isLoaded.value) {
                    _topWallpapers.value = loadValidWallpapersLocked()
                    _isLoaded.value = true
                }
                if (!force && userClearedCache) return@withLock
                saveCurrentWallpaperLocked(WallpaperManager.getInstance(context), fromExplicitChange = force)
            }
        }
    }

    suspend fun saveWallpaper(
        wallpaperManager: WallpaperManager,
        fromExplicitChange: Boolean = false,
    ) {
        mutex.withLock {
            if (!fromExplicitChange && userClearedCache) return
            saveCurrentWallpaperLocked(wallpaperManager, fromExplicitChange)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun saveCurrentWallpaperLocked(
        wallpaperManager: WallpaperManager,
        fromExplicitChange: Boolean,
    ) {
        try {
            // Skip live wallpapers; only static bitmap wallpapers can be cached.
            if (wallpaperManager.wallpaperInfo != null) return
            val wallpaperDrawable = wallpaperManager.drawable as? BitmapDrawable ?: return
            val currentBitmap = wallpaperDrawable.bitmap ?: return
            val byteArray = bitmapToByteArray(currentBitmap)
            if (fromExplicitChange && userClearedCache) {
                userClearedCache = false
            }
            saveWallpaperBytesLocked(byteArray)
        } catch (e: SecurityException) {
            Log.d(TAG, "No permission to read current wallpaper: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Error detecting wallpaper change: ${e.message}")
        } finally {
            runCatching { wallpaperManager.forgetLoadedWallpaper() }
        }
    }

    private fun calculateChecksum(imageData: ByteArray): String {
        return MessageDigest.getInstance("MD5")
            .digest(imageData)
            .joinToString("") { "%02x".format(it) }
    }

    private suspend fun saveWallpaperBytesLocked(imageData: ByteArray) {
        val timestamp = System.currentTimeMillis()
        val checksum = calculateChecksum(imageData)
        val existingWallpapers = loadValidWallpapersLocked()

        val existingMatch = existingWallpapers.firstOrNull { it.checksum == checksum }
        if (existingMatch != null) {
            if (existingWallpapers.firstOrNull()?.id != existingMatch.id) {
                updateWallpaperRankLocked(existingMatch, existingWallpapers)
            }
            _topWallpapers.value = loadValidWallpapersLocked()
            _isLoaded.value = true
            return
        }

        val imagePath = saveImageToAppStorage(imageData, checksum)
        if (existingWallpapers.size >= MAX_CACHED_WALLPAPERS) {
            val oldest = existingWallpapers.minByOrNull { it.timestamp }
            if (oldest != null) {
                dao.deleteWallpaper(oldest.id)
                if (existingWallpapers.none { it.id != oldest.id && it.imagePath == oldest.imagePath }) {
                    deleteWallpaperFile(oldest.imagePath)
                }
            }
        }

        dao.updateRank(0)
        val wallpaper = Wallpaper(
            imagePath = imagePath,
            rank = 0,
            timestamp = timestamp,
            checksum = checksum,
        )
        dao.insert(wallpaper)

        _topWallpapers.value = loadValidWallpapersLocked()
        _isLoaded.value = true
    }

    suspend fun updateWallpaperRank(selectedWallpaper: Wallpaper) {
        mutex.withLock {
            if (userClearedCache) userClearedCache = false
            val topWallpapers = loadValidWallpapersLocked()
            updateWallpaperRankLocked(selectedWallpaper, topWallpapers)
            _topWallpapers.value = loadValidWallpapersLocked()
            _isLoaded.value = true
        }
    }

    private suspend fun updateWallpaperRankLocked(
        selectedWallpaper: Wallpaper,
        currentWallpapers: List<Wallpaper>,
    ) {
        val currentTime = System.currentTimeMillis()
        dao.updateWallpaper(selectedWallpaper.id, rank = 0, timestamp = currentTime)
        currentWallpapers
            .filter { it.id != selectedWallpaper.id }
            .sortedByDescending { it.timestamp }
            .forEachIndexed { idx, wallpaper ->
                dao.updateWallpaper(wallpaper.id, rank = idx + 1, timestamp = wallpaper.timestamp)
            }
    }

    /**
     * Removes all cached wallpapers from Room and app storage so the carousel becomes empty.
     */
    suspend fun clearAllWallpapers() {
        mutex.withLock {
            userClearedCache = true
            dao.clearAll()
            val storageDir = File(context.filesDir, "wallpapers")
            if (storageDir.exists()) {
                storageDir.listFiles()?.forEach { runCatching { it.delete() } }
            }
            _topWallpapers.value = emptyList()
            _isLoaded.value = true
        }
    }

    /**
     * Non-blocking cache-first snapshot for callers on the main thread (e.g. long-press popup).
     */
    fun getTopWallpapers(): List<Wallpaper> {
        ensureInitialized()
        return _topWallpapers.value
    }

    private suspend fun loadValidWallpapersLocked(): List<Wallpaper> {
        val raw = dao.getTopWallpapers()
        val seenChecksums = HashSet<String>()
        val valid = mutableListOf<Wallpaper>()
        for (item in raw) {
            val fileExists = File(item.imagePath).canRead()
            val checksum = item.checksum
            val isDuplicate = checksum != null && !seenChecksums.add(checksum)
            if (!fileExists || isDuplicate) {
                dao.deleteWallpaper(item.id)
            } else {
                valid.add(item)
            }
        }
        return valid
    }

    private fun deleteWallpaperFile(imagePath: String) {
        val file = File(imagePath)
        if (file.exists()) {
            file.delete()
        }
    }

    private fun saveImageToAppStorage(imageData: ByteArray, checksum: String): String {
        val storageDir = File(context.filesDir, "wallpapers")
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }

        val imageFile = File(storageDir, "wallpaper_$checksum.jpg")
        if (!imageFile.exists()) {
            FileOutputStream(imageFile).use { fos ->
                fos.write(imageData)
            }
        }

        return imageFile.absolutePath
    }

    override fun close() {
        scope.cancel()
    }

    companion object {
        private const val TAG = "WallpaperService"
        private const val MAX_CACHED_WALLPAPERS = 4
        private const val PREFS_NAME = "wallpaper_cache_prefs"
        private const val KEY_USER_CLEARED = "user_cleared_cache"

        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getWallpaperService)
    }
}
