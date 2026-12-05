package app.lawnchair.icons.iconpack

import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached

private const val ICON_PACK_DELIMITER = "|"

/**
 * Decodes the serialized `icon_pack_package` preference value into an ordered, deduplicated
 * list of active custom icon pack package names (highest priority first).
 *
 * Backward compatible with legacy single-pack values (`""` -> emptyList, `"com.foo"` -> listOf("com.foo")).
 */
fun parseIconPackPackages(raw: String): List<String> {
    if (raw.isEmpty()) return emptyList()
    return raw.split(ICON_PACK_DELIMITER)
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()
}

/**
 * Encodes an ordered list of active custom icon pack package names into a single DataStore string.
 * An empty list encodes as `""` (System icons only).
 */
fun encodeIconPackPackages(packages: List<String>): String {
    return packages
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(ICON_PACK_DELIMITER)
}

/**
 * Promotes [packageName] to the primary (index 0) slot while keeping existing fallback packs intact.
 */
fun promoteIconPackToPrimary(currentRaw: String, packageName: String): String {
    val trimmed = packageName.trim()
    if (trimmed.isEmpty()) return ""
    val existing = parseIconPackPackages(currentRaw).filterNot { it == trimmed }
    return encodeIconPackPackages(listOf(trimmed) + existing)
}

fun PreferenceManager2.activeIconPackPackages(): List<String> = parseIconPackPackages(iconPackPackage.firstCached(this))
