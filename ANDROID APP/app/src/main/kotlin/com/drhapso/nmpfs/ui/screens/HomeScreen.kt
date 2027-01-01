package com.drhapso.nmpfs.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.MediaMode
import com.drhapso.nmpfs.data.TrackInfo
import com.drhapso.nmpfs.ui.HomeUiState
import com.drhapso.nmpfs.ui.components.EngineStatusPill
import com.drhapso.nmpfs.ui.components.NmpfsUiDefaults
import com.drhapso.nmpfs.ui.components.ObsidianCard
import com.drhapso.nmpfs.ui.components.SegmentedModeSelector
import com.drhapso.nmpfs.ui.theme.AmberOnPrimary
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.ObsidianBg
import com.drhapso.nmpfs.ui.theme.ObsidianBorder
import com.drhapso.nmpfs.ui.theme.ObsidianSurface
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary
import com.drhapso.nmpfs.ui.theme.WarningYellow

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    settings: AppSettings,
    contentPadding: PaddingValues,
    onInputChange: (String) -> Unit,
    onResolve: () -> Unit,
    onBatchPicked: (Uri) -> Unit,
    onModeChange: (MediaMode) -> Unit,
    onSkipExistingChange: (Boolean) -> Unit,
    onArtistFilterChange: (String) -> Unit,
    onGenreFilterChange: (String) -> Unit,
    onLoadGenres: () -> Unit,
    onStartDownload: () -> Unit,
    onOpenDoctor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val batchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onBatchPicked) }

    val summaryLine = when (settings.mediaMode) {
        MediaMode.AUDIO -> "${settings.audioFormat.uppercase()} • ${if (settings.audioQuality == "0") "Máx" else settings.audioQuality}"
        MediaMode.VIDEO -> "${settings.videoFormat.uppercase()} • ${if (settings.videoQuality == "best") "Máx" else "${settings.videoQuality}p"}"
        MediaMode.BOTH -> "${settings.audioFormat.uppercase()} + ${settings.videoFormat.uppercase()}"
    } + if (settings.organizeByArtistAlbum) " • Artista/Álbum" else ""

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .consumeWindowInsets(contentPadding)
            .imePadding(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = contentPadding.calculateTopPadding() + 14.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "NMPFS",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.width(7.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(AmberPrimary)
                    )
                }
                EngineStatusPill(
                    label = if (uiState.doctorReport.ytDlpReady) "yt-dlp OK" else "Iniciando",
                    isOk = uiState.doctorReport.ytDlpReady,
                    onClick = onOpenDoctor,
                )
            }
        }

        item(key = "input", contentType = "input") {
            OutlinedTextField(
                value = uiState.input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                shape = NmpfsUiDefaults.PillShape,
                placeholder = {
                    Text(
                        "Pegar enlace o buscar canción…",
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianSurface,
                    unfocusedContainerColor = ObsidianSurface,
                    focusedBorderColor = AmberPrimary.copy(alpha = 0.7f),
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AmberPrimary,
                ),
                trailingIcon = {
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (text.isNotBlank()) onInputChange(text.trim())
                    }) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = "Pegar enlace",
                            tint = TextSecondary,
                        )
                    }
                },
            )
        }

        item(key = "mode_selector", contentType = "mode") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentedModeSelector(
                    selectedMode = settings.mediaMode,
                    onModeSelected = onModeChange,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        modifier = Modifier
                            .clip(NmpfsUiDefaults.PillShape)
                            .clickable(enabled = !uiState.isResolving) {
                                batchLauncher.launch(arrayOf("text/plain", "text/*"))
                            },
                        shape = NmpfsUiDefaults.PillShape,
                        color = ObsidianSurfaceElevated,
                        border = NmpfsUiDefaults.HairlineBorder,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileOpen,
                                contentDescription = "Importar lote .txt",
                                tint = TextSecondary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Lote .txt",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        item(key = "cta", contentType = "cta") {
            Button(
                onClick = onResolve,
                enabled = !uiState.isResolving,
                shape = NmpfsUiDefaults.PillShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmberPrimary,
                    contentColor = AmberOnPrimary,
                    disabledContainerColor = AmberPrimary.copy(alpha = 0.5f),
                    disabledContentColor = AmberOnPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                AnimatedContent(
                    targetState = uiState.isResolving,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                    label = "analyzeCtaState",
                ) { resolving ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (resolving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AmberOnPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = uiState.resolveStatus.ifBlank { "Analizando…" },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = "Analizar enlace",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        item(key = "warning_banner", contentType = "warning") {
            AnimatedVisibility(
                visible = uiState.warning != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                uiState.warning?.let { warn ->
                    ObsidianCard(
                        contentPadding = 12.dp,
                        containerColor = ObsidianSurfaceElevated,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = WarningYellow,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = warn,
                                style = MaterialTheme.typography.bodySmall,
                                color = WarningYellow,
                            )
                        }
                    }
                }
            }
        }

        if (uiState.previewTracks.isNotEmpty()) {
            val filteredTracks = uiState.filteredPreviewTracks
            item(key = "preview_header", contentType = "preview_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (filteredTracks.size == uiState.previewTracks.size) {
                            "Pistas detectadas (${uiState.previewTracks.size})"
                        } else {
                            "Filtradas (${filteredTracks.size}/${uiState.previewTracks.size})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Surface(
                        modifier = Modifier
                            .clip(NmpfsUiDefaults.PillShape)
                            .clickable { onSkipExistingChange(!settings.skipExisting) },
                        shape = NmpfsUiDefaults.PillShape,
                        color = if (settings.skipExisting) AmberPrimary.copy(alpha = 0.16f) else ObsidianSurface,
                        border = NmpfsUiDefaults.HairlineBorder,
                    ) {
                        Text(
                            text = if (settings.skipExisting) "Omitir existentes: Sí" else "Omitir existentes: No",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.skipExisting) AmberPrimary else TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (uiState.previewTracks.size > 1) {
                item(key = "playlist_filters", contentType = "filters") {
                    ObsidianCard(contentPadding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = uiState.artistFilter,
                                onValueChange = onArtistFilterChange,
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = NmpfsUiDefaults.PillShape,
                                placeholder = { Text("Filtrar artista", style = MaterialTheme.typography.bodySmall, color = TextSecondary) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AmberPrimary.copy(alpha = 0.7f),
                                    unfocusedBorderColor = ObsidianBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    cursorColor = AmberPrimary,
                                ),
                            )
                            OutlinedTextField(
                                value = uiState.genreFilter,
                                onValueChange = onGenreFilterChange,
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = NmpfsUiDefaults.PillShape,
                                placeholder = { Text("Filtrar género", style = MaterialTheme.typography.bodySmall, color = TextSecondary) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AmberPrimary.copy(alpha = 0.7f),
                                    unfocusedBorderColor = ObsidianBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    cursorColor = AmberPrimary,
                                ),
                            )
                        }
                        if (uiState.previewTracks.none { it.genres.isNotEmpty() }) {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                modifier = Modifier
                                    .clip(NmpfsUiDefaults.PillShape)
                                    .clickable(enabled = !uiState.isLoadingGenres, onClick = onLoadGenres),
                                shape = NmpfsUiDefaults.PillShape,
                                color = ObsidianSurfaceElevated,
                                border = NmpfsUiDefaults.HairlineBorder,
                            ) {
                                Text(
                                    text = if (uiState.isLoadingGenres) "Cargando géneros…" else "Cargar géneros de esta lista",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "preview_download_btn", contentType = "cta") {
                Button(
                    onClick = onStartDownload,
                    enabled = filteredTracks.isNotEmpty(),
                    shape = NmpfsUiDefaults.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ObsidianSurfaceElevated,
                        contentColor = AmberPrimary,
                    ),
                    border = NmpfsUiDefaults.HairlineBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Descargar (${filteredTracks.size})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            val shownTracks = filteredTracks.take(150)
            itemsIndexed(
                items = shownTracks,
                key = { idx, t -> "${t.stableKey}_$idx" },
                contentType = { _, _ -> "preview_track" },
            ) { idx, track ->
                val isFirst = idx == 0
                val isLast = idx == shownTracks.lastIndex
                val shape = when {
                    isFirst && isLast -> NmpfsUiDefaults.CardShape
                    isFirst -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
                    isLast -> RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
                    else -> RoundedCornerShape(0.dp)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = shape,
                    color = ObsidianSurface,
                ) {
                    Column {
                        PreviewTrackRow(track = track)
                        if (!isLast) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                thickness = 1.dp,
                                color = ObsidianBorder.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }

            if (filteredTracks.size > 150) {
                item(key = "more_tracks", contentType = "note") {
                    Text(
                        text = "+ ${filteredTracks.size - 150} pistas más en esta lista",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewTrackRow(
    track: TrackInfo,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianSurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Album,
                contentDescription = null,
                tint = AmberPrimary.copy(alpha = 0.8f),
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    track.artist.takeIf { it.isNotBlank() },
                    track.album.takeIf { it.isNotBlank() },
                ).joinToString(" • ").ifBlank { if (track.directUrl != null) "URL directa" else "Búsqueda" },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        track.durationMs?.takeIf { it > 0L }?.let { ms ->
            val secs = ms / 1000L
            Spacer(Modifier.width(8.dp))
            Text(
                text = "%d:%02d".format(secs / 60L, secs % 60L),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
        }
    }
}
