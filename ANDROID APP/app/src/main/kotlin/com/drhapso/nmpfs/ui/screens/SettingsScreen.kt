package com.drhapso.nmpfs.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drhapso.nmpfs.BuildConfig
import com.drhapso.nmpfs.core.AppUpdater
import com.drhapso.nmpfs.core.UpdateUiState
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.DoctorReport
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.ui.components.AmberChip
import com.drhapso.nmpfs.ui.components.ConnectionRow
import com.drhapso.nmpfs.ui.components.NmpfsSwitchRow
import com.drhapso.nmpfs.ui.components.NmpfsUiDefaults
import com.drhapso.nmpfs.ui.components.ObsidianCard
import com.drhapso.nmpfs.ui.theme.AmberOnPrimary
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.ObsidianBg
import com.drhapso.nmpfs.ui.theme.ObsidianBorder
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.ObsidianTrackBg
import com.drhapso.nmpfs.ui.theme.SuccessGreen
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary
import com.drhapso.nmpfs.ui.theme.WarningYellow
import kotlin.math.roundToInt

private val qualitySteps = listOf("128K", "192K", "256K", "320K", "0")

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    doctorReport: DoctorReport,
    updateState: UpdateUiState,
    isUpdatingYtDlp: Boolean,
    contentPadding: PaddingValues,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAudioFormatSave: (String) -> Boolean,
    onAudioQualitySave: (String) -> Boolean,
    onVideoFormatSave: (String) -> Boolean,
    onOpenCookieWebView: () -> Unit,
    onImportCookies: (Uri) -> Unit,
    onClearCookies: () -> Unit,
    onSpotifyOAuth: (Context) -> Unit,
    onRefreshDoctor: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    onBatteryExemption: (Context) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cookiePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportCookies) }

    var showSpotifyPanel by remember { mutableStateOf(false) }
    var showVideoOptions by remember { mutableStateOf(false) }
    var showDoctorDetails by remember { mutableStateOf(false) }
    var showUpdateConfig by remember { mutableStateOf(false) }
    var spClientId by remember(settings.spotifyClientId) { mutableStateOf(settings.spotifyClientId) }
    var spClientSecret by remember(settings.spotifyClientSecret) { mutableStateOf(settings.spotifyClientSecret) }
    var manifestUrlDraft by remember(settings.updateManifestUrl) {
        mutableStateOf(settings.updateManifestUrl.ifBlank { AppUpdater.DEFAULT_MANIFEST_URL })
    }

    val qualityIndex = remember(settings.audioQuality) {
        val idx = qualitySteps.indexOfFirst { it.equals(settings.audioQuality, ignoreCase = true) }
        if (idx >= 0) idx.toFloat() else 4f
    }

    LaunchedEffect(Unit) { onRefreshDoctor() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .consumeWindowInsets(contentPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 18.dp,
                end = 18.dp,
                top = contentPadding.calculateTopPadding() + 14.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Ajustes",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )

        // Formato
        ObsidianCard(modifier = Modifier.animateContentSize()) {
            Text("Formato", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FormatDefaults.audioFormats.forEach { fmt ->
                    AmberChip(
                        label = fmt.uppercase(),
                        selected = settings.audioFormat == fmt,
                        onClick = { onAudioFormatSave(fmt) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val qualLabel = when (settings.audioQuality) {
                "0" -> "Calidad: Máx (VBR 0)"
                else -> "Calidad: ${settings.audioQuality}"
            }
            Text(qualLabel, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Slider(
                value = qualityIndex,
                onValueChange = { v ->
                    val chosen = qualitySteps[v.roundToInt().coerceIn(0, qualitySteps.lastIndex)]
                    onAudioQualitySave(chosen)
                },
                valueRange = 0f..(qualitySteps.lastIndex.toFloat()),
                steps = qualitySteps.size - 2,
                colors = SliderDefaults.colors(
                    thumbColor = AmberPrimary,
                    activeTrackColor = AmberPrimary,
                    inactiveTrackColor = ObsidianTrackBg,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(AmberPrimary)
                    )
                },
                track = { sliderState ->
                    SliderDefaults.Track(
                        sliderState = sliderState,
                        modifier = Modifier.height(4.dp),
                        colors = SliderDefaults.colors(
                            activeTrackColor = AmberPrimary,
                            inactiveTrackColor = ObsidianTrackBg,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                        thumbTrackGapSize = 0.dp,
                        drawStopIndicator = null,
                    )
                },
            )
            Text(
                text = if (showVideoOptions) "Ocultar opciones de video ▲" else "Opciones de video (${settings.videoFormat.uppercase()} • ${settings.videoQuality}) ▼",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier
                    .clickable { showVideoOptions = !showVideoOptions }
                    .padding(vertical = 4.dp),
            )
            AnimatedVisibility(visible = showVideoOptions, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FormatDefaults.videoFormats.forEach { fmt ->
                            AmberChip(
                                label = fmt.uppercase(),
                                selected = settings.videoFormat == fmt,
                                onClick = { onVideoFormatSave(fmt) },
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("best", "1080", "720", "480").forEach { q ->
                            AmberChip(
                                label = if (q == "best") "Máx" else "${q}p",
                                selected = settings.videoQuality == q,
                                onClick = { onUpdateSettings { it.copy(videoQuality = q) } },
                            )
                        }
                    }
                }
            }
        }

        // Biblioteca
        ObsidianCard {
            Text("Biblioteca", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            NmpfsSwitchRow(
                label = "Organizar Artista/Álbum",
                checked = settings.organizeByArtistAlbum,
                onCheckedChange = { v -> onUpdateSettings { it.copy(organizeByArtistAlbum = v) } },
            )
            HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.6f))
            NmpfsSwitchRow(
                label = "Metadatos y carátula",
                checked = settings.embedMetadata && settings.embedCover,
                onCheckedChange = { v -> onUpdateSettings { it.copy(embedMetadata = v, embedCover = v) } },
            )
            HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.6f))
            NmpfsSwitchRow(
                label = "Omitir pistas existentes",
                checked = settings.skipExisting,
                onCheckedChange = { v -> onUpdateSettings { it.copy(skipExisting = v) } },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Hilos simultáneos: ${settings.concurrentDownloads}  •  Pausa: ${settings.sleepSeconds.toInt()}s",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Slider(
                value = settings.concurrentDownloads.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(concurrentDownloads = v.roundToInt()) } },
                valueRange = 1f..4f,
                steps = 2,
                colors = SliderDefaults.colors(
                    thumbColor = AmberPrimary,
                    activeTrackColor = AmberPrimary,
                    inactiveTrackColor = ObsidianTrackBg,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(AmberPrimary)
                    )
                },
                track = { sliderState ->
                    SliderDefaults.Track(
                        sliderState = sliderState,
                        modifier = Modifier.height(4.dp),
                        colors = SliderDefaults.colors(
                            activeTrackColor = AmberPrimary,
                            inactiveTrackColor = ObsidianTrackBg,
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                        thumbTrackGapSize = 0.dp,
                        drawStopIndicator = null,
                    )
                },
            )
        }

        // Conexión
        ObsidianCard(modifier = Modifier.animateContentSize()) {
            Text("Conexión", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            ConnectionRow(
                title = "Cookies YouTube (WebView)",
                subtitle = if (doctorReport.cookiesFileExists) "Sesión guardada • ${if (settings.useCookiesFile) "Activas" else "En pausa"}" else "Iniciar sesión o importar cookies.txt",
                isActive = doctorReport.cookiesFileExists && settings.useCookiesFile,
                onClick = onOpenCookieWebView,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .clip(NmpfsUiDefaults.PillShape)
                        .clickable { cookiePicker.launch(arrayOf("text/plain", "*/*")) },
                    shape = NmpfsUiDefaults.PillShape,
                    color = ObsidianSurfaceElevated,
                    border = NmpfsUiDefaults.HairlineBorder,
                ) {
                    Text(
                        text = "Importar .txt",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (doctorReport.cookiesFileExists) {
                    Surface(
                        modifier = Modifier
                            .clip(NmpfsUiDefaults.PillShape)
                            .clickable(onClick = onClearCookies),
                        shape = NmpfsUiDefaults.PillShape,
                        color = ObsidianSurfaceElevated,
                        border = NmpfsUiDefaults.HairlineBorder,
                    ) {
                        Text(
                            text = "Limpiar",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.6f))
            ConnectionRow(
                title = "Spotify API",
                subtitle = doctorReport.spotifyMode,
                isActive = settings.spotifyRefreshToken.isNotBlank(),
                onClick = { showSpotifyPanel = !showSpotifyPanel },
            )
            AnimatedVisibility(visible = showSpotifyPanel, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Redirect URI: nmpfs://callback",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPrimary,
                    )
                    OutlinedTextField(
                        value = spClientId,
                        onValueChange = { spClientId = it },
                        label = { Text("Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                        ),
                    )
                    OutlinedTextField(
                        value = spClientSecret,
                        onValueChange = { spClientSecret = it },
                        label = { Text("Client Secret (opcional con OAuth)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                        ),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        spotifyClientId = spClientId.trim(),
                                        spotifyClientSecret = spClientSecret.trim(),
                                    )
                                }
                            },
                            shape = NmpfsUiDefaults.PillShape,
                            border = NmpfsUiDefaults.HairlineBorder,
                            modifier = Modifier.weight(1f),
                        ) { Text("Guardar", color = TextPrimary) }
                        Button(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        spotifyClientId = spClientId.trim(),
                                        spotifyClientSecret = spClientSecret.trim(),
                                    )
                                }
                                onSpotifyOAuth(context)
                            },
                            shape = NmpfsUiDefaults.PillShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberPrimary,
                                contentColor = AmberOnPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        ) { Text("Login OAuth") }
                    }
                }
            }
        }

        // Diagnóstico
        ObsidianCard(modifier = Modifier.animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDoctorDetails = !showDoctorDetails },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Diagnóstico", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "yt-dlp ${doctorReport.ytDlpVersion} • QuickJS ${if (doctorReport.quickJsAvailable) "OK" else "NO"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Surface(
                    modifier = Modifier
                        .clip(NmpfsUiDefaults.PillShape)
                        .clickable(enabled = !isUpdatingYtDlp, onClick = onUpdateYtDlp),
                    shape = NmpfsUiDefaults.PillShape,
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isUpdatingYtDlp) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = AmberPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = if (isUpdatingYtDlp) "Actualizando" else "Actualizar",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showDoctorDetails, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.6f))
                    Spacer(Modifier.height(4.dp))
                    DoctorLine("ffmpeg", doctorReport.ffmpegReady, if (doctorReport.ffmpegReady) "Listo" else "Pendiente")
                    DoctorLine("Sistema", true, "${doctorReport.androidVersion} • ${doctorReport.abi}")
                    DoctorLine("Espacio libre", doctorReport.freeStorageGb > 1.0, "%.2f GB".format(doctorReport.freeStorageGb))
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onBatteryExemption(context) },
                        shape = NmpfsUiDefaults.PillShape,
                        border = NmpfsUiDefaults.HairlineBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Desactivar ahorro de batería", color = TextPrimary) }
                }
            }
        }

        // Actualizaciones de la app
        ObsidianCard(modifier = Modifier.animateContentSize()) {
            val isCheckingUpdate = updateState is UpdateUiState.Checking
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Actualizaciones", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    val sub = when (updateState) {
                        is UpdateUiState.Checking -> "Consultando GitHub Releases…"
                        is UpdateUiState.UpToDate -> "v${BuildConfig.VERSION_NAME} • Estás al día"
                        is UpdateUiState.Available -> "Nueva versión v${updateState.info.versionName} disponible"
                        is UpdateUiState.Downloading -> "Descargando v${updateState.info.versionName} (${(updateState.progress * 100).roundToInt()}%)"
                        is UpdateUiState.ReadyToInstall -> "v${updateState.info.versionName} lista para instalar"
                        else -> "NMPFS v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    }
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Surface(
                    modifier = Modifier
                        .clip(NmpfsUiDefaults.PillShape)
                        .clickable(enabled = !isCheckingUpdate, onClick = onCheckAppUpdate),
                    shape = NmpfsUiDefaults.PillShape,
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = AmberPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = if (isCheckingUpdate) "Buscando" else "Buscar",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            NmpfsSwitchRow(
                label = "Avisar automáticamente (12 h)",
                checked = settings.autoCheckUpdates,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoCheckUpdates = v) } },
            )
            Text(
                text = if (showUpdateConfig) "Ocultar origen de version.json ▲" else "Configurar origen de version.json ▼",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier
                    .clickable { showUpdateConfig = !showUpdateConfig }
                    .padding(vertical = 4.dp),
            )
            AnimatedVisibility(visible = showUpdateConfig, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manifestUrlDraft,
                        onValueChange = { manifestUrlDraft = it },
                        label = { Text("URL version.json (HTTPS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AmberPrimary,
                            unfocusedBorderColor = ObsidianBorder,
                        ),
                    )
                    OutlinedButton(
                        onClick = {
                            onUpdateSettings { it.copy(updateManifestUrl = manifestUrlDraft.trim()) }
                        },
                        shape = NmpfsUiDefaults.PillShape,
                        border = NmpfsUiDefaults.HairlineBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Guardar URL", color = TextPrimary) }
                }
            }
        }
    }
}

@Composable
private fun DoctorLine(label: String, ok: Boolean, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) SuccessGreen else WarningYellow,
        )
    }
}
