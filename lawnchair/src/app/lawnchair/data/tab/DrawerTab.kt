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
 * A user-defined tab inside the app drawer (inspired by Lawnchair 9's custom drawer tabs).
 *
 * Apps are stored as [ComponentKey.toString] values so both personal and work-profile apps
 * can be organized freely without touching Android's work profile configuration.
 */
@Serializable
data class DrawerTab(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apps: Set<String> = emptySet(),
    val hideFromAllApps: Boolean = true,
) {
    /**
     * Parses [apps] into [ComponentKey] objects.
     */
    fun componentKeys(): Set<ComponentKey> = apps.mapNotNullTo(HashSet()) { key ->
        ComponentKey.fromString(key)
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
