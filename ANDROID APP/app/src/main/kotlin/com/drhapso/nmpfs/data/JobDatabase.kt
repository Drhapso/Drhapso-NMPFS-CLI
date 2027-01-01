package com.drhapso.nmpfs.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class JobDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE jobs (
                job_id TEXT PRIMARY KEY,
                source_label TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE job_tracks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                job_id TEXT NOT NULL,
                track_key TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                duration_ms INTEGER,
                cover_url TEXT,
                direct_url TEXT,
                track_number INTEGER,
                track_id TEXT,
                status TEXT NOT NULL,
                output_path TEXT NOT NULL,
                error TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_job_tracks_job_id ON job_tracks(job_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS job_tracks")
        db.execSQL("DROP TABLE IF EXISTS jobs")
        onCreate(db)
    }

    @Synchronized
    fun createJob(
        sourceLabel: String,
        tracks: List<TrackInfo>,
        skippedIndices: Map<Int, String> = emptyMap(),
    ): String {
        val jobId = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val db = writableDatabase
        db.beginTransaction()
        try {
            val jobValues = ContentValues().apply {
                put("job_id", jobId)
                put("source_label", sourceLabel)
                put("created_at", System.currentTimeMillis())
            }
            db.insertOrThrow("jobs", null, jobValues)

            tracks.forEachIndexed { idx, t ->
                val skippedPath = skippedIndices[idx]
                val cv = ContentValues().apply {
                    put("job_id", jobId)
                    put("track_key", t.stableKey)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album)
                    if (t.durationMs != null) put("duration_ms", t.durationMs) else putNull("duration_ms")
                    if (t.coverUrl != null) put("cover_url", t.coverUrl) else putNull("cover_url")
                    if (t.directUrl != null) put("direct_url", t.directUrl) else putNull("direct_url")
                    if (t.trackNumber != null) put("track_number", t.trackNumber) else putNull("track_number")
                    if (t.trackId != null) put("track_id", t.trackId) else putNull("track_id")
                    put("status", if (skippedPath != null) TrackStatus.SKIPPED.name else TrackStatus.PENDING.name)
                    put("output_path", skippedPath ?: "")
                    put("error", "")
                }
                db.insertOrThrow("job_tracks", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return jobId
    }

    @Synchronized
    fun updateTrackStatus(
        entryId: Long,
        status: TrackStatus,
        outputPath: String = "",
        error: String = "",
    ) {
        val cv = ContentValues().apply {
            put("status", status.name)
            put("output_path", outputPath)
            put("error", error)
        }
        writableDatabase.update("job_tracks", cv, "id = ?", arrayOf(entryId.toString()))
    }

    @Synchronized
    fun resetFailedAndPending(jobId: String) {
        val cv = ContentValues().apply {
            put("status", TrackStatus.PENDING.name)
            put("error", "")
        }
        writableDatabase.update(
            "job_tracks",
            cv,
            "job_id = ? AND status IN (?, ?, ?)",
            arrayOf(
                jobId,
                TrackStatus.FAILED.name,
                TrackStatus.DOWNLOADING.name,
                TrackStatus.PENDING.name,
            ),
        )
    }

    @Synchronized
    fun loadLatestJob(): Pair<String, String>? {
        readableDatabase.rawQuery(
            "SELECT job_id, source_label FROM jobs ORDER BY created_at DESC LIMIT 1",
            null,
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) to c.getString(1) else null
        }
    }

    @Synchronized
    fun loadEntries(jobId: String): List<JobTrackEntry> {
        val list = mutableListOf<JobTrackEntry>()
        readableDatabase.rawQuery(
            """
            SELECT id, job_id, title, artist, album, duration_ms, cover_url, direct_url,
                   track_number, track_id, status, output_path, error
            FROM job_tracks WHERE job_id = ? ORDER BY id ASC
            """.trimIndent(),
            arrayOf(jobId),
        ).use { c ->
            while (c.moveToNext()) {
                val statusRaw = c.getString(10)
                val status = TrackStatus.entries.firstOrNull { it.name == statusRaw } ?: TrackStatus.PENDING
                val track = TrackInfo(
                    title = c.getString(2),
                    artist = c.getString(3),
                    album = c.getString(4),
                    durationMs = if (c.isNull(5)) null else c.getLong(5),
                    coverUrl = if (c.isNull(6)) null else c.getString(6),
                    directUrl = if (c.isNull(7)) null else c.getString(7),
                    trackNumber = if (c.isNull(8)) null else c.getInt(8),
                    trackId = if (c.isNull(9)) null else c.getString(9),
                )
                list += JobTrackEntry(
                    id = c.getLong(0),
                    jobId = c.getString(1),
                    track = track,
                    status = status,
                    outputPath = c.getString(11),
                    error = c.getString(12),
                )
            }
        }
        return list
    }

    @Synchronized
    fun clearJob(jobId: String) {
        writableDatabase.delete("job_tracks", "job_id = ?", arrayOf(jobId))
        writableDatabase.delete("jobs", "job_id = ?", arrayOf(jobId))
    }

    companion object {
        private const val DB_NAME = "nmpfs_jobs.db"
        private const val DB_VERSION = 1
    }
}
