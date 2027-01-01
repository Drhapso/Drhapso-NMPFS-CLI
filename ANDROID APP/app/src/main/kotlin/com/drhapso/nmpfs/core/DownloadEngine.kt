package com.drhapso.nmpfs.core

import android.content.Context
import android.os.Build
import android.os.StatFs
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.DoctorReport
import com.drhapso.nmpfs.data.DownloadOutcome
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.data.MediaMode
import com.drhapso.nmpfs.data.TrackInfo
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DownloadEngine(
    private val context: Context,
    private val publisher: MediaStorePublisher,
) {
    @Volatile
    var isYtDlpReady: Boolean = false
        private set

    @Volatile
    var isFfmpegReady: Boolean = false
        private set

    val cookiesFile: File
        get() = File(context.filesDir, "cookies.txt")

    fun initialize(): Result<Unit> = runCatching {
        if (!isYtDlpReady) {
            YoutubeDL.getInstance().init(context)
            isYtDlpReady = true
        }
        if (!isFfmpegReady) {
            FFmpeg.getInstance().init(context)
            isFfmpegReady = true
        }
    }

    suspend fun getYtDlpVersion(): String = withContext(Dispatchers.IO) {
        if (!isYtDlpReady) return@withContext "Iniciando..."
        try {
            val ver = YoutubeDL.getInstance().version(context)?.trim()
            if (!ver.isNullOrEmpty()) return@withContext ver
            val name = YoutubeDL.getInstance().versionName(context)?.trim()
            if (!name.isNullOrEmpty()) return@withContext name
            "Desconocida"
        } catch (_: Exception) {
            "Desconocida"
        }
    }

    suspend fun updateYoutubeDL(channel: YoutubeDL.UpdateChannel = YoutubeDL.UpdateChannel.NIGHTLY): String =
        withContext(Dispatchers.IO) {
            initialize().getOrThrow()
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, channel)
            status?.name ?: "OK"
        }

    fun hasQuickJsBinary(): Boolean {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        return nativeDir.listFiles()?.any { it.name.contains("qjs", ignoreCase = true) } == true
    }

    suspend fun buildDoctorReport(settings: AppSettings): DoctorReport = withContext(Dispatchers.IO) {
        val stat = StatFs(context.filesDir.absolutePath)
        val freeGb = stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        val spMode = when {
            settings.spotifyRefreshToken.isNotBlank() && settings.spotifyClientId.isNotBlank() ->
                "OAuth Usuario (Ilimitado)"
            settings.spotifyClientId.isNotBlank() && settings.spotifyClientSecret.isNotBlank() ->
                "API App (Client Credentials)"
            else -> "Embed público (máx. 100)"
        }
        DoctorReport(
            ytDlpReady = isYtDlpReady,
            ytDlpVersion = getYtDlpVersion(),
            ffmpegReady = isFfmpegReady,
            quickJsAvailable = hasQuickJsBinary(),
            cookiesFileExists = cookiesFile.isFile && cookiesFile.length() > 0L,
            spotifyMode = spMode,
            freeStorageGb = freeGb,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "desconocida",
        )
    }

    fun cancelProcess(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {
        }
    }

    suspend fun downloadTrack(
        track: TrackInfo,
        settings: AppSettings,
        processId: String,
        onProgress: (Float, String) -> Unit,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val initRes = initialize()
        if (initRes.isFailure) {
            return@withContext DownloadOutcome(
                success = false,
                error = "No se pudo inicializar yt-dlp/ffmpeg: ${initRes.exceptionOrNull()?.message}",
            )
        }

        val workDir = File(context.cacheDir, "nmpfs_dl_${UUID.randomUUID()}").apply { mkdirs() }
        val publishedPaths = mutableListOf<String>()
        try {
            val isolatedCookies = if (settings.useCookiesFile && cookiesFile.isFile && cookiesFile.length() > 0L) {
                File(workDir, "cookies.txt").also { cookiesFile.copyTo(it, overwrite = true) }
            } else null

            if (settings.mediaMode == MediaMode.AUDIO || settings.mediaMode == MediaMode.BOTH) {
                val audioRes = runSingle(
                    track = track,
                    settings = settings,
                    workDir = workDir,
                    isVideo = false,
                    isolatedCookies = isolatedCookies,
                    processId = "${processId}_audio",
                    onProgress = onProgress,
                )
                if (!audioRes.success) {
                    return@withContext audioRes
                }
                publishedPaths += audioRes.savedPaths
            }

            if (settings.mediaMode == MediaMode.VIDEO || settings.mediaMode == MediaMode.BOTH) {
                val videoRes = runSingle(
                    track = track,
                    settings = settings,
                    workDir = workDir,
                    isVideo = true,
                    isolatedCookies = isolatedCookies,
                    processId = "${processId}_video",
                    onProgress = onProgress,
                )
                if (!videoRes.success) {
                    return@withContext DownloadOutcome(
                        success = false,
                        savedPaths = publishedPaths,
                        error = videoRes.error,
                    )
                }
                publishedPaths += videoRes.savedPaths
            }

            onProgress(100f, "Completado")
            DownloadOutcome(success = true, savedPaths = publishedPaths)
        } catch (exc: Exception) {
            DownloadOutcome(
                success = false,
                savedPaths = publishedPaths,
                error = enrichErrorMessage(exc.message ?: exc.javaClass.simpleName),
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun runSingle(
        track: TrackInfo,
        settings: AppSettings,
        workDir: File,
        isVideo: Boolean,
        isolatedCookies: File?,
        processId: String,
        onProgress: (Float, String) -> Unit,
    ): DownloadOutcome {
        val request = YoutubeDLRequest(track.searchQuery)
        request.addOption("--newline")
        request.addOption("--no-update")
        request.addOption("--ignore-config")
        request.addOption("--force-ipv4")
        request.addOption("--retries", "3")
        request.addOption("--fragment-retries", "5")
        request.addOption("--retry-sleep", "1")
        request.addOption("--concurrent-fragments", "4")
        request.addOption("--no-abort-on-unavailable-fragments")
        request.addOption("--remote-components", "ejs:github")
        request.addOption("--trim-filenames", "140")
        request.addOption("--socket-timeout", settings.timeoutSeconds.coerceIn(30, 300).toString())

        if (isolatedCookies != null) {
            request.addOption("--cookies", isolatedCookies.absolutePath)
        }

        val subDir = File(workDir, if (isVideo) "video" else "audio").apply { mkdirs() }
        val filePattern = if (!track.directUrl.isNullOrBlank() && (track.artist.isBlank() || track.title.startsWith("http"))) {
            "%(title)s.%(ext)s"
        } else {
            "${FormatDefaults.sanitizeName(track.displayName)}.%(ext)s"
        }
        request.addOption("-o", File(subDir, filePattern).absolutePath)

        if (!isVideo) {
            val ytAudioFmt = FormatDefaults.resolveYtDlpAudioFormat(settings.audioFormat)
            request.addOption("--extract-audio")
            request.addOption("--audio-format", ytAudioFmt)
            request.addOption("--audio-quality", settings.audioQuality)
            request.addOption("--format", "bestaudio[ext=m4a]/bestaudio/best")
            if (settings.embedMetadata && settings.audioFormat.lowercase() !in setOf("wav", "aac")) {
                request.addOption("--embed-metadata")
            }
            if (settings.embedCover && settings.audioFormat.lowercase() !in setOf("wav", "aac")) {
                request.addOption("--embed-thumbnail")
            }
        } else {
            val vfmt = settings.videoFormat.lowercase()
            val vqual = settings.videoQuality.lowercase()
            val fmtSel = if (vqual != "best" && vqual.all { it.isDigit() }) {
                if (vfmt == "mp4" || vfmt == "mov") {
                    "bestvideo[height<=$vqual][vcodec^=avc1]+bestaudio[acodec^=mp4a]/" +
                        "bestvideo[height<=$vqual]+bestaudio/best[height<=$vqual]/best"
                } else {
                    "bestvideo[height<=$vqual]+bestaudio/best[height<=$vqual]/best"
                }
            } else {
                if (vfmt == "mp4" || vfmt == "mov") {
                    "bestvideo[vcodec^=avc1]+bestaudio[acodec^=mp4a]/bestvideo+bestaudio/best"
                } else {
                    "bestvideo+bestaudio/best"
                }
            }
            request.addOption("--format", fmtSel)
            request.addOption("--merge-output-format", vfmt)
        }

        val label = if (isVideo) "Descargando video..." else "Descargando audio..."
        YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
            val cleanProgress = progress.coerceIn(0f, 100f)
            val status = when {
                line.contains("[ExtractAudio]") -> "Convirtiendo a ${settings.audioFormat.uppercase()}..."
                line.contains("[Merger]") -> "Uniendo ${settings.videoFormat.uppercase()}..."
                line.contains("[EmbedThumbnail]") || line.contains("[Metadata]") -> "Incrustando metadatos..."
                else -> label
            }
            onProgress(cleanProgress, status)
        }

        val ignoredExts = setOf("txt", "part", "ytdl", "jpg", "jpeg", "png", "webp", "temp")
        val produced = subDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase() !in ignoredExts }
            ?.maxByOrNull { it.lastModified() }
            ?: return DownloadOutcome(success = false, error = "yt-dlp no generó archivo de salida.")

        onProgress(99f, "Guardando en biblioteca...")
        val savedPath = publisher.publish(produced, track, settings.organizeByArtistAlbum, isVideo)
        return DownloadOutcome(success = true, savedPaths = listOf(savedPath))
    }

    private fun enrichErrorMessage(raw: String): String {
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val errorLine = lines.lastOrNull {
            it.startsWith("ERROR:") || it.startsWith("error:", ignoreCase = true) || ": error:" in it.lowercase()
        }
        val primary = errorLine ?: lines.lastOrNull() ?: raw
        val lower = primary.lowercase()
        return when {
            "sign in to confirm you" in lower || "not a bot" in lower ->
                "$primary (Inicia sesión en Cookies / WebView desde Ajustes)"
            "requested format is not available" in lower ->
                "$primary (Actualiza yt-dlp desde Diagnóstico en Ajustes)"
            else -> primary
        }
    }
}
