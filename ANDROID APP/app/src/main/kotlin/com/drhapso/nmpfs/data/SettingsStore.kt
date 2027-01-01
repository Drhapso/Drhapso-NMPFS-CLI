package com.drhapso.nmpfs.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nmpfs_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val MEDIA_MODE = stringPreferencesKey("media_mode")
        val AUDIO_FORMAT = stringPreferencesKey("audio_format")
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val VIDEO_FORMAT = stringPreferencesKey("video_format")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val ORGANIZE = booleanPreferencesKey("organize_by_artist_album")
        val EMBED_METADATA = booleanPreferencesKey("embed_metadata")
        val EMBED_COVER = booleanPreferencesKey("embed_cover")
        val SKIP_EXISTING = booleanPreferencesKey("skip_existing")
        val CONCURRENT = intPreferencesKey("concurrent_downloads")
        val SLEEP_SEC = floatPreferencesKey("sleep_seconds")
        val TIMEOUT_SEC = intPreferencesKey("timeout_seconds")
        val CB_THRESHOLD = intPreferencesKey("circuit_breaker_threshold")
        val USE_COOKIES = booleanPreferencesKey("use_cookies_file")
        val SP_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val SP_CLIENT_SECRET = stringPreferencesKey("spotify_client_secret")
        val SP_REFRESH_TOKEN = stringPreferencesKey("spotify_refresh_token")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val UPDATE_MANIFEST_URL = stringPreferencesKey("update_manifest_url")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val modeRaw = prefs[Keys.MEDIA_MODE] ?: MediaMode.AUDIO.name
        val mode = MediaMode.entries.firstOrNull { it.name == modeRaw } ?: MediaMode.AUDIO
        val aFmt = prefs[Keys.AUDIO_FORMAT]?.takeIf { FormatDefaults.isValidAudioFormat(it) } ?: "mp3"
        val aQual = prefs[Keys.AUDIO_QUALITY]?.takeIf { FormatDefaults.isValidAudioQuality(it) } ?: "0"
        val vFmt = prefs[Keys.VIDEO_FORMAT]?.takeIf { FormatDefaults.isValidVideoFormat(it) } ?: "mp4"
        val vQual = prefs[Keys.VIDEO_QUALITY]?.takeIf { it.isNotBlank() } ?: "best"
        AppSettings(
            mediaMode = mode,
            audioFormat = aFmt,
            audioQuality = aQual,
            videoFormat = vFmt,
            videoQuality = vQual,
            organizeByArtistAlbum = prefs[Keys.ORGANIZE] ?: true,
            embedMetadata = prefs[Keys.EMBED_METADATA] ?: true,
            embedCover = prefs[Keys.EMBED_COVER] ?: true,
            skipExisting = prefs[Keys.SKIP_EXISTING] ?: true,
            concurrentDownloads = (prefs[Keys.CONCURRENT] ?: 1).coerceIn(1, 4),
            sleepSeconds = (prefs[Keys.SLEEP_SEC] ?: 0f).coerceIn(0f, 30f),
            timeoutSeconds = (prefs[Keys.TIMEOUT_SEC] ?: 300).coerceIn(30, 1800),
            circuitBreakerThreshold = (prefs[Keys.CB_THRESHOLD] ?: 5).coerceIn(0, 50),
            useCookiesFile = prefs[Keys.USE_COOKIES] ?: false,
            spotifyClientId = prefs[Keys.SP_CLIENT_ID] ?: "",
            spotifyClientSecret = prefs[Keys.SP_CLIENT_SECRET] ?: "",
            spotifyRefreshToken = prefs[Keys.SP_REFRESH_TOKEN] ?: "",
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            updateManifestUrl = prefs[Keys.UPDATE_MANIFEST_URL] ?: "",
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
        )
    }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = AppSettings(
                mediaMode = MediaMode.entries.firstOrNull { it.name == prefs[Keys.MEDIA_MODE] } ?: MediaMode.AUDIO,
                audioFormat = prefs[Keys.AUDIO_FORMAT] ?: "mp3",
                audioQuality = prefs[Keys.AUDIO_QUALITY] ?: "0",
                videoFormat = prefs[Keys.VIDEO_FORMAT] ?: "mp4",
                videoQuality = prefs[Keys.VIDEO_QUALITY] ?: "best",
                organizeByArtistAlbum = prefs[Keys.ORGANIZE] ?: true,
                embedMetadata = prefs[Keys.EMBED_METADATA] ?: true,
                embedCover = prefs[Keys.EMBED_COVER] ?: true,
                skipExisting = prefs[Keys.SKIP_EXISTING] ?: true,
                concurrentDownloads = prefs[Keys.CONCURRENT] ?: 1,
                sleepSeconds = prefs[Keys.SLEEP_SEC] ?: 0f,
                timeoutSeconds = prefs[Keys.TIMEOUT_SEC] ?: 300,
                circuitBreakerThreshold = prefs[Keys.CB_THRESHOLD] ?: 5,
                useCookiesFile = prefs[Keys.USE_COOKIES] ?: false,
                spotifyClientId = prefs[Keys.SP_CLIENT_ID] ?: "",
                spotifyClientSecret = prefs[Keys.SP_CLIENT_SECRET] ?: "",
                spotifyRefreshToken = prefs[Keys.SP_REFRESH_TOKEN] ?: "",
                autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
                updateManifestUrl = prefs[Keys.UPDATE_MANIFEST_URL] ?: "",
                lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
            )
            val updated = transform(current)
            prefs[Keys.MEDIA_MODE] = updated.mediaMode.name
            prefs[Keys.AUDIO_FORMAT] = updated.audioFormat.trim().lowercase()
            prefs[Keys.AUDIO_QUALITY] = updated.audioQuality.trim()
            prefs[Keys.VIDEO_FORMAT] = updated.videoFormat.trim().lowercase()
            prefs[Keys.VIDEO_QUALITY] = updated.videoQuality.trim().lowercase()
            prefs[Keys.ORGANIZE] = updated.organizeByArtistAlbum
            prefs[Keys.EMBED_METADATA] = updated.embedMetadata
            prefs[Keys.EMBED_COVER] = updated.embedCover
            prefs[Keys.SKIP_EXISTING] = updated.skipExisting
            prefs[Keys.CONCURRENT] = updated.concurrentDownloads.coerceIn(1, 4)
            prefs[Keys.SLEEP_SEC] = updated.sleepSeconds.coerceIn(0f, 30f)
            prefs[Keys.TIMEOUT_SEC] = updated.timeoutSeconds.coerceIn(30, 1800)
            prefs[Keys.CB_THRESHOLD] = updated.circuitBreakerThreshold.coerceIn(0, 50)
            prefs[Keys.USE_COOKIES] = updated.useCookiesFile
            prefs[Keys.SP_CLIENT_ID] = updated.spotifyClientId.trim()
            prefs[Keys.SP_CLIENT_SECRET] = updated.spotifyClientSecret.trim()
            prefs[Keys.SP_REFRESH_TOKEN] = updated.spotifyRefreshToken.trim()
            prefs[Keys.AUTO_CHECK_UPDATES] = updated.autoCheckUpdates
            prefs[Keys.UPDATE_MANIFEST_URL] = updated.updateManifestUrl.trim()
            prefs[Keys.LAST_UPDATE_CHECK_MS] = updated.lastUpdateCheckMs
        }
    }

    suspend fun saveSpotifyRefreshToken(token: String) {
        update { it.copy(spotifyRefreshToken = token) }
    }
}
