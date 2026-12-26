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
                val schema = mutableListOf<Pair<String, String>>()
                val tables = mutableListOf<String>()
                input.rawQuery(
                    """
                    SELECT type, name, sql FROM sqlite_master
                    WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%'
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
                            tables += name
                        }
                        schema += name to sql
                    }
                }

                SQLiteDatabase.openOrCreateDatabase(destination, null).use { output ->
                    output.beginTransaction()
                    try {
                        schema.filter { it.first in tables }.forEach { (_, sql) -> output.execSQL(sql) }
                        tables.forEach { name ->
                            val quotedName = quoteIdentifier(name)
                            input.rawQuery("SELECT * FROM $quotedName", null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val values = ContentValues()
                                    copyRow(cursor, values)
                                    output.insertOrThrow(quotedName, null, values)
                                }
                            }
                        }
                        schema.filter { it.first !in tables }.forEach { (_, sql) -> output.execSQL(sql) }
                        input.rawQuery("SELECT name FROM sqlite_master WHERE name = 'sqlite_sequence'", null).use { sequence ->
                            if (sequence.moveToFirst()) {
                                output.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'", null).use { outCheck ->
                                    if (outCheck.moveToFirst()) {
                                        // sqlite_sequence exists automatically when AUTOINCREMENT tables are populated.
                                    }
                                }
                                if (hasTable(output, "sqlite_sequence")) {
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
        val readOnly = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        val flags = (if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE) or
            SQLiteDatabase.NO_LOCALIZED_COLLATORS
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
