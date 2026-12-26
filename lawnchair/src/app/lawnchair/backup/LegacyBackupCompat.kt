package app.lawnchair.backup

import android.app.backup.BackupManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.util.Log
import android.util.Xml
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lawnchair.LawnchairProto.BackupInfo
import app.lawnchair.LawnchairProto.GridState
import app.lawnchair.LawnchairProto.ProfileMetadata
import app.lawnchair.data.AppDatabase
import app.lawnchair.data.tab.DrawerTab
import app.lawnchair.gestures.type.GestureType
import app.lawnchair.preferences2.PreferenceManager2
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.pm.UserCache
import com.android.launcher3.shortcuts.ShortcutKey
import com.android.launcher3.shortcuts.ShortcutRequest
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.UserIconInfo
import com.google.protobuf.Timestamp
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/**
 * Cross-version compatibility layer for restoring backups from Lawnchair 2/9 (`lcbkp`),
 * 11, 12.1, 14, and 15 into Lawnchair 16, plus multi-profile (Work / Private / Clone)
 * metadata capture, resolution, and auxiliary reference remapping.
 */
object LegacyBackupCompat {
    private const val TAG = "LegacyBackupCompat"

    const val LEGACY_META_FILE_NAME = "lcbkp"
    private const val LEGACY_INCLUDE_HOMESCREEN = 1 shl 0
    private const val LEGACY_INCLUDE_SETTINGS = 1 shl 1
    private const val LEGACY_INCLUDE_WALLPAPER = 1 shl 2

    private const val VERSION_CODE_L9_SYNTHETIC = 9_00_00_00
    private const val VERSION_CODE_L12_MAX = 12_99_99_99
    private const val VERSION_CODE_L14_MIN = 14_00_00_00
    private const val VERSION_CODE_L14_MAX = 14_99_99_99
    private const val VERSION_CODE_L15_MAX = 15_99_99_99_99

    private const val SP_TINT_ICON_PACK_BG = "tint_icon_pack_backgrounds"
    private const val SP_COLORIZE_ICON_PACK_BG = "pref_colorizeIconPackBackground"

    private val GESTURE_SUFFIXES = GestureType.entries.map { ":${it.name}" }

    /**
     * Scoped state active only while [LawnchairBackup.finishPendingRestore] runs
     * [com.android.launcher3.provider.RestoreDbTask.performRestore].
     */
    class RestoreProfileContext(
        val backupInfo: BackupInfo,
        val serialMapping: MutableMap<Long, Long> = linkedMapOf(),
        val userIdMapping: MutableMap<Int, Int> = linkedMapOf(),
    )

    private val activeRestoreContext = ThreadLocal<RestoreProfileContext?>()

    fun beginRestoreProfileContext(info: BackupInfo): RestoreProfileContext {
        val ctx = RestoreProfileContext(info)
        activeRestoreContext.set(ctx)
        return ctx
    }

    fun endRestoreProfileContext() {
        activeRestoreContext.remove()
    }

    @JvmStatic
    fun getActiveRestoreProfileContext(): RestoreProfileContext? = activeRestoreContext.get()

    /** Captures all active Android profiles (Main, Work, Cloned, Private) into proto metadata. */
    fun captureProfiles(context: Context): List<ProfileMetadata> = runCatching {
        val userCache = UserCache.INSTANCE.get(context)
        userCache.userProfiles.map { user ->
            val serial = userCache.getSerialNumberForUser(user)
            val userInfo = userCache.getUserInfo(user)
            val profileType = when {
                userInfo.isWork -> UserIconInfo.TYPE_WORK
                userInfo.isPrivate -> UserIconInfo.TYPE_PRIVATE
                userInfo.isCloned -> UserIconInfo.TYPE_CLONED
                else -> UserIconInfo.TYPE_MAIN
            }
            ProfileMetadata.newBuilder()
                .setSerialNumber(serial)
                .setUserId(user.hashCode())
                .setProfileType(profileType)
                .build()
        }
    }.getOrElse {
        Log.w(TAG, "Failed to capture profile metadata", it)
        emptyList()
    }

