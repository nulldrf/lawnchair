package app.lawnchair.data.tab

import android.util.Log
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.ComponentKey
import java.util.UUID
import java.util.function.Predicate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "DrawerTab"

private val drawerTabJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * A folder owned exclusively by a single [DrawerTab].
 */
@Serializable
data class DrawerTabFolder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apps: Set<String> = emptySet(),
) {
    fun componentKeys(): Set<ComponentKey> = apps.mapNotNullTo(HashSet()) { key ->
        ComponentKey.fromString(key)
    }

    /** Stable negative ID so custom-tab folders never collide with Room drawer folder IDs. */
    fun stableFolderId(): Int = -(id.hashCode() and 0x7FFFFFFF) - 1000
}

/**
 * A user-defined tab inside the app drawer (inspired by Lawnchair 9's custom drawer tabs).
 *
 * Apps are stored as [ComponentKey.toString] values and each tab owns its own [folders].
 */
@Serializable
data class DrawerTab(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apps: Set<String> = emptySet(),
    val hideFromAllApps: Boolean = true,
    val folders: List<DrawerTabFolder> = emptyList(),
) {
    /**
     * Parses all [ComponentKey]s belonging to this tab (direct apps + apps inside its folders).
     */
    fun componentKeys(): Set<ComponentKey> {
        val keys = apps.mapNotNullTo(HashSet()) { key ->
            ComponentKey.fromString(key)
        }
        for (folder in folders) {
            keys.addAll(folder.componentKeys())
        }
        return keys
    }

    /**
     * Returns an [ItemInfo] predicate matching only apps assigned to this tab.
     */
    fun createItemInfoMatcher(): Predicate<ItemInfo> {
        val keys = componentKeys()
        return Predicate { info ->
            val component = info.targetComponent ?: return@Predicate false
            keys.contains(ComponentKey(component, info.user))
        }
    }

    companion object {
        @JvmStatic
        fun encodeList(tabs: List<DrawerTab>): String = runCatching {
            drawerTabJson.encodeToString(tabs)
        }.getOrElse { error ->
            Log.e(TAG, "Failed to encode custom drawer tabs", error)
            "[]"
        }

        @JvmStatic
        fun decodeList(raw: String): List<DrawerTab> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                drawerTabJson.decodeFromString<List<DrawerTab>>(raw)
            }.getOrElse { error ->
                Log.e(TAG, "Failed to decode custom drawer tabs", error)
                emptyList()
            }
        }

        /**
         * Collects all [ComponentKey]s from tabs with [hideFromAllApps] enabled so they
         * can be excluded from the default All / Personal / Work tabs.
         */
        @JvmStatic
        fun hiddenFromMainKeys(tabs: List<DrawerTab>): Set<ComponentKey> {
            val result = HashSet<ComponentKey>()
            for (tab in tabs) {
                if (tab.hideFromAllApps) {
                    result.addAll(tab.componentKeys())
                }
            }
            return result
        }
    }
}
