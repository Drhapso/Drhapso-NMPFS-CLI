package com.drhapso.nmpfs.data

import kotlinx.serialization.Serializable

object FormatDefaults {
    val audioFormats = listOf("mp3", "m4a", "flac", "opus", "wav", "aac", "ogg")
    val ytDlpAudioFormats = setOf("best", "aac", "alac", "flac", "m4a", "mp3", "opus", "vorbis", "wav")
    val audioFormatAliases = mapOf("ogg" to "vorbis")
    val videoFormats = listOf("mp4", "mkv", "webm", "mov", "avi")
    val ytDlpVideoFormats = setOf("avi", "flv", "mkv", "mov", "mp4", "webm")
    val videoQualities = listOf("best", "2160", "1440", "1080", "720", "480", "360")
    private val audioQualityRegex = Regex("""^(?:10|[0-9]|\d+[kKmM])$""")
    private val invalidFilenameRegex = Regex("""[<>:"/\\|?*\u0000-\u001f]""")

    fun resolveYtDlpAudioFormat(fmt: String): String {
        val cleaned = fmt.trim().lowercase()
        return audioFormatAliases[cleaned] ?: cleaned
    }

    fun isValidAudioFormat(fmt: String): Boolean =
        resolveYtDlpAudioFormat(fmt) in ytDlpAudioFormats

    fun isValidVideoFormat(fmt: String): Boolean =
        fmt.trim().lowercase() in ytDlpVideoFormats

    fun isValidAudioQuality(quality: String): Boolean {
        val cleaned = quality.trim()
        return cleaned.isNotEmpty() && audioQualityRegex.matches(cleaned)
    }

    fun sanitizeName(name: String, fallback: String = "audio_track", maxLen: Int = 120): String {
        val cleaned = invalidFilenameRegex.replace(name.trim(), "_").trim(' ', '.')
        return cleaned.take(maxLen).ifEmpty { fallback }
    }
}

private val systemicErrorPatterns = listOf(
    "sign in to confirm you",
    "not a bot",
    "could not copy",
    "failed to decrypt with dpapi",
    "http error 429",
    "too many requests",
    "requested format is not available",
    "signature solving failed",
    "n challenge solving failed",
    "no such option",
    "invalid audio format",
    "invalid merge output format",
    "cookies are no longer valid",
    "please sign in",
    "unable to resolve host",
    "failed to connect",
    "network is unreachable",
)

fun isSystemicError(error: String?): Boolean {
    if (error.isNullOrBlank()) return false
    val lower = error.lowercase()
    return systemicErrorPatterns.any { it in lower }
}

@Serializable
enum class MediaMode(val label: String) {
    AUDIO("Audio"),
    VIDEO("Video"),
    BOTH("Ambos"),
}

@Serializable
enum class TrackStatus(val label: String) {
    PENDING("Pendiente"),
    DOWNLOADING("Descargando"),
    COMPLETED("OK"),
    PARTIAL("Parcial"),
    SKIPPED("Omitida"),
    FAILED("Error"),
}

@Serializable
data class TrackInfo(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long? = null,
    val coverUrl: String? = null,
    val directUrl: String? = null,
    val trackNumber: Int? = null,
    val trackId: String? = null,
    val artistIds: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
) {
    val displayName: String
        get() = if (artist.isNotBlank()) "$artist - $title" else title

    val searchQuery: String
        get() = when {
            !directUrl.isNullOrBlank() -> directUrl
            artist.isNotBlank() -> "ytsearch1:$artist - $title audio"
            else -> "ytsearch1:$title"
        }

    val stableKey: String
        get() = when {
            !trackId.isNullOrBlank() -> "id:$trackId"
            else -> "name:${artist.trim().lowercase()}::${title.trim().lowercase()}"
        }
}

data class ResolveResult(
    val tracks: List<TrackInfo>,
    val source: String = "direct",
    val warning: String? = null,
)

data class JobTrackEntry(
    val id: Long = 0,
    val jobId: String,
    val track: TrackInfo,
    val status: TrackStatus = TrackStatus.PENDING,
    val progress: Float = 0f,
    val statusText: String = "",
    val outputPath: String = "",
    val error: String = "",
)

data class AppSettings(
    val mediaMode: MediaMode = MediaMode.AUDIO,
    val audioFormat: String = "mp3",
    val audioQuality: String = "0",
    val videoFormat: String = "mp4",
    val videoQuality: String = "best",
    val organizeByArtistAlbum: Boolean = true,
    val embedMetadata: Boolean = true,
    val embedCover: Boolean = true,
    val skipExisting: Boolean = true,
    val concurrentDownloads: Int = 1,
    val sleepSeconds: Float = 0f,
    val timeoutSeconds: Int = 300,
    val circuitBreakerThreshold: Int = 5,
    val useCookiesFile: Boolean = false,
    val spotifyClientId: String = "",
    val spotifyClientSecret: String = "",
    val spotifyRefreshToken: String = "",
    val autoCheckUpdates: Boolean = true,
    val updateManifestUrl: String = "",
    val lastUpdateCheckMs: Long = 0L,
) {
    val targetExtensions: Set<String>
        get() = when (mediaMode) {
            MediaMode.AUDIO -> setOf(audioFormat.lowercase())
            MediaMode.VIDEO -> setOf(videoFormat.lowercase())
            MediaMode.BOTH -> setOf(audioFormat.lowercase(), videoFormat.lowercase())
        }
}

data class DownloadOutcome(
    val success: Boolean,
    val savedPaths: List<String> = emptyList(),
    val error: String? = null,
)

data class DoctorReport(
    val ytDlpReady: Boolean = false,
    val ytDlpVersion: String = "Desconocida",
    val ffmpegReady: Boolean = false,
    val quickJsAvailable: Boolean = false,
    val cookiesFileExists: Boolean = false,
    val spotifyMode: String = "Embed público (máx. 100)",
    val freeStorageGb: Double = 0.0,
    val androidVersion: String = "",
    val abi: String = "",
)

data class DownloadQueueState(
    val isRunning: Boolean = false,
    val jobId: String = "",
    val sourceLabel: String = "",
    val entries: List<JobTrackEntry> = emptyList(),
    val completedCount: Int = 0,
    val partialCount: Int = 0,
    val failedCount: Int = 0,
    val skippedCount: Int = 0,
    val pendingCount: Int = 0,
    val activeTrackLabel: String = "",
    val activeTrackProgress: Float = 0f,
    val circuitBreakerMessage: String? = null,
) {
    val totalCount: Int get() = entries.size
    val finishedCount: Int get() = completedCount + partialCount + failedCount + skippedCount
    val overallProgress: Float
        get() = if (totalCount == 0) 0f else finishedCount.toFloat() / totalCount.toFloat()
}
