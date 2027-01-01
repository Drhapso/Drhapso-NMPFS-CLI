package com.drhapso.nmpfs.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.drhapso.nmpfs.data.FormatDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class LibraryMediaItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val dateAddedSec: Long,
    val isVideo: Boolean,
    val mimeType: String,
) {
    val folderLabel: String
        get() = relativePath.trimEnd('/').ifBlank { if (isVideo) "Movies/NMPFS" else "Music/NMPFS" }

    val shortFolderLabel: String
        get() {
            val clean = relativePath.trimEnd('/')
            val idx = clean.indexOf("NMPFS", ignoreCase = true)
            return if (idx >= 0) {
                clean.substring(idx + 5).trim('/').ifBlank { "Raíz NMPFS" }
            } else clean.ifBlank { "Raíz NMPFS" }
        }

    val sizeMb: Double
        get() = sizeBytes.toDouble() / (1024.0 * 1024.0)
}

data class LibraryFolderSummary(
    val path: String,
    val label: String,
    val itemCount: Int,
    val audioCount: Int,
    val videoCount: Int,
)

class LibraryRepository(private val context: Context) {

    companion object {
        fun matchesText(
            title: String,
            artist: String,
            album: String,
            displayName: String,
            relativePath: String,
            query: String,
        ): Boolean {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return true
            return q in title.lowercase() ||
                q in artist.lowercase() ||
                q in album.lowercase() ||
                q in displayName.lowercase() ||
                q in relativePath.lowercase()
        }

        fun matchesQuery(item: LibraryMediaItem, query: String): Boolean =
            matchesText(
                title = item.title,
                artist = item.artist,
                album = item.album,
                displayName = item.displayName,
                relativePath = item.relativePath,
                query = query,
            )

        fun buildFolders(items: List<LibraryMediaItem>): List<LibraryFolderSummary> {
            return items.groupBy { it.folderLabel }
                .map { (path, group) ->
                    val audioCount = group.count { !it.isVideo }
                    val videoCount = group.count { it.isVideo }
                    LibraryFolderSummary(
                        path = path,
                        label = group.first().shortFolderLabel,
                        itemCount = group.size,
                        audioCount = audioCount,
                        videoCount = videoCount,
                    )
                }
                .sortedBy { it.label.lowercase() }
        }

        fun formatDuration(ms: Long): String {
            if (ms <= 0L) return "--:--"
            val totalSec = ms / 1000L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }

    suspend fun loadAll(): List<LibraryMediaItem> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val audio = queryMediaStore(isVideo = false)
            val video = queryMediaStore(isVideo = true)
            (audio + video).sortedByDescending { it.dateAddedSec }
        } else {
            val audio = scanLegacyDirectory(isVideo = false)
            val video = scanLegacyDirectory(isVideo = true)
            (audio + video).sortedByDescending { it.dateAddedSec }
        }
    }

    private fun queryMediaStore(isVideo: Boolean): List<LibraryMediaItem> {
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = if (isVideo) {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.TITLE,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.MIME_TYPE,
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.TITLE,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
            )
        }
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.SIZE} > 0"
        val args = arrayOf("%NMPFS%")
        val sort = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        val result = mutableListOf<LibraryMediaItem>()
        try {
            context.contentResolver.query(collection, projection, selection, args, sort)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val displayName = c.getString(1).orEmpty()
                    val rawTitle = c.getString(2).orEmpty()
                    val relPath = c.getString(3).orEmpty()
                    val size = c.getLong(4)
                    val duration = c.getLong(5)
                    val dateAdded = c.getLong(6)
                    val mime = c.getString(7).orEmpty().ifBlank { if (isVideo) "video/*" else "audio/*" }
                    val artist = if (!isVideo) c.getString(8).orEmpty().takeUnless { it == "<unknown>" }.orEmpty() else ""
                    val album = if (!isVideo) c.getString(9).orEmpty().takeUnless { it == "<unknown>" }.orEmpty() else ""
                    val contentUri = Uri.withAppendedPath(collection, id.toString())
                    result += LibraryMediaItem(
                        id = id,
                        uri = contentUri,
                        title = rawTitle.ifBlank { displayName.substringBeforeLast('.') },
                        artist = artist,
                        album = album,
                        displayName = displayName,
                        relativePath = relPath,
                        sizeBytes = size,
                        durationMs = duration,
                        dateAddedSec = dateAdded,
                        isVideo = isVideo,
                        mimeType = mime,
                    )
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    @Suppress("DEPRECATION")
    private fun scanLegacyDirectory(isVideo: Boolean): List<LibraryMediaItem> {
        val rootDir = Environment.getExternalStoragePublicDirectory(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        )
        val base = File(rootDir, "NMPFS")
        if (!base.exists()) return emptyList()
        val allowedExts = if (isVideo) FormatDefaults.ytDlpVideoFormats else FormatDefaults.audioFormats.toSet()
        val results = mutableListOf<LibraryMediaItem>()
        base.walkTopDown()
            .filter { it.isFile && it.length() > 0L && it.extension.lowercase() in allowedExts }
            .forEach { file ->
                val relParent = file.parentFile?.absolutePath
                    ?.removePrefix(Environment.getExternalStorageDirectory().absolutePath)
                    ?.trimStart('/')
                    .orEmpty()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                    ?: if (isVideo) "video/*" else "audio/*"
                val uri = try {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                } catch (_: Exception) {
                    Uri.fromFile(file)
                }
                val stem = file.nameWithoutExtension
                val parts = stem.split(" - ", limit = 2)
                results += LibraryMediaItem(
                    id = file.absolutePath.hashCode().toLong(),
                    uri = uri,
                    title = if (parts.size == 2) parts[1].trim() else stem,
                    artist = if (parts.size == 2) parts[0].trim() else "",
                    album = file.parentFile?.name?.takeUnless { it.equals("NMPFS", ignoreCase = true) }.orEmpty(),
                    displayName = file.name,
                    relativePath = "$relParent/",
                    sizeBytes = file.length(),
                    durationMs = 0L,
                    dateAddedSec = file.lastModified() / 1000L,
                    isVideo = isVideo,
                    mimeType = mime,
                )
            }
        return results
    }

    fun openExternal(item: LibraryMediaItem): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openDownloadFolder(relativePath: String = "Music/NMPFS"): Result<String> = runCatching {
        val cleanRel = relativePath.trim('/').ifBlank { "Music/NMPFS" }
        val docUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:$cleanRel",
        )
        val primaryIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(primaryIntent)
            return@runCatching cleanRel
        } catch (_: Exception) {
        }
        val treeUri = DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents",
            "primary:$cleanRel",
        )
        val fallbackIntent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, treeUri)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallbackIntent)
        cleanRel
    }

    fun findMatchForOutputPath(outputPath: String, items: List<LibraryMediaItem>): LibraryMediaItem? {
        if (outputPath.isBlank()) return null
        val fileName = outputPath.substringAfterLast('/').substringAfterLast('\\').lowercase()
        val normalized = outputPath.replace('\\', '/').trim('/').lowercase()
        return items.firstOrNull { item ->
            "${item.relativePath.trimEnd('/')}/${item.displayName}".trim('/').lowercase() == normalized
        } ?: items.firstOrNull { it.displayName.lowercase() == fileName }
    }
}
