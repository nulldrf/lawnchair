package app.lawnchair

import android.content.Context
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.preferences2.setCached
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.InvariantDeviceProfile.INDEX_DEFAULT
import com.android.launcher3.InvariantDeviceProfile.INDEX_LANDSCAPE
import com.android.launcher3.InvariantDeviceProfile.INDEX_TWO_PANEL_LANDSCAPE
import com.android.launcher3.InvariantDeviceProfile.INDEX_TWO_PANEL_PORTRAIT
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.DisplayController
import com.android.launcher3.util.SafeCloseable
import javax.inject.Inject

@LauncherAppSingleton
class DeviceProfileOverrides @Inject constructor(
    @ApplicationContext private val context: Context,
) : SafeCloseable {
    private val preferenceManager2 = PreferenceManager2.getInstance(context)

    private var cachedDeviceType: Int = -1
    private var cachedPredefinedGrids: List<Pair<DBGridInfo, String>> = emptyList()

    private fun getPredefinedGrids(): List<Pair<DBGridInfo, String>> {
        val currentDeviceType = DisplayController.INSTANCE.get(context).info.deviceType
        if (currentDeviceType != cachedDeviceType || cachedPredefinedGrids.isEmpty()) {
            cachedDeviceType = currentDeviceType
            cachedPredefinedGrids = InvariantDeviceProfile.parseAllGridOptions(context)
                .map { option ->
                    val gridInfo = DBGridInfo(
                        numHotseatColumns = option.numHotseatIcons,
                        numRows = option.numRows,
                        numColumns = option.numColumns,
                    )
                    gridInfo to option.name
                }
        }
        return cachedPredefinedGrids
    }

    fun getGridInfo() = DBGridInfo(preferenceManager2)

    fun getGridInfo(gridName: String) = getPredefinedGrids()
        .first { it.second == gridName }
        .first

    fun getGridName(gridInfo: DBGridInfo): String {
        val grids = getPredefinedGrids()
        val match = grids
            .firstOrNull { it.first.numRows >= gridInfo.numRows && it.first.numColumns >= gridInfo.numColumns }
            ?: grids.last()
        return match.second
    }

    fun getCurrentGridName() = getGridName(getGridInfo())

    fun setCurrentGrid(gridName: String) {
        val gridInfo = getGridInfo(gridName)
        preferenceManager2.batchEdit {
            this[preferenceManager2.workspaceRows.key] = gridInfo.numRows
            this[preferenceManager2.workspaceColumns.key] = gridInfo.numColumns
            this[preferenceManager2.hotseatColumns.key] = gridInfo.numHotseatColumns
        }
        InvariantDeviceProfile.INSTANCE.get(context).onPreferencesChanged(context)
    }

    fun getOverrides(
        defaultGrid: InvariantDeviceProfile.GridOption,
        deviceType: Int,
        previewOverrides: PreviewOverrides? = null,
    ) = Options(
        prefs2 = preferenceManager2,
        defaultGrid = defaultGrid,
        deviceType = deviceType,
        previewOverrides = previewOverrides ?: PreviewOverrides(),
    )

    fun getTextFactors() = TextFactors(preferenceManager2)
    override fun close() {
        TODO("Not yet implemented")
    }

    data class DBGridInfo(
        val numHotseatColumns: Int,
        val numRows: Int,
        val numColumns: Int,
    ) {
        val dbFile get() = "launcher_${numRows}_${numColumns}_$numHotseatColumns.db"

        constructor(prefs2: PreferenceManager2) : this(
            numHotseatColumns = prefs2.hotseatColumns.firstCached(),
            numRows = prefs2.workspaceRows.firstCached(),
            numColumns = prefs2.workspaceColumns.firstCached(),
        )
    }

    /** Override for any other value that's not a DBGridInfo, extends this value when needed */
    data class PreviewOverrides(
        val foldableDatabaseHotseatIcons: Int? = null,
    )

    data class Options(
        val numAllAppsColumns: Int,
        val numAllAppsRows: Int,
        val numFolderRows: Int,
        val numFolderColumns: Int,

        val iconSizeFactor: Float,
        val allAppsIconSizeFactor: Float,
        val allAppsIconTextSizeFactor: Float,

        val enableTaskbarOnPhone: Boolean,

        val numHotseatRows: Int = 1,
        val numDockPages: Int = 1,

        // Foldable overrides (-1 means don't override)
        val foldableShownHotseatIcons: Int = -1,
        val foldableDatabaseHotseatIcons: Int = -1,
        val foldableDatabaseAllAppsColumns: Int = -1,
    ) {
        constructor(
            prefs2: PreferenceManager2,
            defaultGrid: InvariantDeviceProfile.GridOption,
            deviceType: Int,
            previewOverrides: PreviewOverrides,
        ) : this(
            numAllAppsColumns = prefs2.drawerColumns.firstCached(gridOption = defaultGrid),
            numAllAppsRows = prefs2.drawerRows.firstCached(gridOption = defaultGrid).coerceIn(3, 10),
            numFolderRows = prefs2.folderRows.firstCached(gridOption = defaultGrid),
            numFolderColumns = prefs2.folderColumns.firstCached(gridOption = defaultGrid),

            iconSizeFactor = prefs2.homeIconSizeFactor.firstCached(),
            allAppsIconSizeFactor = prefs2.drawerIconSizeFactor.firstCached(),
            allAppsIconTextSizeFactor =
            if (prefs2.showIconLabelsInDrawer.firstCached()) {
                prefs2.drawerIconLabelSizeFactor.firstCached()
            } else {
                0f
            },

            enableTaskbarOnPhone = prefs2.enableTaskbarOnPhone.firstCached(),

            numHotseatRows = prefs2.hotseatRows.firstCached().coerceIn(1, 2),
            numDockPages = prefs2.dockPages.firstCached().coerceIn(1, 5),

            foldableShownHotseatIcons = if (deviceType == InvariantDeviceProfile.TYPE_MULTI_DISPLAY) {
                val folded = prefs2.hotseatColumns.firstCached()
                val unfolded = previewOverrides.foldableDatabaseHotseatIcons ?: prefs2.hotseatColumnsUnfolded.firstCached()
                folded.coerceAtMost(unfolded)
            } else {
                -1
            },
            foldableDatabaseHotseatIcons = if (deviceType == InvariantDeviceProfile.TYPE_MULTI_DISPLAY) {
                previewOverrides.foldableDatabaseHotseatIcons ?: prefs2.hotseatColumnsUnfolded.firstCached()
            } else {
                -1
            },
            foldableDatabaseAllAppsColumns = if (deviceType == InvariantDeviceProfile.TYPE_MULTI_DISPLAY) {
                val folded = prefs2.drawerColumns.firstCached(gridOption = defaultGrid)
                val unfolded = prefs2.drawerColumnsUnfolded.firstCached(gridOption = defaultGrid)
                folded.coerceAtLeast(unfolded)
            } else {
                -1
            },
        )

        fun applyUi(idp: InvariantDeviceProfile) {
            // apply grid size
            idp.numAllAppsColumns = numAllAppsColumns
            idp.numDatabaseAllAppsColumns = numAllAppsColumns
            idp.numAllAppsRows = numAllAppsRows
            idp.numFolderRows[INDEX_DEFAULT] = numFolderRows
            idp.numFolderRows[INDEX_LANDSCAPE] = numFolderRows
            idp.numFolderRows[INDEX_TWO_PANEL_PORTRAIT] = numFolderRows
            idp.numFolderRows[INDEX_TWO_PANEL_LANDSCAPE] = numFolderRows
            idp.numFolderColumns[INDEX_DEFAULT] = numFolderColumns
            idp.numFolderColumns[INDEX_LANDSCAPE] = numFolderColumns
            idp.numFolderColumns[INDEX_TWO_PANEL_PORTRAIT] = numFolderColumns
            idp.numFolderColumns[INDEX_TWO_PANEL_LANDSCAPE] = numFolderColumns

            // Foldable overrides for hotseat and allapps columns
            if (foldableShownHotseatIcons > 0) {
                idp.numShownHotseatIcons = foldableShownHotseatIcons
            }
            if (foldableDatabaseHotseatIcons > 0) {
                idp.numDatabaseHotseatIcons = foldableDatabaseHotseatIcons
                idp.numShownTwoPanelHotseatIcons = foldableDatabaseHotseatIcons
            } else {
                idp.numShownTwoPanelHotseatIcons = idp.numDatabaseHotseatIcons
            }
            if (foldableDatabaseAllAppsColumns > 0) {
                idp.numDatabaseAllAppsColumns = foldableDatabaseAllAppsColumns
            }

            // Ensure database can hold enough icons for multi-row / multi-page dock without
            // expanding the single-row unfolded hotseat count on two-panel foldables.
            val baseShownHotseat = maxOf(idp.numShownHotseatIcons, idp.numShownTwoPanelHotseatIcons)
            val requiredSlots = baseShownHotseat * numHotseatRows * numDockPages
            if (idp.numDatabaseHotseatIcons < requiredSlots) {
                idp.numDatabaseHotseatIcons = requiredSlots
            }

            // apply icon and text size
            idp.iconSize[INDEX_DEFAULT] *= iconSizeFactor
            idp.iconSize[INDEX_LANDSCAPE] *= iconSizeFactor
            idp.iconSize[INDEX_TWO_PANEL_PORTRAIT] *= iconSizeFactor
            idp.iconSize[INDEX_TWO_PANEL_LANDSCAPE] *= iconSizeFactor

            idp.allAppsIconSize[INDEX_DEFAULT] *= allAppsIconSizeFactor
            idp.allAppsIconSize[INDEX_LANDSCAPE] *= allAppsIconSizeFactor
            idp.allAppsIconSize[INDEX_TWO_PANEL_PORTRAIT] *= allAppsIconSizeFactor
            idp.allAppsIconSize[INDEX_TWO_PANEL_LANDSCAPE] *= allAppsIconSizeFactor

            idp.allAppsIconTextSize[INDEX_DEFAULT] *= allAppsIconTextSizeFactor
            idp.allAppsIconTextSize[INDEX_LANDSCAPE] *= allAppsIconTextSizeFactor
            idp.allAppsIconTextSize[INDEX_TWO_PANEL_PORTRAIT] *= allAppsIconTextSizeFactor
            idp.allAppsIconTextSize[INDEX_TWO_PANEL_LANDSCAPE] *= allAppsIconTextSizeFactor
        }
    }

    data class TextFactors(
        val iconTextSizeFactor: Float,
        val allAppsIconTextSizeFactor: Float,
        val iconFolderTextSizeFactor: Float,
    ) {
        constructor(
            prefs2: PreferenceManager2,
        ) : this(
            enableIconText = prefs2.showIconLabelsOnHomeScreen.firstCached(),
            iconTextSizeFactor = prefs2.homeIconLabelSizeFactor.firstCached(),
            enableIconTextFolder = prefs2.showIconLabelsOnHomeScreenFolder.firstCached(),
            iconFolderTextSizeFactor = prefs2.homeIconLabelFolderSizeFactor.firstCached(),
            enableAllAppsIconText = prefs2.showIconLabelsInDrawer.firstCached(),
            allAppsIconTextSizeFactor = prefs2.drawerIconLabelSizeFactor.firstCached(),
        )

        constructor(
            enableIconText: Boolean,
            iconTextSizeFactor: Float,
            enableIconTextFolder: Boolean,
            iconFolderTextSizeFactor: Float,
            enableAllAppsIconText: Boolean,
            allAppsIconTextSizeFactor: Float,
        ) : this(
            iconTextSizeFactor = if (enableIconText) iconTextSizeFactor else 0f,
            allAppsIconTextSizeFactor = if (enableAllAppsIconText) allAppsIconTextSizeFactor else 0f,
            iconFolderTextSizeFactor = if (enableIconTextFolder) iconFolderTextSizeFactor else 0f,
        )
    }

    companion object {
        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getDPO)
    }
}
