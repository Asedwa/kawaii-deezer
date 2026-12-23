package com.asedwa.kawaiideezer.download

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import com.asedwa.kawaiideezer.ui.jsonTrack
import com.asedwa.kawaiideezer.ui.trackJson

/** Stores queue entries individually so a long playlist does not rewrite a giant JSON file per song. */
internal class DownloadDatabase(context: Context) : SQLiteOpenHelper(context, "downloads.db", null, 2) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE downloads (
            position INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE,
            track TEXT NOT NULL, quality TEXT NOT NULL, state TEXT NOT NULL,
            progress INTEGER NOT NULL DEFAULT 0, uri TEXT, error TEXT, partial TEXT,
            attempts INTEGER NOT NULL DEFAULT 0,
            playlist_id TEXT, playlist_name TEXT, actual_quality TEXT
        )""")
    }

    /**
     * Adds the nullable actual_quality column without raising the schema version, so builds that
     * predate the column can still open the same database.
     */
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (db.isReadOnly) return
        val hasColumn = db.rawQuery("PRAGMA table_info(downloads)", null).use { cursor ->
            val name = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.any { it == "actual_quality" }
        }
        if (!hasColumn) db.execSQL("ALTER TABLE downloads ADD COLUMN actual_quality TEXT")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE downloads ADD COLUMN playlist_id TEXT") }
            runCatching { db.execSQL("ALTER TABLE downloads ADD COLUMN playlist_name TEXT") }
        }
    }

    fun migrateLegacy(context: Context) {
        val prefs = context.getSharedPreferences("full_downloads", Context.MODE_PRIVATE)
        if (prefs.getBoolean("database_migrated", false)) return
        val list = try {
            val arr = JSONArray(prefs.getString("items", "[]"))
            (0 until arr.length()).mapNotNull { index -> runCatching {
                val json = arr.getJSONObject(index)
                fun optional(key: String) = json.optString(key).takeIf { it.isNotBlank() && it != "null" }
                SavedDownload(json.getString("id"), jsonTrack(json.getJSONObject("track")),
                    DownloadQuality.valueOf(json.getString("quality")), json.optString("state", "queued"),
                    json.optInt("progress"), optional("uri"), optional("error"), optional("partial"))
            }.getOrNull() }
        } catch (_: Exception) { emptyList() }
        insertAll(list)
        prefs.edit().remove("items").putBoolean("database_migrated", true).apply()
    }

    fun load(): List<SavedDownload> {
        val output = mutableListOf<SavedDownload>()
        readableDatabase.query(
            "downloads",
            arrayOf("id", "track", "quality", "state", "progress", "uri", "error", "partial", "attempts", "playlist_id", "playlist_name", "actual_quality"),
            null, null, null, null, "position ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    output.add(
                        SavedDownload(
                            id = cursor.getString(0),
                            track = jsonTrack(JSONObject(cursor.getString(1))),
                            quality = DownloadQuality.valueOf(cursor.getString(2)),
                            state = cursor.getString(3),
                            progress = cursor.getInt(4),
                            uri = cursor.getString(5),
                            error = cursor.getString(6),
                            partialUri = cursor.getString(7),
                            attempts = cursor.getInt(8),
                            playlistId = cursor.getString(9),
                            playlistName = cursor.getString(10),
                            actualQuality = cursor.getString(11)?.let(DownloadQuality::valueOf)
                        )
                    )
                }
            }
        }
        return output
    }

    fun insertAll(items: List<SavedDownload>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { db.insertWithOnConflict("downloads", null, values(it), SQLiteDatabase.CONFLICT_IGNORE) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun update(item: SavedDownload) {
        writableDatabase.update("downloads", values(item), "id = ?", arrayOf(item.id))
    }

    fun remove(id: String) { writableDatabase.delete("downloads", "id = ?", arrayOf(id)) }

    fun cancelAll(ids: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply { put("state", "cancelled"); putNull("error"); putNull("partial") }
            ids.forEach { db.update("downloads", values, "id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun values(item: SavedDownload) = ContentValues().apply {
        put("id", item.id)
        put("track", trackJson(item.track).toString())
        put("quality", item.quality.name)
        put("state", item.state)
        put("progress", item.progress)
        put("uri", item.uri)
        put("error", item.error)
        put("partial", item.partialUri)
        put("attempts", item.attempts)
        put("playlist_id", item.playlistId)
        put("playlist_name", item.playlistName)
        put("actual_quality", item.actualQuality?.name)
    }
}
