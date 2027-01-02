package app.lawnchair.allapps

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.lawnchair.data.folder.FolderEntry
import app.lawnchair.data.folder.model.FolderViewModel
import app.lawnchair.data.tab.DrawerTabFolder
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import app.lawnchair.util.observeOnce
import com.android.launcher3.InvariantDeviceProfile.OnIDPChangeListener
import com.android.launcher3.allapps.AllAppsStore
import com.android.launcher3.allapps.AlphabeticalAppsList
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem
import com.android.launcher3.allapps.PrivateProfileManager
import com.android.launcher3.allapps.WorkProfileManager
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.views.ActivityContext
import com.patrykmichalik.opto.core.onEach
import java.util.function.Predicate

@Suppress("SYNTHETIC_PROPERTY_WITHOUT_JAVA_ORIGIN")
class LawnchairAlphabeticalAppsList<T> @JvmOverloads constructor(
    private val context: T,
    private val appsStore: AllAppsStore<T>,
    workProfileManager: WorkProfileManager?,
    privateProfileManager: PrivateProfileManager?,
    private val isCustomTab: Boolean = false,
) : AlphabeticalAppsList<T>(context, appsStore, workProfileManager, privateProfileManager),
    OnIDPChangeListener,
    DefaultLifecycleObserver
    where T : Context, T : ActivityContext {

    private var hiddenApps: Set<String> = setOf()
    private var sortMode: AppDrawerSortMode = AppDrawerSortMode.AZ
    private val prefs2 = PreferenceManager2.getInstance(context)

    private val viewModel: FolderViewModel? =
        if (isCustomTab) null else FolderViewModel(context.applicationContext as Application)
    private val folderList = mutableListOf<FolderEntry>()
    private val customTabFolders = mutableListOf<DrawerTabFolder>()
    private val filteredList = mutableListOf<AppInfo>()
    private val pendingKeyUpdates = mutableSetOf<String>()

    init {
        context.deviceProfile.inv.addOnChangeListener(this)
        context.lifecycle.addObserver(this)
        try {
            prefs2.hiddenApps.onEach(launchIn = context.lifecycleScope) {
                hiddenApps = it
                onAppsUpdated()
            }
            prefs2.drawerSortMode.onEach(launchIn = context.lifecycleScope) {
                if (sortMode != it) {
                    sortMode = it
                    onAppsUpdated()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize hidden apps", t)
        }
        if (!isCustomTab) {
            observeFolders()
        }
    }

    override fun getAppNameComparator(): Comparator<AppInfo> = AppDrawerSortHelper.comparator(context, sortMode)

    override fun getSectionName(info: AppInfo): String = AppDrawerSortHelper.getSectionName(info.title, info.sectionName)

    override fun shouldReverseSections(): Boolean = sortMode == AppDrawerSortMode.ZA

    fun setCustomTabFolders(folders: List<DrawerTabFolder>) {
        customTabFolders.clear()
        customTabFolders.addAll(folders)
        updateAdapterItems()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        context.deviceProfile.inv.removeOnChangeListener(this)
    }

    private fun observeFolders() {
        viewModel?.folders?.observeOnce(context) { folders ->
            if (folders != null) {
                folderList.clear()
                folderList.addAll(folders)
                pendingKeyUpdates.clear()
                updateAdapterItems()
            }
        }
    }

    override fun updateItemFilter(itemFilter: Predicate<ItemInfo>?) {
        mItemFilter = Predicate { info ->
            require(info is AppInfo) { "`info` must be an instance of `AppInfo`." }
            val componentKey = info.toComponentKey().toString()
            (itemFilter?.test(info) != false) && !hiddenApps.contains(componentKey)
        }
        onAppsUpdated()
    }

    override fun addAppsWithSections(appList: List<AppInfo?>?, startPosition: Int): Int {
        if (appList.isNullOrEmpty()) return startPosition
        filteredList.clear()
        var position = startPosition

        if (isCustomTab) {
            val minFolderSize = if (prefs2.hideSingleAppFolders.firstCached()) 2 else 1
            val hideFolderApps = prefs2.folderApps.firstCached()
            customTabFolders.forEach { folder ->
                val resolvedApps = folder.apps.mapNotNull { keyString ->
                    val componentKey = ComponentKey.fromString(keyString) ?: return@mapNotNull null
                    appsStore.getApp(componentKey) as? AppInfo
                }
                if (resolvedApps.size >= minFolderSize) {
                    val folderInfo = FolderInfo().apply {
                        id = folder.stableFolderId()
                        title = folder.name
                        resolvedApps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                    position++

                    if (hideFolderApps) {
                        filteredList.addAll(resolvedApps)
                    }
                }
            }
            val remainingApps = appList.filterNot { app -> hideFolderApps && filteredList.contains(app) }
            return super.addAppsWithSections(remainingApps, position)
        }

        val drawerListDefault = prefs2.drawerList.firstCached()

        // Show app drawer folders only on main profile, to prevent state complexity
        if (isWorkOrPrivateSpace(appList)) return super.addAppsWithSections(appList, position)

        if (!drawerListDefault) {
            val validApps = appList.mapNotNull { it }
            val finalCategorizedApps = categorizeAppsWithSystemAndGoogle(validApps, context)

            finalCategorizedApps.forEach { (category, apps) ->
                if (apps.size == 1) {
                    mAdapterItems.add(AdapterItem.asApp(apps.first()))
                } else {
                    val folderInfo = FolderInfo().apply {
                        title = category
                        apps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                }
                position++
            }
        } else {
            folderList.forEach { folderEntry ->
                val resolvedApps = folderEntry.itemComponentKeys.mapNotNull { keyString ->
                    val componentKey = ComponentKey.fromString(keyString) ?: return@mapNotNull null
                    appsStore.getApp(componentKey) ?: findReplacement(componentKey)?.also { app ->
                        val vm = viewModel
                        if (vm != null && pendingKeyUpdates.add("${folderEntry.id}/$keyString")) {
                            vm.replaceStaleKey(folderEntry.id, keyString, app.toComponentKey().toString())
                        }
                    }
                }.distinct()

                val minFolderSize = if (prefs2.hideSingleAppFolders.firstCached()) 2 else 1
                if (resolvedApps.size >= minFolderSize) {
                    val folderInfo = FolderInfo().apply {
                        id = folderEntry.id
                        title = folderEntry.title
                        resolvedApps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                    position++

                    if (prefs2.folderApps.firstCached()) {
                        filteredList.addAll(resolvedApps)
                    }
                }
            }
            val remainingApps = appList.filterNot { app -> filteredList.contains(app) && prefs2.folderApps.firstCached() }
            position = super.addAppsWithSections(remainingApps, position)
        }

        return position
    }

    private fun findReplacement(key: ComponentKey): AppInfo? = appsStore.apps.singleOrNull {
        it.user == key.user && it.componentName?.packageName == key.componentName.packageName
    }

    override fun onIdpChanged(modelPropertiesChanged: Boolean) {
        onAppsUpdated()
    }
}
