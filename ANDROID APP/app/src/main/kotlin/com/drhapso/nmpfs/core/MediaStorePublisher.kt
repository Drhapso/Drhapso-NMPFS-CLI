package com.drhapso.nmpfs.core

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.data.TrackInfo
import java.io.File

class MediaStorePublisher(private val context: Context) {

    fun findExisting(track: TrackInfo, settings: AppSettings): String? {
        if (!settings.skipExisting) return null
        val expectedStem = FormatDefaults.sanitizeName(track.displayName).lowercase()
        val targetExts = settings.targetExtensions
        for (ext in targetExts) {
            val isVideo = ext in FormatDefaults.ytDlpVideoFormats
            val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                queryMediaStore(expectedStem, ext, isVideo)
            } else {
                queryLegacyFile(track, ext, isVideo, settings.organizeByArtistAlbum)
            }
            if (found != null) return found
        }
        return null
    }

    private fun queryMediaStore(stemLower: String, ext: String, isVideo: Boolean): String? {
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.SIZE} > 0"
        val args = arrayOf("%NMPFS%")
        context.contentResolver.query(collection, projection, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val dotIdx = name.lastIndexOf('.')
                val nameStem = if (dotIdx > 0) name.substring(0, dotIdx) else name
                val nameExt = if (dotIdx > 0) name.substring(dotIdx + 1).lowercase() else ""
                if (nameStem.lowercase() == stemLower && nameExt == ext) {
                    val rel = c.getString(3).orEmpty()
                    return "$rel$name"
                }
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun queryLegacyFile(track: TrackInfo, ext: String, isVideo: Boolean, organized: Boolean): String? {
        val rootDir = Environment.getExternalStoragePublicDirectory(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        )
        val baseDir = File(rootDir, "NMPFS")
        val targetDir = if (organized) {
            File(
                File(baseDir, FormatDefaults.sanitizeName(track.artist, "Artista desconocido")),
                FormatDefaults.sanitizeName(track.album, "Álbum desconocido"),
            )
        } else baseDir
        val file = File(targetDir, "${FormatDefaults.sanitizeName(track.displayName)}.$ext")
        return if (file.isFile && file.length() > 0L) file.absolutePath else null
    }

    fun publish(sourceFile: File, track: TrackInfo, organized: Boolean, isVideo: Boolean): String {
        val ext = sourceFile.extension.lowercase().ifBlank { if (isVideo) "mp4" else "mp3" }
        val baseFolder = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        val subPath = buildString {
            append("$baseFolder/NMPFS")
            if (organized) {
                val artistDir = FormatDefaults.sanitizeName(track.artist, "Artista desconocido")
                val albumDir = FormatDefaults.sanitizeName(track.album, "Álbum desconocido")
                append("/$artistDir/$albumDir")
            }
        }
        val displayName = "${sourceFile.nameWithoutExtension.take(140)}.$ext"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (isVideo) "video/$ext" else "audio/$ext"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$subPath/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                if (!isVideo) {
                    if (track.title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, track.title)
                    if (track.artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, track.artist)
                    if (track.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, track.album)
                }
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("No se pudo crear archivo en MediaStore para $displayName")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("No se pudo abrir salida en MediaStore")
                val finishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, finishValues, null, null)
                "$subPath/$displayName"
            } catch (exc: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw exc
            }
        } else {
            @Suppress("DEPRECATION")
            val destDir = File(Environment.getExternalStorageDirectory(), subPath).apply { mkdirs() }
            val destFile = File(destDir, displayName)
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mime), null)
            destFile.absolutePath
        }
    }
}
