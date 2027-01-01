package com.drhapso.nmpfs.core

import com.drhapso.nmpfs.data.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ArtistCandidate(
    val id: String,
    val name: String,
    val country: String = "",
    val disambiguation: String = "",
    val source: String = "musicbrainz",
)

data class AlbumRelease(
    val id: String,
    val title: String,
    val releaseType: String = "Album",
    val year: String = "",
    val coverUrl: String? = null,
    val source: String = "musicbrainz",
)

class DiscographyIndexer {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var lastMbRequestMs: Long = 0L

    companion object {
        private const val MB_UA = "NMPFS-Android/1.0 (https://github.com/Drhapso/Drhapso-NMPFS-CLI)"
    }

    private suspend fun mbGet(url: String): JsonObject {
        val elapsed = System.currentTimeMillis() - lastMbRequestMs
        if (elapsed < 1050L) delay(1050L - elapsed)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MB_UA)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            lastMbRequestMs = System.currentTimeMillis()
            if (!resp.isSuccessful) throw IllegalStateException("MusicBrainz HTTP ${resp.code}")
            return json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
        }
    }

    suspend fun searchArtists(query: String, limit: Int = 8): List<ArtistCandidate> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return@withContext emptyList()
        val encoded = URLEncoder.encode(cleaned, "UTF-8")

        try {
            val data = mbGet("https://musicbrainz.org/ws/2/artist/?query=$encoded&fmt=json&limit=$limit")
            val artists = data.arr("artists")?.mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val id = a.str("id")
                val name = a.str("name")
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                ArtistCandidate(
                    id = id,
                    name = name,
                    country = a.str("country"),
                    disambiguation = a.str("disambiguation"),
                    source = "musicbrainz",
                )
            }.orEmpty()
            if (artists.isNotEmpty()) return@withContext artists
        } catch (_: Exception) {
        }

        searchArtistsItunes(cleaned, limit)
    }

    private fun searchArtistsItunes(query: String, limit: Int): List<ArtistCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?term=$encoded&entity=musicArtist&limit=$limit")
            .get()
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj.arr("results")?.mapNotNull { el ->
                    val a = el as? JsonObject ?: return@mapNotNull null
                    val id = a.str("artistId")
                    val name = a.str("artistName")
                    if (id.isBlank() || name.isBlank()) return@mapNotNull null
                    ArtistCandidate(
                        id = id,
                        name = name,
                        disambiguation = a.str("primaryGenreName"),
                        source = "itunes",
                    )
                }.orEmpty()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchDiscography(
        artist: ArtistCandidate,
        onStatus: ((String) -> Unit)? = null,
    ): List<AlbumRelease> = withContext(Dispatchers.IO) {
        if (artist.source == "itunes") {
            return@withContext fetchDiscographyItunes(artist.id)
        }
        val releases = mutableListOf<AlbumRelease>()
        val seen = mutableSetOf<String>()
        var offset = 0
        val limit = 100
        try {
            while (true) {
                onStatus?.invoke("Indexando discografía (${releases.size})...")
                val data = mbGet(
                    "https://musicbrainz.org/ws/2/release-group?artist=${artist.id}&fmt=json&limit=$limit&offset=$offset"
                )
                val groups = data.arr("release-groups") ?: break
                if (groups.isEmpty()) break
                groups.forEach { el ->
                    val rg = el as? JsonObject ?: return@forEach
                    val title = rg.str("title")
                    if (title.isBlank()) return@forEach
                    val ptype = rg.str("primary-type").ifBlank { "Other" }
                    if (ptype !in setOf("Album", "EP", "Single")) return@forEach
                    val secTypes = rg.arr("secondary-types")
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                        ?.filter { it.isNotEmpty() }.orEmpty()
                    val label = if (secTypes.isNotEmpty()) "$ptype (${secTypes.joinToString(", ")})" else ptype
                    val key = "${title.lowercase()}|$label"
                    if (!seen.add(key)) return@forEach
                    val date = rg.str("first-release-date")
                    val id = rg.str("id")
                    releases += AlbumRelease(
                        id = id,
                        title = title,
                        releaseType = label,
                        year = if (date.length >= 4) date.take(4) else "",
                        coverUrl = "https://coverartarchive.org/release-group/$id/front-500",
                        source = "musicbrainz",
                    )
                }
                val total = data["release-group-count"]?.jsonPrimitive?.intOrNull ?: 0
                offset += groups.size
                if (offset >= total) break
            }
        } catch (_: Exception) {
        }
        releases.sortedWith(compareBy({ it.year.ifBlank { "9999" } }, { it.title.lowercase() }))
    }

    private fun fetchDiscographyItunes(artistId: String): List<AlbumRelease> {
        val req = Request.Builder()
            .url("https://itunes.apple.com/lookup?id=$artistId&entity=album&limit=200")
            .get()
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj.arr("results")?.mapNotNull { el ->
                    val item = el as? JsonObject ?: return@mapNotNull null
                    if (item.str("wrapperType") != "collection") return@mapNotNull null
                    val title = item.str("collectionName")
                    val id = item.str("collectionId")
                    if (title.isBlank() || id.isBlank()) return@mapNotNull null
                    val date = item.str("releaseDate")
                    val art = item.str("artworkUrl100").replace("100x100bb", "600x600bb")
                    AlbumRelease(
                        id = id,
                        title = title,
                        releaseType = item.str("collectionType").ifBlank { "Album" },
                        year = if (date.length >= 4) date.take(4) else "",
                        coverUrl = art.ifBlank { null },
                        source = "itunes",
                    )
                }.orEmpty().sortedWith(compareBy({ it.year.ifBlank { "9999" } }, { it.title.lowercase() }))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchAlbumTracks(artistName: String, release: AlbumRelease): List<TrackInfo> = withContext(Dispatchers.IO) {
        if (release.source == "itunes") {
            return@withContext fetchAlbumTracksItunes(artistName, release)
        }
        try {
            val data = mbGet(
                "https://musicbrainz.org/ws/2/release?release-group=${release.id}&inc=recordings&fmt=json&limit=10"
            )
            val candidates = data.arr("releases")?.mapNotNull { it as? JsonObject }.orEmpty()
            if (candidates.isEmpty()) return@withContext emptyList()
            val best = candidates.maxByOrNull { rel ->
                rel.arr("media")?.sumOf { m -> (m as? JsonObject)?.arr("tracks")?.size ?: 0 } ?: 0
            } ?: return@withContext emptyList()
            val tracks = mutableListOf<TrackInfo>()
            best.arr("media")?.forEach { m ->
                (m as? JsonObject)?.arr("tracks")?.forEach { trEl ->
                    val tr = trEl as? JsonObject ?: return@forEach
                    val title = tr.str("title").ifBlank { tr.obj("recording")?.str("title").orEmpty() }
                    if (title.isBlank()) return@forEach
                    val len = tr["length"]?.jsonPrimitive?.longOrNull
                        ?: tr.obj("recording")?.get("length")?.jsonPrimitive?.longOrNull
                    tracks += TrackInfo(
                        title = title,
                        artist = artistName,
                        album = release.title,
                        durationMs = len,
                        coverUrl = release.coverUrl,
                        trackNumber = tracks.size + 1,
                    )
                }
            }
            tracks
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchAlbumTracksItunes(artistName: String, release: AlbumRelease): List<TrackInfo> {
        val req = Request.Builder()
            .url("https://itunes.apple.com/lookup?id=${release.id}&entity=song&limit=200")
            .get()
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val tracks = mutableListOf<TrackInfo>()
                obj.arr("results")?.forEach { el ->
                    val item = el as? JsonObject ?: return@forEach
                    if (item.str("wrapperType") != "track") return@forEach
                    val title = item.str("trackName")
                    if (title.isBlank()) return@forEach
                    tracks += TrackInfo(
                        title = title,
                        artist = item.str("artistName").ifBlank { artistName },
                        album = release.title,
                        durationMs = item["trackTimeMillis"]?.jsonPrimitive?.longOrNull,
                        coverUrl = release.coverUrl,
                        trackNumber = item["trackNumber"]?.jsonPrimitive?.intOrNull ?: (tracks.size + 1),
                    )
                }
                tracks
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String =
        this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
}
