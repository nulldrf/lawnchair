package app.lawnchair.data.iconoverride

import android.content.Context
import android.os.UserHandle
import app.lawnchair.data.AppDatabase
import app.lawnchair.icons.FolderCustomIconHelper
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import app.lawnchair.icons.picker.IconPickerItem
import com.android.launcher3.LauncherAppState
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.Executors
import com.android.launcher3.util.SafeCloseable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

@LauncherAppSingleton
class IconOverrideRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : SafeCloseable {

    private val scope = MainScope() + CoroutineName("IconOverrideRepository")
    private val dao = AppDatabase.INSTANCE.get(context).iconOverrideDao()

    @Volatile
    private var _overridesMap = mapOf<ComponentKey, IconPickerItem>()
    val overridesMap get() = _overridesMap

    private val updatePackageQueue = ConcurrentLinkedQueue<ComponentKey>()
    private val folderOverrideListeners = CopyOnWriteArrayList<Runnable>()

    init {
        scope.launch {
            dao.observeAll()
                .flowOn(Dispatchers.Main)
                .collect { overrides ->
                    val previousFolders = _overridesMap.filterKeys {
                        CustomImageIconHelper.isFolderOverrideKey(it)
                    }
                    _overridesMap = overrides.associateBy(
                        keySelector = { it.target },
                        valueTransform = { it.iconPickerItem },
                    )
                    val updatedFolders = _overridesMap.filterKeys {
                        CustomImageIconHelper.isFolderOverrideKey(it)
                    }
                    if (previousFolders != updatedFolders) {
                        FolderCustomIconHelper.invalidateCache()
                        notifyFolderOverrideListeners()
                    }
                    while (updatePackageQueue.isNotEmpty()) {
                        val target = updatePackageQueue.poll() ?: continue
                        updatePackageIcons(target)
                    }
                }
        }
    }

    fun addFolderOverrideListener(listener: Runnable) {
        folderOverrideListeners.addIfAbsent(listener)
    }

    fun removeFolderOverrideListener(listener: Runnable) {
        folderOverrideListeners.remove(listener)
    }

    private fun notifyFolderOverrideListeners() {
        Executors.MAIN_EXECUTOR.execute {
            for (listener in folderOverrideListeners) {
                listener.run()
            }
        }
    }

    suspend fun setOverride(target: ComponentKey, item: IconPickerItem) {
        val previous = _overridesMap[target]
        dao.insert(IconOverride(target, item))
        if (previous != null && previous.drawableName != item.drawableName) {
            CustomImageIconHelper.deleteIconFile(context, previous)
        }
        // Keep the in-memory map in sync before any icon reload. The Room Flow update is
        // async and can race with onAppIconChanged / forceReload, leaving stale icons cached.
        _overridesMap = _overridesMap + (target to item)
        if (CustomImageIconHelper.isFolderOverrideKey(target)) {
            FolderCustomIconHelper.invalidateCache()
            notifyFolderOverrideListeners()
        } else {
            updatePackageQueue.offer(target)
        }
    }

    suspend fun deleteOverride(target: ComponentKey) {
        val previous = _overridesMap[target]
        dao.delete(target)
        CustomImageIconHelper.deleteIconFile(context, previous)
        _overridesMap = _overridesMap - target
        if (CustomImageIconHelper.isFolderOverrideKey(target)) {
            FolderCustomIconHelper.invalidateCache()
            notifyFolderOverrideListeners()
        } else {
            updatePackageQueue.offer(target)
        }
    }

    fun observeTarget(target: ComponentKey) = dao.observeTarget(target)

    fun observeCount() = dao.observeCount()

    /**
     * Returns a persistable fingerprint of per-app icon overrides for [packageName]/[user].
     * Used as part of icon-cache freshness so clearing an override invalidates the cache entry.
     */
    fun getPackageOverrideState(packageName: String, user: UserHandle): String {
        return overridesMap.asSequence()
            .filter {
                it.key.componentName.packageName == packageName && it.key.user == user
            }
            .sortedBy { it.key.componentName.className }
            .joinToString(";") { (key, item) ->
                "${key.componentName.className}:${item.packPackageName}/${item.drawableName}/${item.type}"
            }
    }

    suspend fun deleteAll() {
        dao.deleteAll()
        CustomImageIconHelper.deleteAllIconFiles(context)
        _overridesMap = emptyMap()
        FolderCustomIconHelper.invalidateCache()
        notifyFolderOverrideListeners()
        LauncherAppState.getInstance(context).model.reloadIfActive()
    }

    private fun updatePackageIcons(target: ComponentKey) {
        if (CustomImageIconHelper.isFolderOverrideKey(target)) return
        val model = LauncherAppState.INSTANCE.get(context).model

        model.onPackageIconsUpdated(hashSetOf(target.componentName.packageName), target.user)
    }

    override fun close() {
        TODO("Not yet implemented")
    }

    companion object {
        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getIconOverrideRepository)
    }
}
