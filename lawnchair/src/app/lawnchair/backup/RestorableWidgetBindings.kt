package app.lawnchair.backup

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.UserManager
import android.util.Log
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.widget.LauncherWidgetHolder

/** Reuses live AppWidget bindings only for an archive made by this exact installation. */
internal object RestorableWidgetBindings {
    private const val TAG = "RestorableWidgetBind"

    data class Binding(val provider: String, val profileId: Long)
    data class Row(val itemId: Long, val widgetId: Int, val binding: Binding, val restoreStatus: Int)

    fun capture(context: Context): Map<Int, Binding> = try {
        val manager = AppWidgetManager.getInstance(context)
        val users = context.getSystemService(UserManager::class.java) ?: return emptyMap()
        val host = AppWidgetHost(context, LauncherWidgetHolder.APPWIDGET_HOST_ID)
        host.appWidgetIds.asSequence().mapNotNull { id ->
            val provider = runCatching { manager.getAppWidgetInfo(id) }.getOrNull() ?: return@mapNotNull null
            val profileId = runCatching { users.getSerialNumberForUser(provider.profile) }.getOrDefault(-1L)
            if (profileId < 0) return@mapNotNull null
            id to Binding(provider.provider.flattenToString(), profileId)
        }.toMap()
    } catch (t: Throwable) {
        Log.w(TAG, "Unable to capture live widget bindings", t)
        emptyMap()
    }

    fun collect(
        db: SQLiteDatabase,
        archiveIdentity: String,
        installationIdentity: String,
        ownedBindings: Map<Int, Binding>,
        searchWidgetProvider: String? = null,
    ): List<Row> {
        if (archiveIdentity.isEmpty() || archiveIdentity != installationIdentity) return emptyList()
        return db.query(
            Favorites.TABLE_NAME,
            arrayOf(
                Favorites._ID,
                Favorites.APPWIDGET_ID,
                Favorites.APPWIDGET_PROVIDER,
                Favorites.PROFILE_ID,
                Favorites.RESTORED,
                Favorites.OPTIONS,
            ),
            "${Favorites.ITEM_TYPE} = ?",
            arrayOf(Favorites.ITEM_TYPE_APPWIDGET.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            val widgetIdCounts = mutableMapOf<Int, Int>()
            val candidates = mutableListOf<Row>()
            while (cursor.moveToNext()) {
                val id = cursor.getInt(1)
                if (id <= 0) continue
                widgetIdCounts[id] = (widgetIdCounts[id] ?: 0) + 1
                val binding = ownedBindings[id] ?: continue
                val provider = ComponentName.unflattenFromString(cursor.getString(2) ?: "")
                val status = cursor.getInt(4)
                val options = cursor.getInt(5)
                if (options and LauncherAppWidgetInfo.OPTION_SEARCH_WIDGET != 0 &&
                    searchWidgetProvider != null &&
                    binding.provider != searchWidgetProvider
                ) {
                    continue
                }
                if (provider?.flattenToString() == binding.provider &&
                    cursor.getLong(3) == binding.profileId &&
                    status and LauncherAppWidgetInfo.FLAG_ID_NOT_VALID == 0
                ) {
                    candidates.add(Row(cursor.getLong(0), id, binding, status))
                }
            }
            candidates.filter { widgetIdCounts[it.widgetId] == 1 }
        }
    }

    /**
     * Call after sanitizing the restored database, before any workspace loader sees it.
     * Supports profileId remapping if a managed profile's serial changed.
     */
    fun apply(
        db: SQLiteDatabase,
        rows: List<Row>,
        ownedBindings: Map<Int, Binding>,
        profileSerialMap: Map<Long, Long> = emptyMap(),
    ) {
        rows.forEach { row ->
            val mappedProfileId = profileSerialMap[row.binding.profileId] ?: row.binding.profileId
            // Recheck ownership in case a provider was removed while the archive was restoring.
            val current = ownedBindings[row.widgetId] ?: return@forEach
            if (current.provider != row.binding.provider || current.profileId != mappedProfileId) return@forEach
            val shortProvider = ComponentName.unflattenFromString(row.binding.provider)?.flattenToShortString()
                ?: row.binding.provider
            db.update(
                Favorites.TABLE_NAME,
                ContentValues().apply { put(Favorites.RESTORED, row.restoreStatus) },
                "${Favorites._ID} = ? AND ${Favorites.APPWIDGET_ID} = ? AND ${Favorites.PROFILE_ID} = ? AND ${Favorites.ITEM_TYPE} = ? AND ${Favorites.APPWIDGET_PROVIDER} IN (?, ?)",
                arrayOf(
                    row.itemId.toString(),
                    row.widgetId.toString(),
                    mappedProfileId.toString(),
                    Favorites.ITEM_TYPE_APPWIDGET.toString(),
                    row.binding.provider,
                    shortProvider,
                ),
            )
        }
    }
}
