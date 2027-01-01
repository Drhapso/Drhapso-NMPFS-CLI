package com.drhapso.nmpfs.core

import com.drhapso.nmpfs.data.TrackInfo
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class SearchPlatform(val label: String) {
    ALL("Todas"),
    YTMUSIC("YT Music"),
    ITUNES("iTunes"),
    YOUTUBE("YouTube"),
    SOUNDCLOUD("SoundCloud"),
}

data class MediaSearchResult(
    val id: String,
    val platform: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long? = null,
    val url: String? = null,
    val coverUrl: String? = null,
) {
    fun toTrackInfo(): TrackInfo = TrackInfo(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        coverUrl = coverUrl,
        directUrl = url,
    )
}

class MediaSearcher(
    private val downloadEngine: DownloadEngine,
    private val ytMusicClient: YtMusicClient = YtMusicClient(),
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(
        query: String,
        platform: SearchPlatform = SearchPlatform.ALL,
        limitPerPlatform: Int = 8,
    ): List<MediaSearchResult> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return@withContext emptyList()
        val combined = mutableListOf<MediaSearchResult>()

        if (platform == SearchPlatform.ALL || platform == SearchPlatform.YTMUSIC) {
            combined += ytMusicClient.searchOfficialSongs(cleaned, limit = limitPerPlatform)
        }
        if (platform == SearchPlatform.ALL || platform == SearchPlatform.ITUNES) {
            combined += searchItunes(cleaned, limit = limitPerPlatform)
        }
        if (platform == SearchPlatform.ALL || platform == SearchPlatform.YOUTUBE) {
            combined += searchYtDlp("ytsearch", "YouTube", cleaned, limit = limitPerPlatform)
        }
        if (platform == SearchPlatform.ALL || platform == SearchPlatform.SOUNDCLOUD) {
            combined += searchYtDlp("scsearch", "SoundCloud", cleaned, limit = limitPerPlatform)
        }
        combined
    }

    private fun searchItunes(query: String, limit: Int): List<MediaSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?term=$encoded&entity=song&limit=$limit")
            .get()
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val arr = obj["results"] as? JsonArray ?: return emptyList()
                arr.mapIndexedNotNull { idx, el ->
                    val item = el as? JsonObject ?: return@mapIndexedNotNull null
                    val title = item.str("trackName")
                    if (title.isBlank()) return@mapIndexedNotNull null
                    val art = item.str("artworkUrl100").replace("100x100bb", "600x600bb")
                    MediaSearchResult(
                        id = "itunes_${item.str("trackId").ifBlank { idx.toString() }}",
                        platform = "iTunes",
                        title = title,
                        artist = item.str("artistName"),
                        album = item.str("collectionName"),
                        durationMs = item["trackTimeMillis"]?.jsonPrimitive?.longOrNull,
                        url = null,
                        coverUrl = art.ifBlank { null },
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchYtDlp(
        prefix: String,
        platformName: String,
        query: String,
        limit: Int,
    ): List<MediaSearchResult> {
        if (downloadEngine.initialize().isFailure) return emptyList()
        val req = YoutubeDLRequest("$prefix$limit:$query")
        req.addOption("--dump-single-json")
        req.addOption("--flat-playlist")
        req.addOption("--no-warnings")
        req.addOption("--ignore-config")
        req.addOption("--no-update")
        req.addOption("--socket-timeout", "20")
        return try {
            val response = YoutubeDL.getInstance().execute(req, "search_${platformName}_${System.nanoTime()}")
            val out = response.out.trim()
            if (out.isEmpty()) return emptyList()
            val obj = json.parseToJsonElement(out).jsonObject
            val entries = obj["entries"] as? JsonArray ?: return emptyList()
            entries.mapIndexedNotNull { idx, el ->
                val item = el as? JsonObject ?: return@mapIndexedNotNull null
                val title = item.str("title")
                val url = item.str("webpage_url").ifBlank { item.str("url") }
                if (title.isBlank() || url.isBlank()) return@mapIndexedNotNull null
                val durSec = item["duration"]?.jsonPrimitive?.doubleOrNull
                MediaSearchResult(
                    id = "${platformName.lowercase()}_${item.str("id").ifBlank { idx.toString() }}",
                    platform = platformName,
                    title = title,
                    artist = item.str("uploader").ifBlank { item.str("channel") },
                    album = "",
                    durationMs = durSec?.let { (it * 1000.0).toLong() },
                    url = url,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.str(key: String): String =
        this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
}