    /**
     * Resolves a non-default [oldManagedProfileId] from a restored `favorites` table to a
     * live [UserHandle] on the current device.
     *
     * Resolution order:
     * 1. Android [BackupManager.getUserForAncestralSerialNumber] (cloud backups)
     * 2. Same-device serial match via [UserCache.getUserForSerialNumber] (excluding main user)
     * 3. [BackupInfo.profiles] type match (WORK -> work user, PRIVATE -> private user, CLONED -> clone user)
     * 4. Legacy fallback (no `profiles` metadata): single non-main profile in DB + single work profile on device
     */
    @JvmStatic
    fun resolveManagedProfileUser(
        context: Context,
        backupManager: BackupManager,
        oldManagedProfileId: Long,
        oldDefaultProfileId: Long,
        myProfileId: Long,
        totalOldManagedProfiles: Int,
    ): UserHandle? {
        val mainUser = Process.myUserHandle()
        val userCache = UserCache.INSTANCE.get(context)

        // 1. Platform ancestral serial mapping (cloud B&R).
        val ancestral = runCatching {
            backupManager.getUserForAncestralSerialNumber(oldManagedProfileId)
        }.getOrNull()
        if (ancestral != null) {
            recordProfileMapping(oldManagedProfileId, ancestral, userCache)
            return ancestral
        }

        // 2. Same-device serial number match.
        val direct = runCatching {
            userCache.getUserForSerialNumber(oldManagedProfileId)
        }.getOrNull()
        if (direct != null && direct != mainUser) {
            recordProfileMapping(oldManagedProfileId, direct, userCache)
            return direct
        }

        val restoreCtx = activeRestoreContext.get()
        val backupProfiles = restoreCtx?.backupInfo?.profilesList.orEmpty()

        // 3. Explicit BackupInfo.profiles type match (cross-device or recreated Work/Private/Clone profile).
        val archivedMeta = backupProfiles.firstOrNull { it.serialNumber == oldManagedProfileId }
        if (archivedMeta != null && archivedMeta.profileType != UserIconInfo.TYPE_MAIN) {
            val match = userCache.userProfiles.firstOrNull { candidate ->
                if (candidate == mainUser) return@firstOrNull false
                val info = userCache.getUserInfo(candidate)
                when (archivedMeta.profileType) {
                    UserIconInfo.TYPE_WORK -> info.isWork
                    UserIconInfo.TYPE_PRIVATE -> info.isPrivate
                    UserIconInfo.TYPE_CLONED -> info.isCloned
                    else -> false
                }
            }
            if (match != null) {
                recordProfileMapping(oldManagedProfileId, match, userCache, archivedMeta.userId)
                return match
            }
        }

        // 4. Legacy backup without BackupInfo.profiles: map single non-main profile to single work profile.
        if (backupProfiles.isEmpty() && totalOldManagedProfiles == 1 && oldManagedProfileId != oldDefaultProfileId) {
            val workUsers = userCache.userProfiles.filter { candidate ->
                candidate != mainUser && userCache.getUserInfo(candidate).isWork
            }
            if (workUsers.size == 1) {
                val workUser = workUsers.first()
                recordProfileMapping(oldManagedProfileId, workUser, userCache)
                return workUser
            }
            val nonMainUsers = userCache.userProfiles.filter { it != mainUser }
            if (nonMainUsers.size == 1 && myProfileId != oldManagedProfileId) {
                val singleProfile = nonMainUsers.first()
                recordProfileMapping(oldManagedProfileId, singleProfile, userCache)
                return singleProfile
            }
        }

        return null
    }

    @JvmStatic
    fun recordMainProfileMapping(oldSerial: Long, newSerial: Long, backupInfo: BackupInfo?) {
        val restoreCtx = activeRestoreContext.get() ?: return
        if (oldSerial != newSerial) {
            restoreCtx.serialMapping[oldSerial] = newSerial
        }
        val mainMeta = backupInfo?.profilesList?.firstOrNull { it.profileType == UserIconInfo.TYPE_MAIN }
            ?: backupInfo?.profilesList?.firstOrNull { it.serialNumber == oldSerial }
        val newUserId = Process.myUserHandle().hashCode()
        if (mainMeta != null && mainMeta.userId != newUserId) {
            restoreCtx.userIdMapping[mainMeta.userId] = newUserId
        }
    }

    private fun recordProfileMapping(
        oldSerial: Long,
        newUser: UserHandle,
        userCache: UserCache,
        knownOldUserId: Int? = null,
    ) {
        val restoreCtx = activeRestoreContext.get() ?: return
        val newSerial = userCache.getSerialNumberForUser(newUser)
        if (oldSerial != newSerial) {
            restoreCtx.serialMapping[oldSerial] = newSerial
        }
        val oldUserId = knownOldUserId
            ?: restoreCtx.backupInfo.profilesList.firstOrNull { it.serialNumber == oldSerial }?.userId
            ?: return
        val newUserId = newUser.hashCode()
        if (oldUserId != newUserId) {
            restoreCtx.userIdMapping[oldUserId] = newUserId
        }
    }

