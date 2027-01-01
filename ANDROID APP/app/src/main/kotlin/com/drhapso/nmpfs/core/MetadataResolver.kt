package com.drhapso.nmpfs.core

import com.drhapso.nmpfs.data.ResolveResult
import com.drhapso.nmpfs.data.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

class MetadataResolver(
    private val ytMusicClient: YtMusicClient = YtMusicClient(),
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val SPOTIFY_REDIRECT_URI = "nmpfs://callback"
        private val SPOTIFY_URL_RE = Regex(
            """https?://open\.spotify\.com/(?:[^/]+/)*(track|album|playlist|episode|show|artist)/([a-zA-Z0-9]+)"""
        )
        private val SPOTIFY_URI_RE = Regex("""spotify:(track|album|playlist|episode|show|artist):([a-zA-Z0-9]+)""")
        private val NEXT_DATA_RE = Regex(
            """<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun parseSpotifyTarget(input: String): Pair<String, String>? {
            val cleaned = input.trim()
            val match = SPOTIFY_URL_RE.find(cleaned) ?: SPOTIFY_URI_RE.find(cleaned) ?: return null
            return match.groupValues[1].lowercase() to match.groupValues[2]
        }

        fun buildPkceAuth(clientId: String, redirectUri: String = SPOTIFY_REDIRECT_URI): Pair<String, String> {
            val randomBytes = ByteArray(64)
            SecureRandom().nextBytes(randomBytes)
            val encoder = Base64.getUrlEncoder().withoutPadding()
            val verifier = encoder.encodeToString(randomBytes)
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            val challenge = encoder.encodeToString(digest)
            val params = mapOf(
                "client_id" to clientId.trim(),
                "response_type" to "code",
                "redirect_uri" to redirectUri,
                "code_challenge_method" to "S256",
                "code_challenge" to challenge,
                "scope" to "playlist-read-private playlist-read-collaborative",
            ).entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            return "https://accounts.spotify.com/authorize?$params" to verifier
        }
    }

    suspend fun exchangePkceCode(
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String = SPOTIFY_REDIRECT_URI,
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", redirectUri)
            .add("client_id", clientId.trim())
            .add("code_verifier", codeVerifier)
            .build()
        val req = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .header("User-Agent", DEFAULT_UA)
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Spotify OAuth error HTTP ${resp.code}: $text")
            }
            val obj = json.parseToJsonElement(text).jsonObject
            obj["refresh_token"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalStateException("Spotify no devolvió refresh_token.")
        }
    }

    suspend fun resolve(
        rawInput: String,
        clientId: String = "",
        clientSecret: String = "",
        refreshToken: String = "",
        onRefreshTokenRotated: (suspend (String) -> Unit)? = null,
        onStatus: ((String) -> Unit)? = null,
    ): ResolveResult = withContext(Dispatchers.IO) {
        val text = rawInput.trim()
        if (text.isEmpty()) return@withContext ResolveResult(emptyList(), "empty")

        val sp = parseSpotifyTarget(text)
        if (sp != null) {
            val (kind, spId) = sp
            var warning: String? = null
            if (clientId.isNotBlank() && (clientSecret.isNotBlank() || refreshToken.isNotBlank())) {
                try {
                    val tracks = resolveSpotifyApi(
                        kind, spId,
                        clientId.trim(), clientSecret.trim(), refreshToken.trim(),
                        onRefreshTokenRotated, onStatus,
                    )
                    if (tracks.isNotEmpty()) {
                        return@withContext ResolveResult(tracks, "spotify_api")
                    }
                    warning = "Spotify API devolvió 0 pistas para este enlace."
                } catch (exc: Exception) {
                    warning = "Spotify API no disponible (${exc.message}). Usando embed público (máx. 100 pistas)."
                }
            } else {
                warning = "Sin credenciales Spotify API configuradas: usando embed público (máx. 100 pistas)."
            }
            val publicTracks = resolveSpotifyPublic(kind, spId)
            return@withContext ResolveResult(publicTracks, "spotify_embed", warning)
        }

        val ytmAlbumId = YtMusicClient.parseYtMusicAlbumBrowseId(text)
        if (ytmAlbumId != null) {
            onStatus?.invoke("Resolviendo álbum oficial en YT Music...")
            val albumTracks = ytMusicClient.fetchAlbumTracks(ytmAlbumId)
            if (albumTracks.isNotEmpty()) {
                return@withContext ResolveResult(albumTracks, "ytmusic_album")
            }
        }

        if (text.startsWith("http://") || text.startsWith("https://")) {
            return@withContext ResolveResult(
                listOf(TrackInfo(title = text, directUrl = text)),
                "direct",
            )
        }

        ResolveResult(listOf(TrackInfo(title = text)), "search")
    }

    private suspend fun getAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        onRefreshTokenRotated: (suspend (String) -> Unit)?,
    ): String {
        val form = FormBody.Builder()
        if (refreshToken.isNotBlank()) {
            form.add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", clientId)
            if (clientSecret.isNotBlank()) form.add("client_secret", clientSecret)
        } else {
            form.add("grant_type", "client_credentials")
                .add("client_id", clientId)
                .add("client_secret", clientSecret)
        }
        val req = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .header("User-Agent", DEFAULT_UA)
            .post(form.build())
            .build()
        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} al autenticar con Spotify")
            }
            val obj = json.parseToJsonElement(bodyStr).jsonObject
            val newRt = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
            if (!newRt.isNullOrBlank() && newRt != refreshToken && onRefreshTokenRotated != null) {
                onRefreshTokenRotated(newRt)
            }
            return obj["access_token"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalStateException("Spotify no devolvió access_token")
        }
    }

    private suspend fun apiGet(url: String, token: String): JsonObject {
        repeat(4) { attempt ->
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", DEFAULT_UA)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 429 && attempt < 3) {
                    val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 2L
                    delay(retryAfter.coerceIn(1L, 15L) * 1000L)
                } else {
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    return json.parseToJsonElement(text).jsonObject
                }
            }
        }
        throw IllegalStateException("HTTP 429 persistente en Spotify API")
    }

    private suspend fun resolveSpotifyApi(
        kind: String,
        spId: String,
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        onRefreshTokenRotated: (suspend (String) -> Unit)?,
        onStatus: ((String) -> Unit)?,
    ): List<TrackInfo> {
        onStatus?.invoke("Autenticando con Spotify API...")
        val token = getAccessToken(clientId, clientSecret, refreshToken, onRefreshTokenRotated)
        return when (kind) {
            "track" -> listOf(trackFromApi(apiGet("https://api.spotify.com/v1/tracks/$spId", token)))
            "album" -> {
                val data = apiGet("https://api.spotify.com/v1/albums/$spId", token)
                val albumName = data.str("name")
                val cover = firstImage(data["images"])
                val tracks = mutableListOf<TrackInfo>()
                var page: JsonObject? = data.obj("tracks") ?: data.obj("items")
                while (page != null) {
                    page.arr("items")?.forEach { el ->
                        val item = el as? JsonObject ?: return@forEach
                        tracks += trackFromApi(item, albumName, cover, tracks.size + 1)
                    }
                    val nextUrl = page.strOrNull("next")
                    page = if (nextUrl != null) apiGet(nextUrl, token) else null
                }
                tracks
            }
            "playlist" -> {
                val data = apiGet("https://api.spotify.com/v1/playlists/$spId", token)
                val plName = data.str("name")
                var page: JsonObject? = data.obj("items") ?: data.obj("tracks")
                if (page == null || page.arr("items").isNullOrEmpty()) {
                    for (suffix in listOf("items?limit=100", "tracks?limit=100")) {
                        try {
                            val candidate = apiGet("https://api.spotify.com/v1/playlists/$spId/$suffix", token)
                            if (!candidate.arr("items").isNullOrEmpty()) {
                                page = candidate
                                break
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
                val tracks = mutableListOf<TrackInfo>()
                val total = page?.get("total")?.jsonPrimitive?.intOrNull
                var pageNum = 1
                while (page != null) {
                    page.arr("items")?.forEach { el ->
                        val entry = el as? JsonObject ?: return@forEach
                        val item = entry.obj("track") ?: entry.obj("item") ?: entry.takeIf { it.str("name").isNotBlank() }
                        if (item != null && item.str("name").isNotBlank()) {
                            val alb = item.obj("album")?.str("name").takeUnless { it.isNullOrBlank() } ?: plName
                            tracks += trackFromApi(item, alb, null, tracks.size + 1)
                        }
                    }
                    onStatus?.invoke(
                        "Cargando playlist (página $pageNum: ${tracks.size}${if (total != null) "/$total" else ""})..."
                    )
                    val nextUrl = page.strOrNull("next")
                    pageNum++
                    page = if (nextUrl != null) apiGet(nextUrl, token) else null
                }
                tracks
            }
            "artist" -> {
                val data = apiGet("https://api.spotify.com/v1/artists/$spId/top-tracks?market=US", token)
                data.arr("tracks")?.mapNotNull { (it as? JsonObject)?.let(::trackFromApi) } ?: emptyList()
            }
            "episode" -> {
                val ep = apiGet("https://api.spotify.com/v1/episodes/$spId", token)
                listOf(
                    TrackInfo(
                        title = ep.str("name").ifBlank { spId },
                        artist = ep.obj("show")?.str("publisher").orEmpty(),
                        album = ep.obj("show")?.str("name").orEmpty(),
                        durationMs = ep["duration_ms"]?.jsonPrimitive?.longOrNull,
                        coverUrl = firstImage(ep["images"]),
                        trackId = ep.strOrNull("id"),
                    )
                )
            }
            "show" -> {
                val episodes = mutableListOf<TrackInfo>()
                var nextUrl: String? = "https://api.spotify.com/v1/shows/$spId/episodes?limit=50"
                while (nextUrl != null) {
                    val data = apiGet(nextUrl, token)
                    data.arr("items")?.forEach { el ->
                        val ep = el as? JsonObject ?: return@forEach
                        val name = ep.str("name")
                        if (name.isNotBlank()) {
                            episodes += TrackInfo(
                                title = name,
                                durationMs = ep["duration_ms"]?.jsonPrimitive?.longOrNull,
                                coverUrl = firstImage(ep["images"]),
                                trackId = ep.strOrNull("id"),
                            )
                        }
                    }
                    onStatus?.invoke("Cargando episodios (${episodes.size})...")
                    nextUrl = data.strOrNull("next")
                }
                episodes
            }
            else -> emptyList()
        }
    }

    private fun resolveSpotifyPublic(kind: String, spId: String): List<TrackInfo> {
        val embedReq = Request.Builder()
            .url("https://open.spotify.com/embed/$kind/$spId")
            .header("User-Agent", DEFAULT_UA)
            .get()
            .build()
        client.newCall(embedReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val html = resp.body?.string().orEmpty()
                val match = NEXT_DATA_RE.find(html)
                if (match != null) {
                    try {
                        val payload = json.parseToJsonElement(match.groupValues[1]).jsonObject
                        val entity = payload.obj("props")
                            ?.obj("pageProps")
                            ?.obj("state")
                            ?.obj("data")
                            ?.obj("entity")
                        val tracks = entity?.let(::parseEmbedEntity).orEmpty()
                        if (tracks.isNotEmpty()) return tracks
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val oembedUrl = "https://open.spotify.com/oembed?url=" +
            URLEncoder.encode("https://open.spotify.com/$kind/$spId", "UTF-8")
        val oembedReq = Request.Builder().url(oembedUrl).header("User-Agent", DEFAULT_UA).get().build()
        client.newCall(oembedReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val data = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val title = data.str("title").trim()
                if (title.isNotBlank()) {
                    return listOf(TrackInfo(title = title, coverUrl = data.strOrNull("thumbnail_url")))
                }
            }
        }
        throw IllegalStateException("No se pudieron obtener metadatos de Spotify para $kind/$spId.")
    }

    private fun parseEmbedEntity(entity: JsonObject): List<TrackInfo> {
        val type = entity.str("type")
        val cover = firstImage(entity.obj("coverArt")?.get("sources"))
            ?: firstImage(entity.obj("visualIdentity")?.get("image"))
        if (type == "track" || type == "episode") {
            val artists = entity.arr("artists")
                ?.mapNotNull { (it as? JsonObject)?.strOrNull("name") }
                ?.joinToString(", ")
                ?.takeIf { it.isNotBlank() }
                ?: entity.str("subtitle")
            val title = entity.str("name").ifBlank { entity.str("title") }
            return if (title.isNotBlank()) {
                listOf(
                    TrackInfo(
                        title = title,
                        artist = artists,
                        durationMs = entity["duration"]?.jsonPrimitive?.longOrNull,
                        coverUrl = cover,
                    )
                )
            } else emptyList()
        }
        val albumName = entity.str("name").ifBlank { entity.str("title") }
        val result = mutableListOf<TrackInfo>()
        entity.arr("trackList")?.forEachIndexed { idx, el ->
            val item = el as? JsonObject ?: return@forEachIndexed
            val title = item.str("title").ifBlank { item.str("name") }
            if (title.isNotBlank()) {
                result += TrackInfo(
                    title = title,
                    artist = item.str("subtitle"),
                    album = albumName,
                    durationMs = item["duration"]?.jsonPrimitive?.longOrNull,
                    coverUrl = cover,
                    trackNumber = idx + 1,
                )
            }
        }
        return result
    }

    private fun trackFromApi(
        item: JsonObject,
        albumOverride: String? = null,
        coverOverride: String? = null,
        idxOverride: Int? = null,
    ): TrackInfo {
        val artists = item.arr("artists")
            ?.mapNotNull { (it as? JsonObject)?.strOrNull("name") }
            ?.joinToString(", ")
            .orEmpty()
        val artistIds = item.arr("artists")
            ?.mapNotNull { (it as? JsonObject)?.strOrNull("id") }
            .orEmpty()
        val albumObj = item.obj("album")
        return TrackInfo(
            title = item.str("name"),
            artist = artists,
            album = albumOverride ?: albumObj?.str("name").orEmpty(),
            durationMs = item["duration_ms"]?.jsonPrimitive?.longOrNull,
            coverUrl = coverOverride ?: firstImage(albumObj?.get("images")),
            trackNumber = idxOverride ?: item["track_number"]?.jsonPrimitive?.intOrNull,
            trackId = item.strOrNull("id"),
            artistIds = artistIds,
        )
    }

    suspend fun enrichGenres(
        tracks: List<TrackInfo>,
        clientId: String = "",
        clientSecret: String = "",
        refreshToken: String = "",
        onStatus: ((String) -> Unit)? = null,
    ): List<TrackInfo> = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext tracks
        val artistGenresById = mutableMapOf<String, List<String>>()
        val uniqueIds = tracks.flatMap { it.artistIds }.filter { it.isNotBlank() }.distinct()

        if (uniqueIds.isNotEmpty() && clientId.isNotBlank() && (clientSecret.isNotBlank() || refreshToken.isNotBlank())) {
            try {
                val token = getAccessToken(clientId.trim(), clientSecret.trim(), refreshToken.trim(), null)
                uniqueIds.chunked(50).forEachIndexed { batchIdx, chunk ->
                    onStatus?.invoke("Consultando géneros en Spotify (${minOf((batchIdx + 1) * 50, uniqueIds.size)}/${uniqueIds.size})...")
                    val data = apiGet("https://api.spotify.com/v1/artists?ids=${chunk.joinToString(",")}", token)
                    data.arr("artists")?.forEach { el ->
                        val art = el as? JsonObject ?: return@forEach
                        val id = art.strOrNull("id") ?: return@forEach
                        val genres = art.arr("genres")?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                            ?.filter { it.isNotEmpty() }.orEmpty()
                        if (genres.isNotEmpty()) artistGenresById[id] = genres
                    }
                }
            } catch (_: Exception) {
            }
        }

        val withSpotifyGenres = tracks.map { t ->
            if (t.artistIds.isEmpty()) t
            else {
                val g = t.artistIds.flatMap { artistGenresById[it].orEmpty() }.distinct()
                if (g.isNotEmpty()) t.copy(genres = g) else t
            }
        }

        val missingArtists = withSpotifyGenres
            .filter { it.genres.isEmpty() && it.artist.isNotBlank() }
            .map { it.artist.substringBefore(",").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)

        val itunesGenres = mutableMapOf<String, List<String>>()
        missingArtists.forEachIndexed { idx, name ->
            onStatus?.invoke("Consultando géneros (${idx + 1}/${missingArtists.size})...")
            val encoded = URLEncoder.encode(name, "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&entity=musicArtist&limit=1")
                .header("User-Agent", DEFAULT_UA)
                .get()
                .build()
            repeat(2) { attempt ->
                try {
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 429 && attempt == 0) {
                            delay(1200)
                        } else if (resp.isSuccessful) {
                            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                            val first = obj.arr("results")?.firstOrNull() as? JsonObject
                            val g = first?.strOrNull("primaryGenreName")?.trim()
                            if (!g.isNullOrEmpty()) itunesGenres[name.lowercase()] = listOf(g)
                            return@repeat
                        } else {
                            return@repeat
                        }
                    }
                } catch (_: Exception) {
                    return@repeat
                }
            }
        }

        withSpotifyGenres.map { t ->
            if (t.genres.isNotEmpty() || t.artist.isBlank()) t
            else {
                val primary = t.artist.substringBefore(",").trim().lowercase()
                itunesGenres[primary]?.let { t.copy(genres = it) } ?: t
            }
        }
    }

    private fun firstImage(el: JsonElement?): String? {
        val arr = el as? JsonArray ?: return null
        val first = arr.firstOrNull() as? JsonObject ?: return null
        return first.strOrNull("url")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String = strOrNull(key).orEmpty()
    private fun JsonObject.strOrNull(key: String): String? =
        this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.contentOrNull
}
