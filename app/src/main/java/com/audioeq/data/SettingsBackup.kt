package com.audioeq.data

import android.content.ContentValues
import android.content.SharedPreferences
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.audioeq.model.EqConstants
import org.json.JSONArray
import org.json.JSONObject

/**
 * Export / import of all user-made settings as a single JSON document:
 * custom presets, per-device route profiles, enhancer & subwoofer settings, speaker calibration,
 * hearing curve, custom headphone profiles and app preferences.
 *
 * Import merges: rows are replaced by primary key, nothing that is missing from the file is deleted.
 * Only whitelisted tables and only columns that exist in the current schema are written, so backups
 * from older or newer app versions still restore what they can.
 */
object SettingsBackup {

    const val FORMAT = "audioeq-settings-backup"
    const val VERSION = 1

    /** table name -> optional WHERE filter used on export */
    private val TABLES: Map<String, String?> = linkedMapOf(
        "presets" to "is_custom = 1",
        "route_profiles" to null,
        "device_enhancer_settings" to null,
        "enhancer_settings" to null,
        "speaker_calibration" to null,
        "hearing_curve" to null,
        "app_settings" to null
    )

    /** Device- or session-specific keys that should not travel between installations. */
    private val EXCLUDED_PREF_KEYS = setOf(
        "root_warning_accepted",
        "engine_mode",
        "active_route",
        "active_device_key"
    )

    data class ImportResult(
        val customPresets: Int,
        val tableRows: Int,
        val preferences: Int,
        val skippedTables: List<String>
    )

    fun export(db: SQLiteDatabase, prefs: SharedPreferences, appVersion: String): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("appVersion", appVersion)
        root.put("dbVersion", db.version)
        root.put("createdAt", System.currentTimeMillis())

        val tables = JSONObject()
        for ((table, filter) in TABLES) {
            if (!tableExists(db, table)) continue
            val rows = JSONArray()
            db.query(table, null, filter, null, null, null, null).use { c ->
                while (c.moveToNext()) rows.put(rowToJson(c))
            }
            tables.put(table, rows)
        }
        root.put("tables", tables)

        val prefsJson = JSONObject()
        for ((key, value) in prefs.all) {
            if (key in EXCLUDED_PREF_KEYS || value == null) continue
            val entry = JSONObject()
            when (value) {
                is Boolean -> entry.put("t", "bool").put("v", value)
                is Int -> entry.put("t", "int").put("v", value)
                is Long -> entry.put("t", "long").put("v", value)
                is Float -> entry.put("t", "float").put("v", value.toDouble())
                is String -> entry.put("t", "string").put("v", value)
                is Set<*> -> entry.put("t", "stringSet").put("v", JSONArray(value.filterIsInstance<String>()))
                else -> continue
            }
            prefsJson.put(key, entry)
        }
        root.put("preferences", prefsJson)

        return root.toString(2)
    }

    /** @throws IllegalArgumentException if the document is not an Audio EQ backup. */
    fun import(db: SQLiteDatabase, prefs: SharedPreferences, json: String): ImportResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalArgumentException("File is not valid JSON.")
        }
        require(root.optString("format") == FORMAT) { "This file is not an Audio EQ settings backup." }
        val version = root.optInt("version", 0)
        require(version in 1..VERSION) { "Backup format version $version is not supported by this app version." }

        val builtInPresetIds = EqConstants.BUILT_IN_PRESETS.map { it.id }.toSet()
        val tables = root.optJSONObject("tables") ?: JSONObject()
        var presetCount = 0
        var rowCount = 0
        val skipped = mutableListOf<String>()

        db.beginTransaction()
        try {
            for (table in TABLES.keys) {
                val rows = tables.optJSONArray(table) ?: continue
                if (!tableExists(db, table)) {
                    skipped += table
                    continue
                }
                val columns = tableColumns(db, table)
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    if (table == "presets") {
                        val id = row.optString("preset_id")
                        if (id.isBlank() || id in builtInPresetIds) continue
                        row.put("is_custom", 1)
                    }
                    val values = jsonToContentValues(row, columns)
                    if (values.size() == 0) continue
                    val inserted = try {
                        db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L
                    } catch (_: android.database.SQLException) {
                        false // incomplete row (e.g. missing NOT NULL column): skip it, keep the rest
                    }
                    if (inserted) {
                        if (table == "presets") presetCount++ else rowCount++
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        var prefCount = 0
        val prefsJson = root.optJSONObject("preferences")
        if (prefsJson != null) {
            val editor = prefs.edit()
            val keys = prefsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in EXCLUDED_PREF_KEYS) continue
                val entry = prefsJson.optJSONObject(key) ?: continue
                when (entry.optString("t")) {
                    "bool" -> editor.putBoolean(key, entry.optBoolean("v"))
                    "int" -> editor.putInt(key, entry.optInt("v"))
                    "long" -> editor.putLong(key, entry.optLong("v"))
                    "float" -> editor.putFloat(key, entry.optDouble("v").toFloat())
                    "string" -> editor.putString(key, entry.optString("v"))
                    "stringSet" -> {
                        val arr = entry.optJSONArray("v") ?: JSONArray()
                        editor.putStringSet(key, (0 until arr.length()).map { arr.optString(it) }.toSet())
                    }
                    else -> continue
                }
                prefCount++
            }
            // Synchronous on purpose: the app restarts right after an import.
            editor.commit()
        }

        return ImportResult(presetCount, rowCount, prefCount, skipped)
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table)
        ).use { it.moveToFirst() }

    private fun tableColumns(db: SQLiteDatabase, table: String): Map<String, String> {
        // table name comes from the TABLES whitelist, never from the file
        val result = mutableMapOf<String, String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            val typeIdx = c.getColumnIndexOrThrow("type")
            while (c.moveToNext()) result[c.getString(nameIdx)] = c.getString(typeIdx).uppercase()
        }
        return result
    }

    private fun rowToJson(c: Cursor): JSONObject {
        val obj = JSONObject()
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_INTEGER -> obj.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> obj.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_STRING -> obj.put(name, c.getString(i))
                else -> Unit // NULL / BLOB: not used by this schema
            }
        }
        return obj
    }

    private fun jsonToContentValues(row: JSONObject, columns: Map<String, String>): ContentValues {
        val values = ContentValues()
        val keys = row.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val type = columns[key] ?: continue
            val v = row.opt(key)
            when {
                v == null || v == JSONObject.NULL -> continue
                type.contains("INT") -> (v as? Number)?.let { values.put(key, it.toLong()) }
                type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB") ->
                    (v as? Number)?.let { values.put(key, it.toDouble()) }
                else -> values.put(key, v.toString())
            }
        }
        return values
    }
}