    /**
     * Parses a Lawnchair 2/9 `lcbkp` JSON metadata array `[version, name, contents, timestamp]`
     * into a synthesized [BackupInfo] compatible with Lawnchair 16's restore pipeline.
     */
    fun parseLegacyLcbkpInfo(
        input: InputStream,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
    ): BackupInfo {
        val raw = input.bufferedReader(Charsets.UTF_8).readText().trim()
        val arr = JSONArray(raw)
        val legacyContents = arr.optInt(2, LEGACY_INCLUDE_HOMESCREEN or LEGACY_INCLUDE_SETTINGS)
        var contents = 0
        if ((legacyContents and LEGACY_INCLUDE_HOMESCREEN) != 0 || (legacyContents and LEGACY_INCLUDE_SETTINGS) != 0) {
            contents = contents or LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS
        }
        if ((legacyContents and LEGACY_INCLUDE_WALLPAPER) != 0) {
            contents = contents or LawnchairBackup.INCLUDE_WALLPAPER
        }
        if (contents == 0) {
            contents = LawnchairBackup.INCLUDE_LAYOUT_AND_SETTINGS
        }
        val timestampSeconds = arr.optString(3).takeIf { it.isNotBlank() }?.let { ts ->
            runCatching {
                SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.US).parse(ts)?.time?.div(1000L)
            }.getOrNull()
        } ?: (System.currentTimeMillis() / 1000L)

