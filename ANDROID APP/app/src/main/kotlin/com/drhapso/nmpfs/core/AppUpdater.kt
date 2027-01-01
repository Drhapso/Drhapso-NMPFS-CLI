package com.drhapso.nmpfs.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateApkAsset(
    val url: String,
    val sha256: String = "",
)

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val changelog: String = "",
    val telegramUrl: String = "",
    val releasePageUrl: String = "",
    val selectedAbi: String = "",
    val apkUrl: String = "",
    val sha256: String = "",
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersionName: String) : UpdateUiState
    data class Available(val info: AppUpdateInfo) : UpdateUiState
    data class Downloading(
        val info: AppUpdateInfo,
        val progress: Float,
        val downloadedMb: Double,
        val totalMb: Double,
    ) : UpdateUiState
    data class ReadyToInstall(val info: AppUpdateInfo, val apkFile: File) : UpdateUiState
    data class Error(val message: String, val info: AppUpdateInfo? = null) : UpdateUiState
}

class AppUpdater(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://raw.githubusercontent.com/Drhapso/Drhapso-NMPFS-CLI/main/ANDROID%20APP/version.json"
        const val CHECK_COOLDOWN_MS = 12L * 3600L * 1000L

        private val json = Json { ignoreUnknownKeys = true }

        fun selectApkAsset(
            apks: Map<String, UpdateApkAsset>,
            supportedAbis: List<String>,
        ): Pair<String, UpdateApkAsset>? {
            for (abi in supportedAbis) {
                val asset = apks[abi]
                if (asset != null && asset.url.isNotBlank()) return abi to asset
            }
            val universal = apks["universal"]
            if (universal != null && universal.url.isNotBlank()) return "universal" to universal
            return apks.entries.firstOrNull { it.value.url.isNotBlank() }?.toPair()
        }

        fun parseManifest(
            rawJson: String,
            supportedAbis: List<String> = emptyList(),
        ): AppUpdateInfo? {
            return try {
                val root = json.parseToJsonElement(rawJson).jsonObject
                val versionCode = root["versionCode"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull
                    ?: return null
                val versionName = root.str("versionName").ifBlank { versionCode.toString() }
                val apksObj = root["apks"] as? JsonObject
                val apkMap = buildMap {
                    apksObj?.forEach { (abi, el) ->
                        val item = el as? JsonObject ?: return@forEach
                        val url = item.str("url")
                        if (url.isNotBlank()) {
                            put(abi, UpdateApkAsset(url = url, sha256 = item.str("sha256").lowercase()))
                        }
                    }
                }
                val chosen = selectApkAsset(apkMap, supportedAbis)
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    changelog = root.str("changelog"),
                    telegramUrl = root.str("telegramUrl"),
                    releasePageUrl = root.str("releasePageUrl"),
                    selectedAbi = chosen?.first.orEmpty(),
                    apkUrl = chosen?.second?.url.orEmpty(),
                    sha256 = chosen?.second?.sha256.orEmpty(),
                )
            } catch (_: Exception) {
                null
            }
        }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun JsonObject.str(key: String): String =
            this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    }

    suspend fun fetchLatestManifest(manifestUrl: String): AppUpdateInfo = withContext(Dispatchers.IO) {
        val url = manifestUrl.trim().ifBlank { DEFAULT_MANIFEST_URL }
        require(url.startsWith("https://")) { "La URL de actualizaciones debe usar HTTPS." }
        val req = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("No se pudo consultar actualizaciones (HTTP ${resp.code}).")
            }
            val body = resp.body?.string().orEmpty()
            parseManifest(body, supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty())
                ?: throw IllegalStateException("El archivo version.json no tiene un formato válido.")
        }
    }

    suspend fun downloadApk(
        info: AppUpdateInfo,
        onProgress: (progress: Float, downloadedMb: Double, totalMb: Double) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val url = info.apkUrl.trim()
        require(url.startsWith("https://")) { "Enlace de descarga inválido o no disponible." }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean previous updates to avoid wasting cache storage
        updatesDir.listFiles()?.forEach { it.delete() }

        val partFile = File(updatesDir, "nmpfs-update.apk.part")
        val finalFile = File(updatesDir, "NMPFS-v${info.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")

        val req = Request.Builder().url(url).get().build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Error descargando APK (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IllegalStateException("Respuesta vacía al descargar APK.")
                val totalBytes = body.contentLength()
                val totalMb = if (totalBytes > 0L) totalBytes.toDouble() / (1024.0 * 1024.0) else 0.0
                var downloadedBytes = 0L
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    partFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L || downloadedBytes == totalBytes) {
                                lastEmitMs = now
                                val progress = if (totalBytes > 0L) {
                                    (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                onProgress(
                                    progress,
                                    downloadedBytes.toDouble() / (1024.0 * 1024.0),
                                    totalMb,
                                )
                            }
                        }
                    }
                }
            }

            if (info.sha256.isNotBlank()) {
                val actual = sha256Hex(partFile)
                if (!actual.equals(info.sha256, ignoreCase = true)) {
                    partFile.delete()
                    throw IllegalStateException("Verificación SHA-256 fallida. Descarga cancelada por seguridad.")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            finalFile
        } catch (exc: Exception) {
            partFile.delete()
            throw exc
        }
    }

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openExternalUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
