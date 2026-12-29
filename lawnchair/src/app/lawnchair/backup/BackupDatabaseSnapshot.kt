package app.lawnchair.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import java.io.File

/**
 * Produces a consistent standalone SQLite snapshot from a live database without relying on
 * copying raw WAL/SHM side files while writers may be active.
 */
internal object BackupDatabaseSnapshot {

    fun create(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        SQLiteDatabase.deleteDatabase(destination)
        try {
            readSnapshot(source) { input ->
                val tableSchema = mutableListOf<Pair<String, String>>()
                val otherSchema = mutableListOf<String>()
                input.rawQuery(
                    """
                    SELECT type, name, sql FROM sqlite_master
                    WHERE sql IS NOT NULL
                      AND name NOT LIKE 'sqlite_%'
                      AND name != 'android_metadata'
                    ORDER BY CASE type
                        WHEN 'table' THEN 0
                        WHEN 'index' THEN 1
                        WHEN 'trigger' THEN 2
                        WHEN 'view' THEN 3
                        ELSE 4
                    END, rowid
                    """.trimIndent(),
                    null,
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val type = cursor.getString(0)
                        val name = cursor.getString(1)
                        val sql = cursor.getString(2)
                        if (type == "table") {
                            tableSchema += name to sql
                        } else {
                            otherSchema += sql
                        }
                    }
                }

                SQLiteDatabase.openDatabase(
                    destination.path,
                    null,
                    SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                ).use { output ->
                    output.beginTransaction()
                    try {
                        tableSchema.forEach { (_, sql) -> output.execSQL(sql) }
                        tableSchema.forEach { (name, _) ->
                            val quotedName = quoteIdentifier(name)
                            input.rawQuery("SELECT * FROM $quotedName", null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val values = ContentValues()
                                    copyRow(cursor, values)
                                    output.insertOrThrow(quotedName, null, values)
                                }
                            }
                        }
                        otherSchema.forEach { sql -> output.execSQL(sql) }
                        input.rawQuery("SELECT name FROM sqlite_master WHERE name = 'sqlite_sequence'", null).use { sequence ->
                            if (sequence.moveToFirst() && hasTable(output, "sqlite_sequence")) {
                                output.delete("sqlite_sequence", null, null)
                                input.rawQuery("SELECT * FROM sqlite_sequence", null).use { cursor ->
                                    while (cursor.moveToNext()) {
                                        val values = ContentValues()
                                        copyRow(cursor, values)
                                        output.insertOrThrow("sqlite_sequence", null, values)
                                    }
                                }
                            }
                        }
                        output.version = input.version
                        output.setTransactionSuccessful()
                    } finally {
                        output.endTransaction()
                    }
                }
            }
        } catch (t: Throwable) {
            SQLiteDatabase.deleteDatabase(destination)
            throw t
        }
    }

    internal fun <T> readSnapshot(source: File, read: (SQLiteDatabase) -> T): T {
        val hasWal = File("${source.path}-wal").exists()
        val readOnly = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        var flags = (if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE) or
            SQLiteDatabase.NO_LOCALIZED_COLLATORS
        if (hasWal && !readOnly) {
            // Keep WAL mode so SQLite does not try PRAGMA journal_mode=TRUNCATE on a live Room DB.
            flags = flags or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        }
        return SQLiteDatabase.openDatabase(source.path, null, flags).use { input ->
            if (readOnly) {
                input.beginTransactionReadOnly()
            } else {
                // Before API 35 Android has no public deferred/read-only transaction API.
                input.beginTransactionNonExclusive()
            }
            try {
                read(input)
            } finally {
                input.endTransaction()
            }
        }
    }

    private fun hasTable(db: SQLiteDatabase, name: String): Boolean = db.rawQuery(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
        arrayOf(name),
    ).use { it.moveToFirst() }

    private fun quoteIdentifier(name: String): String = "\"${name.replace("\"", "\"\"")}\""

    internal fun copyRow(cursor: Cursor, values: ContentValues) {
        repeat(cursor.columnCount) { column ->
            val name = cursor.getColumnName(column)
            when (cursor.getType(column)) {
                Cursor.FIELD_TYPE_NULL -> values.putNull(name)
                Cursor.FIELD_TYPE_BLOB -> values.put(name, cursor.getBlob(column))
                Cursor.FIELD_TYPE_INTEGER -> values.put(name, cursor.getLong(column))
                Cursor.FIELD_TYPE_FLOAT -> values.put(name, cursor.getDouble(column))
                else -> values.put(name, cursor.getString(column))
            }
        }
    }
}