        return BackupInfo.newBuilder()
            .setLawnchairVersion(VERSION_CODE_L9_SYNTHETIC)
            .setBackupVersion(0)
            .setCreatedAt(Timestamp.newBuilder().setSeconds(timestampSeconds).build())
            .setContents(contents)
            .setPreviewWidth(previewWidth)
            .setPreviewHeight(previewHeight)
            .setGridState(
                GridState.newBuilder()
                    .setDeviceType(InvariantDeviceProfile.TYPE_PHONE)
                    .setHotseatCount(-1)
                    .build(),
            )
            .build()
    }

    /** Returns true if a ZIP entry name looks like a Lawnchair 2/9 shared prefs XML file. */
    fun isLegacyPrefsXmlEntry(entryName: String): Boolean {
        val base = entryName.substringAfterLast('/')
        return base.endsWith("_preferences.xml") && base != "com.android.launcher3.prefs.xml"
    }

    /**
     * Translates a Lawnchair 2/9/11 XML preferences file into Lawnchair 16's SharedPreferences
     * XML format (which `SharedPreferencesMigration` then imports into DataStore on startup).
     */
    fun translateLegacyPrefsXml(source: File, destination: File): LegacyGridHint {
        val values = linkedMapOf<String, Any>()
        source.inputStream().use { input ->
            val parser = Xml.newPullParser()
            parser.setInput(input, null)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.depth == 2) {
                    val tag = parser.name
                    val name = parser.getAttributeValue(null, "name")
                    if (name != null) {
                        when (tag) {
                            "boolean" -> parser.getAttributeValue(null, "value")?.toBooleanStrictOrNull()
                                ?.let { values[name] = it }

                            "int" -> parser.getAttributeValue(null, "value")?.toIntOrNull()
                                ?.let { values[name] = it }

                            "long" -> parser.getAttributeValue(null, "value")?.toLongOrNull()
                                ?.let { values[name] = it }

                            "float" -> parser.getAttributeValue(null, "value")?.toFloatOrNull()
                                ?.let { values[name] = it }

                            "string" -> values[name] = parser.nextText()
                        }
                    }
                }
                event = parser.next()
            }
        }

        val translated = linkedMapOf<String, Any>()
        for ((key, value) in values) {
            when (key) {
                "pref_icon_pack" -> if (value is String) translated["pref_iconPackPackage"] = value

                "pref_hideAppLabels" -> if (value is Boolean) translated["pref_showHomeLabels"] = !value

                "pref_hideAllAppsAppLabels" -> if (value is Boolean) translated["pref_allAppsIconLabels"] = !value

                "pref_allAppsOpacitySB" -> {
                    val raw = (value as? Number)?.toFloat()
                    if (raw != null && raw >= 0f) {
                        val normalized = if (raw > 1f) (raw / 255f).coerceIn(0f, 1f) else raw.coerceIn(0f, 1f)
                        translated["pref_drawerOpacity"] = normalized
                    }
                }

                "pref_lockDesktop" -> if (value is Boolean) translated["lock_home_screen"] = value

                "pref_smartspace" -> if (value is Boolean) translated["pref_smartSpaceEnable"] = value

                "pref_enableBlur" -> if (value is Boolean) translated["pref_enableWallpaperBlur"] = value

                "pref_twoRowDock" -> if (value is Boolean && value) translated["pref_hotseatRows"] = 2

                "pref_hideStatusBar" -> if (value is Boolean) translated["pref_showStatusBar"] = !value

                "pref_allAppsSearch" -> if (value is Boolean) translated["pref_hideAppSearchBar"] = !value

                "pref_numColumns" -> if (value is Int && value > 0) translated["pref_workspaceColumns"] = value

                "pref_numRows" -> if (value is Int && value > 0) translated["pref_workspaceRows"] = value

                "pref_numHotseatIcons" -> if (value is Int && value > 0) translated["pref_hotseatColumns"] = value

                "pref_allAppsColumns" -> if (value is Int && value > 0) translated["pref_allAppsColumns"] = value

                "pref_allAppsIconTextScale" -> if (value is Float) translated["pref_allAppsTextSizeFactor"] = value

                "pref_iconTextScaleSB" -> if (value is Float) translated["pref_textSizeFactor"] = value

                "pref_iconShape" -> if (value is String) {
                    mapLegacyIconShape(value)?.let { translated["pref_iconShape"] = it }
                }

                "pref_launcherTheme" -> {
                    val themeStr = when (value) {
                        is Int -> when (value) {
                            1 -> "light"
                            2 -> "dark"
                            else -> "system"
                        }

                        is String -> when (value) {
                            "1", "light" -> "light"
                            "2", "dark" -> "dark"
                            else -> "system"
                        }

                        else -> "system"
                    }
                    translated["pref_launcherTheme"] = themeStr
                }

                SP_TINT_ICON_PACK_BG -> if (value is Boolean) translated[SP_COLORIZE_ICON_PACK_BG] = value

                else -> translated[key] = value
            }
        }

        destination.parentFile?.mkdirs()
        destination.outputStream().use { out ->
            val writer = Xml.newSerializer()
            writer.setOutput(out, Charsets.UTF_8.name())
            writer.startDocument(Charsets.UTF_8.name(), true)
            writer.startTag(null, "map")
            for ((k, v) in translated) {
                when (v) {
                    is Boolean -> {
                        writer.startTag(null, "boolean")
                        writer.attribute(null, "name", k)
                        writer.attribute(null, "value", v.toString())
                        writer.endTag(null, "boolean")
                    }

                    is Int -> {
                        writer.startTag(null, "int")
                        writer.attribute(null, "name", k)
                        writer.attribute(null, "value", v.toString())
                        writer.endTag(null, "int")
                    }

                    is Long -> {
                        writer.startTag(null, "long")
                        writer.attribute(null, "name", k)
                        writer.attribute(null, "value", v.toString())
                        writer.endTag(null, "long")
                    }

                    is Float -> {
                        writer.startTag(null, "float")
                        writer.attribute(null, "name", k)
                        writer.attribute(null, "value", v.toString())
                        writer.endTag(null, "float")
                    }

                    is String -> {
                        writer.startTag(null, "string")
                        writer.attribute(null, "name", k)
                        writer.text(v)
                        writer.endTag(null, "string")
                    }
                }
            }
            writer.endTag(null, "map")
            writer.endDocument()
        }

        return LegacyGridHint(
            columns = translated["pref_workspaceColumns"] as? Int,
            rows = translated["pref_workspaceRows"] as? Int,
            hotseatColumns = translated["pref_hotseatColumns"] as? Int,
        )
    }

    data class LegacyGridHint(
        val columns: Int? = null,
        val rows: Int? = null,
        val hotseatColumns: Int? = null,
    )

    private fun mapLegacyIconShape(raw: String): String? = when (raw.lowercase(Locale.ROOT)) {
        "system", "" -> "system"
        "circle" -> "circle"
        "square" -> "square"
        "rounded_square", "roundedsquare" -> "rounded_square"
        "squircle" -> "squircle"
        "teardrop" -> "teardrop"
        "cylinder" -> "cylinder"
        else -> null
    }

    /** Infers grid dimensions from a legacy `favorites` table when `info.pb` has none. */
    fun inferGridFromDb(dbFile: File): LegacyGridHint {
        if (!dbFile.isFile) return LegacyGridHint()
        return runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ).use { db ->
                var maxCol = 0
                var maxRow = 0
                db.rawQuery(
                    "SELECT MAX(${Favorites.CELLX} + ${Favorites.SPANX}), MAX(${Favorites.CELLY} + ${Favorites.SPANY}) " +
                        "FROM ${Favorites.TABLE_NAME} WHERE ${Favorites.CONTAINER} = ${Favorites.CONTAINER_DESKTOP}",
                    null,
                ).use { c ->
                    if (c.moveToFirst()) {
                        maxCol = c.getInt(0)
                        maxRow = c.getInt(1)
                    }
                }
                var hotseatCount = 0
                db.rawQuery(
                    "SELECT MAX(${Favorites.CELLX}) + 1 FROM ${Favorites.TABLE_NAME} " +
                        "WHERE ${Favorites.CONTAINER} = ${Favorites.CONTAINER_HOTSEAT}",
                    null,
                ).use { c ->
                    if (c.moveToFirst()) {
                        hotseatCount = c.getInt(0)
                    }
                }
                LegacyGridHint(
                    columns = maxCol.takeIf { it in 2..12 },
                    rows = maxRow.takeIf { it in 2..15 },
                    hotseatColumns = hotseatCount.takeIf { it in 2..12 },
                )
            }
        }.getOrElse { LegacyGridHint() }
    }

    /**
     * Synchronizes restored grid dimensions and backfills version-drifted defaults (issues #6736,
     * #7049, #7757) into [PreferenceManager2] DataStore synchronously before the launcher model
     * reads preferences.
     */
    fun applyGridAndDefaultBackfill(
        context: Context,
        info: BackupInfo,
        inferredGrid: LegacyGridHint? = null,
    ) {
        val prefs2 = PreferenceManager2.getInstance(context)
        val launcherSp = LauncherPrefs.getPrefs(context)
        val sourceVersion = info.lawnchairVersion
        val isPre16 = info.backupVersion == 0 ||
            (sourceVersion in 1 until 16_00_00_00_00 && sourceVersion != 0)
        // L14 versionCode had 8 digits (14_00_02_03), L15 had 10 digits (15_00_02_03_00), L9 synthetic is 9_00_00_00.
        val isL14 = sourceVersion in VERSION_CODE_L14_MIN..VERSION_CODE_L14_MAX ||
            sourceVersion in 14_00_00_00_00..14_99_99_99_99
        val isL12To15 = info.backupVersion == 0 ||
            sourceVersion in 1..VERSION_CODE_L12_MAX ||
            isL14 ||
            (sourceVersion in 15_00_00_00..VERSION_CODE_L15_MAX)

        val protoDims = info.gridState.gridSize.split(',')
        val protoCols = protoDims.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 }
        val protoRows = protoDims.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        val protoHotseat = info.gridState.hotseatCount.takeIf { it in 1..12 }

        val targetCols = info.workspaceColumns.takeIf { it > 0 }
            ?: protoCols
            ?: inferredGrid?.columns
        val targetRows = info.workspaceRows.takeIf { it > 0 }
            ?: protoRows
            ?: inferredGrid?.rows
        val targetHotseat = info.hotseatColumns.takeIf { it in 1..12 }
            ?: inferredGrid?.hotseatColumns
            ?: protoHotseat

        val existingCached = prefs2.getCachedPreferences()
        val hasSpKey = { key: String -> launcherSp.contains(key) }

        prefs2.batchEdit {
            // 1. Always sync explicit/inferred grid dimensions from BackupInfo so IDP & DataStore agree.
            targetCols?.let { this[prefs2.workspaceColumns.key] = it }
            targetRows?.let { this[prefs2.workspaceRows.key] = it }
            targetHotseat?.let { hotseat ->
                val currentHotseat = this[prefs2.hotseatColumns.key]
                // Avoid overwriting a valid multi-row/page dock base column count with numDatabaseHotseatIcons.
                if (info.hotseatColumns > 0 || currentHotseat == null || currentHotseat !in 1..12) {
                    this[prefs2.hotseatColumns.key] = hotseat
                }
            }
            if (info.drawerColumns > 0) {
                this[prefs2.drawerColumns.key] = info.drawerColumns
            }

            // 2. Migrate legacy tint_icon_pack_backgrounds -> colorize_icon_pack_background.
            if (hasSpKey(SP_TINT_ICON_PACK_BG) && prefs2.colorizeIconPackBackground.key !in existingCached) {
                val legacyTint = runCatching { launcherSp.getBoolean(SP_TINT_ICON_PACK_BG, false) }.getOrDefault(false)
                this[prefs2.colorizeIconPackBackground.key] = legacyTint
            }

            // 3. Backfill ONLY absent keys for pre-16 backups whose defaults changed in Lawnchair 16.
            if (isPre16 && isL12To15) {
                if (prefs2.drawerOpacity.key !in existingCached && !hasSpKey("pref_drawerOpacity")) {
                    this[prefs2.drawerOpacity.key] = 1.0f
                }
                if (prefs2.coloredBackgroundLightness.key !in existingCached &&
                    !hasSpKey("pref_coloredBackgroundLightness")
                ) {
                    this[prefs2.coloredBackgroundLightness.key] = 0.9f
                }
                if (prefs2.twoLineAllApps.key !in existingCached && !hasSpKey("two_line_all_apps")) {
                    this[prefs2.twoLineAllApps.key] = true
                }
                if (info.drawerColumns <= 0 &&
                    prefs2.drawerColumns.key !in existingCached &&
                    !hasSpKey("pref_allAppsColumns") &&
                    targetCols != null
                ) {
                    this[prefs2.drawerColumns.key] = targetCols
                }
                val themedPack = this[prefs2.themedIconPackPackage.key]
                    ?: existingCached[prefs2.themedIconPackPackage.key]
                    ?: runCatching { launcherSp.getString("pref_themedIconPackPackage", "") }.getOrNull().orEmpty()
                if (themedPack.isNotEmpty() &&
                    prefs2.prioritizeThemedIconSource.key !in existingCached &&
                    !hasSpKey("pref_prioritizeThemedIconSource")
                ) {
                    this[prefs2.prioritizeThemedIconSource.key] = true
                }
                if (isL14 && prefs2.themedIcons.key !in existingCached && !hasSpKey("themed_icons")) {
                    this[prefs2.themedIcons.key] = true
                }
            }
        }
        prefs2.flushBlocking()
        prefs2.syncMirroredPreferences(commit = true)
    }

    /**
     * Remaps cross-device / recreated profile references in Room [AppDatabase] and
     * [PreferenceManager2] DataStore after [com.android.launcher3.provider.RestoreDbTask.sanitizeDB]
     * resolves managed profiles.
     */
    fun remapAuxiliaryProfileReferences(
        context: Context,
        serialMapping: Map<Long, Long>,
        userIdMapping: Map<Int, Int>,
    ) {
        if (serialMapping.isEmpty() && userIdMapping.isEmpty()) return
        Log.i(TAG, "Remapping profile references: serials=$serialMapping, userIds=$userIdMapping")

        // 1. Remap Room AppDatabase (IconOverride, FolderItems, WebApps).
        if (userIdMapping.isNotEmpty() || serialMapping.isNotEmpty()) {
            runCatching {
                val roomDb = AppDatabase.INSTANCE.get(context).openHelper.writableDatabase
                roomDb.beginTransaction()
                try {
                    if (userIdMapping.isNotEmpty()) {
                        remapComponentKeyColumn(roomDb, "IconOverride", "target", userIdMapping, replaceOnConflict = true)
                        remapComponentKeyColumn(roomDb, "FolderItems", "item_info", userIdMapping, replaceOnConflict = false)
                    }
                    if (serialMapping.isNotEmpty()) {
                        remapWebAppSerials(roomDb, serialMapping)
                    }
                    roomDb.setTransactionSuccessful()
                } finally {
                    roomDb.endTransaction()
                }
            }.onFailure { Log.w(TAG, "Failed to remap Room profile references", it) }
        }

        // 2. Remap PreferenceManager2 DataStore keys embedding ComponentKey strings.
        if (userIdMapping.isNotEmpty()) {
            runCatching {
                val prefs2 = PreferenceManager2.getInstance(context)
                prefs2.batchEdit {
                    // custom_app_name (JSONObject mapping ComponentKey -> String)
                    this[prefs2.customAppName.key]?.takeIf { it.isNotBlank() }?.let { raw ->
                        runCatching {
                            val src = JSONObject(raw)
                            val dst = JSONObject()
                            var changed = false
                            src.keys().forEach { keyStr ->
                                val remapped = remapComponentKeyString(keyStr, userIdMapping)
                                if (remapped != keyStr) changed = true
                                dst.put(remapped, src.getString(keyStr))
                            }
                            if (changed) this[prefs2.customAppName.key] = dst.toString()
                        }
                    }

                    // hidden_apps (Set<String> of ComponentKeys)
                    this[prefs2.hiddenApps.key]?.let { rawSet ->
                        var changed = false
                        val remappedSet = rawSet.mapTo(linkedSetOf()) { keyStr ->
                            remapComponentKeyString(keyStr, userIdMapping).also { if (it != keyStr) changed = true }
                        }
                        if (changed) this[prefs2.hiddenApps.key] = remappedSet
                    }

                    // custom_drawer_tabs (JSON list of DrawerTab with apps & folders)
                    this[prefs2.customDrawerTabs.key]?.takeIf { it.isNotBlank() }?.let { raw ->
                        val tabs = DrawerTab.decodeList(raw)
                        if (tabs.isNotEmpty()) {
                            var changed = false
                            val remappedTabs = tabs.map { tab ->
                                val newApps = tab.apps.mapTo(linkedSetOf()) { keyStr ->
                                    remapComponentKeyString(keyStr, userIdMapping)
                                        .also { if (it != keyStr) changed = true }
                                }
                                val newFolders = tab.folders.map { folder ->
                                    val newFolderApps = folder.apps.mapTo(linkedSetOf()) { keyStr ->
                                        remapComponentKeyString(keyStr, userIdMapping)
                                            .also { if (it != keyStr) changed = true }
                                    }
                                    folder.copy(apps = newFolderApps)
                                }
                                tab.copy(apps = newApps, folders = newFolders)
                            }
                            if (changed) {
                                this[prefs2.customDrawerTabs.key] = DrawerTab.encodeList(remappedTabs)
                            }
                        }
                    }

                    // Per-app gestures stored as string keys "<componentKey>:<GestureType>"
                    val gestureUpdates = mutableListOf<Pair<Preferences.Key<String>, Preferences.Key<String>>>()
                    asMap().keys.forEach { prefKey ->
                        val name = prefKey.name
                        val suffix = GESTURE_SUFFIXES.firstOrNull { name.endsWith(it) } ?: return@forEach
                        val rawComp = name.removeSuffix(suffix)
                        val remappedComp = remapComponentKeyString(rawComp, userIdMapping)
                        if (remappedComp != rawComp) {
                            @Suppress("UNCHECKED_CAST")
                            val oldKey = prefKey as? Preferences.Key<String> ?: return@forEach
                            gestureUpdates += oldKey to stringPreferencesKey("$remappedComp$suffix")
                        }
                    }
                    gestureUpdates.forEach { (oldKey, newKey) ->
                        val value = this[oldKey]
                        if (value != null) {
                            this.remove(oldKey)
                            this[newKey] = value
                        }
                    }
                }
                prefs2.flushBlocking()
                prefs2.syncMirroredPreferences(commit = true)
            }.onFailure { Log.w(TAG, "Failed to remap DataStore profile references", it) }
        }
    }

    private fun remapComponentKeyString(raw: String, userIdMapping: Map<Int, Int>): String {
        val sep = raw.lastIndexOf('#')
        if (sep < 0 || sep + 1 >= raw.length) return raw
        val oldUserId = raw.substring(sep + 1).toIntOrNull() ?: return raw
        val newUserId = userIdMapping[oldUserId] ?: return raw
        return "${raw.substring(0, sep)}#$newUserId"
    }

    private fun remapComponentKeyColumn(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        column: String,
        userIdMapping: Map<Int, Int>,
        replaceOnConflict: Boolean,
    ) {
        val updates = mutableListOf<Pair<String, String>>()
        db.query("SELECT DISTINCT `$column` FROM `$table` WHERE `$column` IS NOT NULL").use { cursor ->
            while (cursor.moveToNext()) {
                val oldVal = cursor.getString(0) ?: continue
                val newVal = remapComponentKeyString(oldVal, userIdMapping)
                if (newVal != oldVal) updates += oldVal to newVal
            }
        }
        // Two-phase update avoids collisions when swapping two profile IDs (e.g. 10 <-> 11).
        val tempUpdates = updates.mapIndexed { idx, (oldVal, newVal) ->
            Triple(oldVal, "__lc_tmp_profile_${idx}__$newVal", newVal)
        }
        tempUpdates.forEach { (oldVal, tmpVal, _) ->
            val conflictClause = if (replaceOnConflict) "OR REPLACE " else ""
            db.execSQL("UPDATE $conflictClause`$table` SET `$column` = ? WHERE `$column` = ?", arrayOf(tmpVal, oldVal))
        }
        tempUpdates.forEach { (_, tmpVal, newVal) ->
            val conflictClause = if (replaceOnConflict) "OR REPLACE " else ""
            db.execSQL("UPDATE $conflictClause`$table` SET `$column` = ? WHERE `$column` = ?", arrayOf(newVal, tmpVal))
        }
    }

    private fun remapWebAppSerials(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        serialMapping: Map<Long, Long>,
    ) {
        val offset = -1_000_000_000L
        val tempMoves = mutableListOf<Pair<Long, Long>>()
        serialMapping.entries.forEachIndexed { idx, (oldSerial, newSerial) ->
            val tmpSerial = offset - idx
            db.execSQL(
                "UPDATE OR REPLACE `WebApps` SET `userSerial` = ? WHERE `userSerial` = ?",
                arrayOf(tmpSerial, oldSerial),
            )
            tempMoves += tmpSerial to newSerial
        }
        tempMoves.forEach { (tmpSerial, newSerial) ->
            db.execSQL(
                "UPDATE OR REPLACE `WebApps` SET `userSerial` = ? WHERE `userSerial` = ?",
                arrayOf(newSerial, tmpSerial),
            )
        }
    }

    /**
     * Proactively re-pins deep shortcuts and restored WebApps referenced in the restored DB so
     * shortcuts/PWAs (issues #5355, #7751) survive migrations when Lawnchair is default launcher.
     */
    fun repinRestoredShortcuts(context: Context, db: SQLiteDatabase) {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) return
        val userCache = UserCache.INSTANCE.get(context)

        val toPin = linkedMapOf<Pair<UserHandle, String>, MutableSet<String>>()
        runCatching {
            db.query(
                Favorites.TABLE_NAME,
                arrayOf(Favorites.INTENT, Favorites.PROFILE_ID),
                "${Favorites.ITEM_TYPE} = ?",
                arrayOf(Favorites.ITEM_TYPE_DEEP_SHORTCUT.toString()),
                null,
                null,
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val intentStr = cursor.getString(0) ?: continue
                    val serial = cursor.getLong(1)
                    val user = userCache.getUserForSerialNumber(serial) ?: Process.myUserHandle()
                    val intent = runCatching { android.content.Intent.parseUri(intentStr, 0) }.getOrNull() ?: continue
                    val key = ShortcutKey.fromIntent(intent, user) ?: continue
                    toPin.getOrPut(user to key.packageName) { linkedSetOf() }.add(key.id)
                }
            }
        }

        // Also include restored WebApps from Room DB.
        runCatching {
            val roomDb = AppDatabase.INSTANCE.get(context).openHelper.readableDatabase
            roomDb.query("SELECT sourcePackage, shortcutId, userSerial FROM WebApps").use { cursor ->
                while (cursor.moveToNext()) {
                    val pkg = cursor.getString(0) ?: continue
                    val shortcutId = cursor.getString(1) ?: continue
                    val serial = cursor.getLong(2)
                    val user = userCache.getUserForSerialNumber(serial) ?: continue
                    toPin.getOrPut(user to pkg) { linkedSetOf() }.add(shortcutId)
                }
            }
        }

        var extraFlags = ShortcutRequest.ALL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            extraFlags = extraFlags or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER or
                LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
        }

        toPin.forEach { (pair, wantedIds) ->
            val (user, pkg) = pair
            runCatching {
                val existingPinned = ShortcutRequest(context, user)
                    .forPackage(pkg)
                    .query(ShortcutRequest.PINNED or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    .mapTo(linkedSetOf()) { it.id }
                val available = ShortcutRequest(context, user)
                    .forPackage(pkg, wantedIds.toList())
                    .query(extraFlags or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    .map { it.id }
                if (available.isNotEmpty()) {
                    existingPinned.addAll(available)
                    launcherApps.pinShortcuts(pkg, existingPinned.toList(), user)
                }
            }.onFailure {
                Log.w(TAG, "Failed to re-pin shortcuts for $pkg (user=$user)", it)
            }
        }
    }

    /** Sanity-checks a ComponentKey string to ensure it parses cleanly. */
    fun isValidComponentKey(raw: String): Boolean {
        val sep = raw.indexOf('#')
        if (sep < 0) return false
        return ComponentName.unflattenFromString(raw.substring(0, sep)) != null
    }
}
