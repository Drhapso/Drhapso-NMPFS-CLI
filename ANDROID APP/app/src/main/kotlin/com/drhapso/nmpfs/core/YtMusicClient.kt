package com.drhapso.nmpfs.core

import com.drhapso.nmpfs.data.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class YtMusicAlbum(
    val browseId: String,
    val playlistId: String? = null,
    val title: String,
    val artist: String = "",
    val releaseType: String = "Álbum",
    val year: String = "",
    val coverUrl: String? = null,
) {
    val officialUrl: String
        get() = when {
            !playlistId.isNullOrBlank() -> "https://music.youtube.com/playlist?list=$playlistId"
            else -> "https://music.youtube.com/browse/$browseId"
        }
}

class YtMusicClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val YTM_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val YTM_BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val PARAMS_ALBUMS = "EgWKAQIYAWoMEA4QChADEAQQCRAF"
        private const val PARAMS_SONGS = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val YEAR_RE = Regex("""\b(19\d{2}|20\d{2})\b""")
        private val DURATION_RE = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
        private val BROWSE_URL_RE = Regex("""https?://music\.youtube\.com/browse/(MPREb_[a-zA-Z0-9_-]+)""")
        private val PLAYLIST_URL_RE = Regex("""https?://music\.youtube\.com/playlist\?(?:[^#\s]*&)?list=(OLAK5uy_[a-zA-Z0-9_-]+)""")

        fun parseYtMusicAlbumBrowseId(rawInput: String): String? {
            val cleaned = rawInput.trim()
            BROWSE_URL_RE.find(cleaned)?.let { return it.groupValues[1] }
            PLAYLIST_URL_RE.find(cleaned)?.let { return "VL${it.groupValues[1]}" }
            return null
        }

        fun parseDurationMs(raw: String): Long? {
            val text = raw.trim()
            if (!DURATION_RE.matches(text)) return null
            val parts = text.split(":").mapNotNull { it.toLongOrNull() }
            return when (parts.size) {
                2 -> (parts[0] * 60L + parts[1]) * 1000L
                3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
                else -> null
            }
        }

        fun parseAlbumSubtitle(raw: String): Triple<String, String, String> {
            val segments = raw.split("•", "·")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            var releaseType = "Álbum"
            var year = ""
            val artistParts = mutableListOf<String>()

            segments.forEachIndexed { idx, seg ->
                val lower = seg.lowercase()
                when {
                    YEAR_RE.matches(seg) -> year = seg
                    idx == 0 && (
                        lower.contains("álbum") || lower.contains("album") ||
                            lower == "ep" || lower.contains("single") || lower.contains("sencillo")
                        ) -> releaseType = normalizeReleaseType(seg)
                    else -> artistParts += seg
                }
            }
            return Triple(releaseType, artistParts.joinToString(", "), year)
        }

        private fun normalizeReleaseType(raw: String): String {
            val lower = raw.trim().lowercase()
            return when {
                lower == "ep" -> "EP"
                lower.contains("single") || lower.contains("sencillo") -> "Single"
                else -> "Álbum"
            }
        }
    }

    suspend fun searchOfficialAlbums(
        query: String,
        limit: Int = 20,
    ): List<YtMusicAlbum> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return@withContext emptyList()
        val payload = buildJsonObject {
            putContext()
            put("query", cleaned)
            put("params", PARAMS_ALBUMS)
        }
        val root = postJson(YTM_SEARCH_URL, payload) ?: return@withContext emptyList()
        val items = extractShelfItems(root)
        items.mapNotNull { el ->
            val renderer = (el as? JsonObject)?.obj("musicResponsiveListItemRenderer") ?: return@mapNotNull null
            val browseId = renderer.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId").orEmpty()
            if (!browseId.startsWith("MPREb_")) return@mapNotNull null
            val title = flexColumnText(renderer, 0)
            if (title.isBlank()) return@mapNotNull null
            val subText = flexColumnText(renderer, 1)
            val (releaseType, artist, year) = parseAlbumSubtitle(subText)
            val playlistId = renderer.obj("overlay")
                ?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")
                ?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")
                ?.obj("watchPlaylistEndpoint")
                ?.str("playlistId")
                ?.takeIf { it.isNotBlank() }
            val coverUrl = extractLastThumbnail(renderer.obj("thumbnail"))
            YtMusicAlbum(
                browseId = browseId,
                playlistId = playlistId,
                title = title,
                artist = artist,
                releaseType = releaseType,
                year = year,
                coverUrl = coverUrl,
            )
        }.distinctBy { it.browseId }.take(limit)
    }

    suspend fun searchOfficialSongs(
        query: String,
        limit: Int = 12,
    ): List<MediaSearchResult> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return@withContext emptyList()
        val payload = buildJsonObject {
            putContext()
            put("query", cleaned)
            put("params", PARAMS_SONGS)
        }
        val root = postJson(YTM_SEARCH_URL, payload) ?: return@withContext emptyList()
        val items = extractShelfItems(root)
        items.mapIndexedNotNull { idx, el ->
            val renderer = (el as? JsonObject)?.obj("musicResponsiveListItemRenderer") ?: return@mapIndexedNotNull null
            val title = flexColumnText(renderer, 0)
            if (title.isBlank()) return@mapIndexedNotNull null
            val videoId = renderer.obj("playlistItemData")?.str("videoId").orEmpty()
                .ifBlank { firstWatchVideoId(renderer, 0) }
            if (videoId.isBlank()) return@mapIndexedNotNull null

            val runs = flexColumnRuns(renderer, 1)
            val artists = mutableListOf<String>()
            var album = ""
            var durationMs: Long? = null
            var seenSeparator = false

            runs.forEach { run ->
                val text = run.str("text").trim()
                if (text.isEmpty()) return@forEach
                if (text == "•" || text == "·") {
                    seenSeparator = true
                    return@forEach
                }
                val pageType = run.obj("navigationEndpoint")
                    ?.obj("browseEndpoint")
                    ?.obj("browseEndpointContextSupportedConfigs")
                    ?.obj("browseEndpointContextMusicConfig")
                    ?.str("pageType")
                    .orEmpty()
                when {
                    pageType == "MUSIC_PAGE_TYPE_ARTIST" -> artists += text
                    pageType == "MUSIC_PAGE_TYPE_ALBUM" -> if (album.isBlank()) album = text
                    DURATION_RE.matches(text) -> durationMs = parseDurationMs(text)
                    !seenSeparator && artists.isEmpty() && text != "y" && text != "&" && text != "," -> {
                        if (!text.contains("reproducciones", ignoreCase = true) && !text.contains("plays", ignoreCase = true)) {
                            artists += text
                        }
                    }
                }
            }

            val coverUrl = extractLastThumbnail(renderer.obj("thumbnail"))
            MediaSearchResult(
                id = "ytmusic_${videoId.ifBlank { idx.toString() }}",
                platform = "YT Music",
                title = title,
                artist = artists.distinct().joinToString(", "),
                album = album,
                durationMs = durationMs,
                url = "https://music.youtube.com/watch?v=$videoId",
                coverUrl = coverUrl,
            )
        }.distinctBy { it.id }.take(limit)
    }

    suspend fun fetchAlbumTracks(
        browseId: String,
        fallbackAlbumTitle: String = "",
        fallbackArtist: String = "",
        fallbackCover: String? = null,
    ): List<TrackInfo> = withContext(Dispatchers.IO) {
        val cleanId = browseId.trim()
        if (cleanId.isEmpty()) return@withContext emptyList()
        val payload = buildJsonObject {
            putContext()
            put("browseId", cleanId)
        }
        val root = postJson(YTM_BROWSE_URL, payload) ?: return@withContext emptyList()

        val header = extractAlbumHeader(root)
        val albumTitle = header?.let { runsText(it.obj("title")?.arr("runs")) }?.ifBlank { fallbackAlbumTitle } ?: fallbackAlbumTitle
        val albumArtist = header?.let { runsText(it.obj("straplineTextOne")?.arr("runs")) }?.ifBlank { fallbackArtist } ?: fallbackArtist
        val coverUrl = header?.let { extractLastThumbnail(it.obj("thumbnail")) } ?: fallbackCover

        val trackItems = extractBrowseTrackItems(root)
        val tracks = mutableListOf<TrackInfo>()
        trackItems.forEach { el ->
            val renderer = (el as? JsonObject)?.obj("musicResponsiveListItemRenderer") ?: return@forEach
            val title = flexColumnText(renderer, 0)
            if (title.isBlank()) return@forEach
            val videoId = renderer.obj("playlistItemData")?.str("videoId").orEmpty()
                .ifBlank { firstWatchVideoId(renderer, 0) }
            if (videoId.isBlank()) return@forEach

            val trackArtistRaw = flexColumnText(renderer, 1)
            val trackArtist = if (
                trackArtistRaw.isBlank() ||
                trackArtistRaw.contains("reproducciones", ignoreCase = true) ||
                trackArtistRaw.contains("plays", ignoreCase = true) ||
                trackArtistRaw.contains("vistas", ignoreCase = true) ||
                trackArtistRaw.contains("views", ignoreCase = true)
            ) {
                albumArtist
            } else {
                trackArtistRaw
            }

            val durText = renderer.arr("fixedColumns")
                ?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.obj("musicResponsiveListItemFixedColumnRenderer")
                ?.obj("text")
                ?.arr("runs")
                ?.let(::runsText)
                .orEmpty()

            val idxText = runsText(renderer.obj("index")?.arr("runs"))
            val trackNumber = idxText.toIntOrNull() ?: (tracks.size + 1)

            tracks += TrackInfo(
                title = title,
                artist = trackArtist,
                album = albumTitle,
                durationMs = parseDurationMs(durText),
                coverUrl = coverUrl,
                directUrl = "https://music.youtube.com/watch?v=$videoId",
                trackNumber = trackNumber,
                trackId = "ytm:$videoId",
            )
        }
        tracks
    }

    private fun postJson(url: String, body: JsonObject): JsonObject? {
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("User-Agent", DEFAULT_UA)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return null
                json.parseToJsonElement(raw).jsonObject
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putContext() {
        putJsonObject("context") {
            putJsonObject("client") {
                put("clientName", "WEB_REMIX")
                put("clientVersion", "1.20250101.01.00")
                put("hl", "es")
                put("gl", "US")
            }
        }
    }

    private fun extractShelfItems(root: JsonObject): JsonArray {
        val tabs = root.obj("contents")
            ?.obj("tabbedSearchResultsRenderer")
            ?.arr("tabs")
            ?: return JsonArray(emptyList())
        val firstTab = (tabs.firstOrNull() as? JsonObject)?.obj("tabRenderer") ?: return JsonArray(emptyList())
        val sections = firstTab.obj("content")?.obj("sectionListRenderer")?.arr("contents") ?: return JsonArray(emptyList())
        for (sec in sections) {
            val shelf = (sec as? JsonObject)?.obj("musicShelfRenderer")
            val contents = shelf?.arr("contents")
            if (!contents.isNullOrEmpty()) return contents
        }
        return JsonArray(emptyList())
    }

    private fun extractAlbumHeader(root: JsonObject): JsonObject? {
        val contents = root.obj("contents") ?: return null
        contents.obj("twoColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.let { (it as? JsonObject)?.obj("tabRenderer")?.obj("content")?.obj("sectionListRenderer")?.arr("contents") }
            ?.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                obj.obj("musicResponsiveHeaderRenderer")?.let { return it }
            }
        root.obj("header")?.obj("musicDetailHeaderRenderer")?.let { return it }
        return null
    }

    private fun extractBrowseTrackItems(root: JsonObject): JsonArray {
        val contents = root.obj("contents") ?: return JsonArray(emptyList())
        val secondarySections = contents.obj("twoColumnBrowseResultsRenderer")
            ?.obj("secondaryContents")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
        if (secondarySections != null) {
            for (sec in secondarySections) {
                val obj = sec as? JsonObject ?: continue
                val shelf = obj.obj("musicShelfRenderer")?.arr("contents")
                    ?: obj.obj("musicPlaylistShelfRenderer")?.arr("contents")
                if (!shelf.isNullOrEmpty()) return shelf
            }
        }
        val singleSections = contents.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.let { (it as? JsonObject)?.obj("tabRenderer")?.obj("content")?.obj("sectionListRenderer")?.arr("contents") }
        if (singleSections != null) {
            for (sec in singleSections) {
                val obj = sec as? JsonObject ?: continue
                val shelf = obj.obj("musicShelfRenderer")?.arr("contents")
                    ?: obj.obj("musicPlaylistShelfRenderer")?.arr("contents")
                if (!shelf.isNullOrEmpty()) return shelf
            }
        }
        return JsonArray(emptyList())
    }

    private fun flexColumnRuns(renderer: JsonObject, index: Int): List<JsonObject> {
        val arr = renderer.arr("flexColumns") ?: return emptyList()
        val col = arr.getOrNull(index) as? JsonObject ?: return emptyList()
        return col.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")
            ?.arr("runs")
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
    }

    private fun flexColumnText(renderer: JsonObject, index: Int): String =
        flexColumnRuns(renderer, index).joinToString("") { it.str("text") }.trim()

    private fun firstWatchVideoId(renderer: JsonObject, columnIndex: Int): String {
        flexColumnRuns(renderer, columnIndex).forEach { run ->
            val vid = run.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            if (!vid.isNullOrBlank()) return vid
        }
        return ""
    }

    private fun extractLastThumbnail(thumbnailObj: JsonObject?): String? {
        val thumbs = thumbnailObj
            ?.obj("musicThumbnailRenderer")
            ?.obj("thumbnail")
            ?.arr("thumbnails")
            ?: thumbnailObj?.obj("croppedSquareThumbnailRenderer")?.obj("thumbnail")?.arr("thumbnails")
            ?: return null
        val last = thumbs.lastOrNull() as? JsonObject ?: return null
        return last.str("url").takeIf { it.isNotBlank() }
    }

    private fun runsText(runs: JsonArray?): String =
        runs?.mapNotNull { (it as? JsonObject)?.str("text") }?.joinToString("")?.trim().orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
}
