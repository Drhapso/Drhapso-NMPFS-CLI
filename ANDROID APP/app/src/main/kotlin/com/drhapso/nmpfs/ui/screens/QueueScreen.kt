package com.drhapso.nmpfs.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drhapso.nmpfs.data.DownloadQueueState
import com.drhapso.nmpfs.data.JobTrackEntry
import com.drhapso.nmpfs.data.TrackStatus
import com.drhapso.nmpfs.ui.components.AnimatedLinearBar
import com.drhapso.nmpfs.ui.components.NmpfsUiDefaults
import com.drhapso.nmpfs.ui.components.ObsidianCard
import com.drhapso.nmpfs.ui.components.TrackStatusBadge
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.ErrorContainer
import com.drhapso.nmpfs.ui.theme.ErrorRed
import com.drhapso.nmpfs.ui.theme.ObsidianBg
import com.drhapso.nmpfs.ui.theme.ObsidianBorder
import com.drhapso.nmpfs.ui.theme.ObsidianSurface
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary

@Composable
fun QueueScreen(
    queueState: DownloadQueueState,
    contentPadding: PaddingValues,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onClear: () -> Unit,
    onOpenLibrary: () -> Unit,
    onPlayEntry: (JobTrackEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryCount = queueState.failedCount + queueState.pendingCount

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .consumeWindowInsets(contentPadding),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = contentPadding.calculateTopPadding() + 14.dp,
                bottom = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "queue_header", contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cola de descargas",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(ObsidianSurface)
                                .clickable(onClick = onOpenLibrary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = "Abrir biblioteca",
                                tint = AmberPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (!queueState.isRunning && queueState.entries.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianSurface)
                                    .clickable(onClick = onClear),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Limpiar cola",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (queueState.entries.isEmpty()) {
                item(key = "empty_state", contentType = "empty") {
                    ObsidianCard {
                        Text(
                            text = "No hay descargas recientes",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Analiza un enlace o importa un archivo .txt en la pestaña Descargar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
                return@LazyColumn
            }

            item(key = "hero_progress", contentType = "hero") {
                ObsidianCard(modifier = Modifier.padding(bottom = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = queueState.sourceLabel.ifBlank { queueState.jobId },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (queueState.isRunning) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianSurfaceElevated)
                                    .clickable(onClick = onCancel),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cancelar cola",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    AnimatedLinearBar(progress = queueState.overallProgress)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = buildString {
                            append("${queueState.finishedCount} / ${queueState.totalCount}")
                            append("  •  OK ${queueState.completedCount}")
                            if (queueState.partialCount > 0) append("  •  Parcial ${queueState.partialCount}")
                            if (queueState.failedCount > 0) append("  •  Error ${queueState.failedCount}")
                            if (queueState.skippedCount > 0) append("  •  Omitidas ${queueState.skippedCount}")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                }
            }

            item(key = "cb_banner", contentType = "alert") {
                AnimatedVisibility(
                    visible = queueState.circuitBreakerMessage != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    queueState.circuitBreakerMessage?.let { msg ->
                        ObsidianCard(
                            modifier = Modifier.padding(bottom = 14.dp),
                            containerColor = ErrorContainer,
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.5f)),
                            contentPadding = 14.dp,
                        ) {
                            Text(
                                text = "Cola detenida por protección",
                                style = MaterialTheme.typography.labelLarge,
                                color = ErrorRed,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = queueState.entries,
                key = { _, entry -> entry.id },
                contentType = { _, entry -> entry.status.name },
            ) { idx, entry ->
                val isFirst = idx == 0
                val isLast = idx == queueState.entries.lastIndex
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
                        QueueEntryRow(entry = entry, onPlay = { onPlayEntry(entry) })
                        if (!isLast) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = 1.dp,
                                color = ObsidianBorder.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !queueState.isRunning && retryCount > 0,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = 10.dp,
                        bottom = contentPadding.calculateBottomPadding() + 14.dp,
                    ),
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    shape = NmpfsUiDefaults.PillShape,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = ObsidianSurface,
                        contentColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        text = "Reintentar ($retryCount)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueEntryRow(
    entry: JobTrackEntry,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canPlay = (entry.status == TrackStatus.COMPLETED || entry.status == TrackStatus.SKIPPED) &&
        entry.outputPath.isNotBlank()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (canPlay) Modifier.clickable(onClick = onPlay) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = entry.track.title.ifBlank { entry.track.displayName },
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                entry.status == TrackStatus.FAILED && entry.error.isNotBlank() -> {
                    Text(
                        text = entry.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.status == TrackStatus.DOWNLOADING && entry.statusText.isNotBlank() -> {
                    Text(
                        text = entry.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.track.artist.isNotBlank() -> {
                    Text(
                        text = entry.track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (canPlay) {
            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(ObsidianSurfaceElevated)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Reproducir",
                    tint = AmberPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        TrackStatusBadge(
            status = entry.status,
            progressProvider = { entry.progress },
        )
    }
}
