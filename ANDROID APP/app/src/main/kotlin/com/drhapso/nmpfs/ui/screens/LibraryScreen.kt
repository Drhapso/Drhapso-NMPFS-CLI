package com.drhapso.nmpfs.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.drhapso.nmpfs.core.AudioPlayerState
import com.drhapso.nmpfs.core.LibraryFolderSummary
import com.drhapso.nmpfs.core.LibraryMediaItem
import com.drhapso.nmpfs.core.LibraryRepository
import com.drhapso.nmpfs.ui.LibraryFilter
import com.drhapso.nmpfs.ui.LibraryUiState
import com.drhapso.nmpfs.ui.components.AmberChip
import com.drhapso.nmpfs.ui.components.NmpfsUiDefaults
import com.drhapso.nmpfs.ui.components.ObsidianCard
import com.drhapso.nmpfs.ui.theme.AmberContainer
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.ObsidianBg
import com.drhapso.nmpfs.ui.theme.ObsidianBorder
import com.drhapso.nmpfs.ui.theme.ObsidianSurface
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    playerState: AudioPlayerState,
    contentPadding: PaddingValues,
    onRefresh: () -> Unit,
    onQueryChange: (String) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    onToggleFoldersMode: (Boolean) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onPlayItem: (LibraryMediaItem, List<LibraryMediaItem>) -> Unit,
    onOpenExternal: (LibraryMediaItem) -> Unit,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mediaPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { onRefresh() }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    val hasPermission = mediaPerms.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    val filteredItems = state.filteredItems
    val folders = state.folders
    val activeFolderPath = state.selectedFolderPath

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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "lib_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Biblioteca",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(NmpfsUiDefaults.PillShape)
                            .clickable {
                                onOpenFolder(activeFolderPath ?: "Music/NMPFS")
                            },
                        shape = NmpfsUiDefaults.PillShape,
                        color = ObsidianSurfaceElevated,
                        border = NmpfsUiDefaults.HairlineBorder,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = AmberPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Carpeta",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    IconButton(onClick = onRefresh, enabled = !state.isLoading) {
                        if (state.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AmberPrimary,
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Actualizar biblioteca", tint = TextSecondary)
                        }
                    }
                }
            }
        }

        item(key = "lib_controls", contentType = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = NmpfsUiDefaults.PillShape,
                    placeholder = { Text("Buscar canción o carpeta…", color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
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
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LibraryFilter.entries.forEach { f ->
                        AmberChip(
                            label = f.label,
                            selected = !state.showFolders && state.filter == f,
                            onClick = {
                                onToggleFoldersMode(false)
                                onSelectFolder(null)
                                onFilterChange(f)
                            },
                        )
                    }
                    AmberChip(
                        label = "Carpetas",
                        selected = state.showFolders,
                        onClick = {
                            onToggleFoldersMode(true)
                            onSelectFolder(null)
                        },
                    )
                }
            }
        }

        if (!hasPermission) {
            item(key = "lib_perm", contentType = "banner") {
                ObsidianCard(
                    containerColor = AmberContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = "Permiso opcional de biblioteca",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Concede acceso a audio/video para mostrar también archivos descargados en instalaciones anteriores.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        modifier = Modifier
                            .clip(NmpfsUiDefaults.PillShape)
                            .clickable { permLauncher.launch(mediaPerms) },
                        shape = NmpfsUiDefaults.PillShape,
                        color = AmberPrimary,
                    ) {
                        Text(
                            text = "Conceder permiso",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianBg,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }

        if (activeFolderPath != null) {
            item(key = "lib_folder_header", contentType = "meta") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = { onSelectFolder(null) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver a carpetas", tint = TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeFolderPath,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${filteredItems.size} archivo(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        } else {
            item(key = "lib_dir_info", contentType = "meta") {
                Text(
                    text = "Directorio: Music/NMPFS y Movies/NMPFS • ${filteredItems.size} archivo(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (state.showFolders && activeFolderPath == null) {
            if (folders.isEmpty() && !state.isLoading) {
                item(key = "lib_folders_empty", contentType = "empty") {
                    LibraryEmptyCard()
                }
            } else {
                itemsIndexed(
                    items = folders,
                    key = { _, f -> f.path },
                    contentType = { _, _ -> "folder_row" },
                ) { _, folder ->
                    FolderRow(
                        folder = folder,
                        onClick = { onSelectFolder(folder.path) },
                    )
                }
            }
        } else {
            if (filteredItems.isEmpty() && !state.isLoading) {
                item(key = "lib_items_empty", contentType = "empty") {
                    LibraryEmptyCard(isSearch = state.query.isNotBlank())
                }
            } else {
                itemsIndexed(
                    items = filteredItems,
                    key = { _, item -> "${if (item.isVideo) "v" else "a"}_${item.id}" },
                    contentType = { _, _ -> "media_row" },
                ) { idx, item ->
                    val isCurrent = playerState.currentItem?.uri == item.uri
                    MediaItemRow(
                        item = item,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && playerState.isPlaying,
                        onPlay = { onPlayItem(item, filteredItems) },
                        onOpenExternal = { onOpenExternal(item) },
                        isFirst = idx == 0,
                        isLast = idx == filteredItems.lastIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryEmptyCard(isSearch: Boolean = false) {
    ObsidianCard {
        Text(
            text = if (isSearch) "Sin coincidencias" else "Tu biblioteca está vacía",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (isSearch) {
                "Prueba con otro nombre de canción, artista o carpeta."
            } else {
                "Las canciones y videos descargados en Music/NMPFS aparecerán aquí listos para reproducirse."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
}

@Composable
private fun FolderRow(
    folder: LibraryFolderSummary,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NmpfsUiDefaults.CardShape)
            .clickable(onClick = onClick),
        shape = NmpfsUiDefaults.CardShape,
        color = ObsidianSurface,
        border = NmpfsUiDefaults.HairlineBorder,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Folder, contentDescription = null, tint = AmberPrimary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    folder.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append("${folder.itemCount} archivo(s)")
                        if (folder.audioCount > 0) append(" • ${folder.audioCount} audio")
                        if (folder.videoCount > 0) append(" • ${folder.videoCount} video")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextSecondary)
        }
    }
}

@Composable
private fun MediaItemRow(
    item: LibraryMediaItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onOpenExternal: () -> Unit,
    isFirst: Boolean,
    isLast: Boolean,
) {
    val shape = when {
        isFirst && isLast -> NmpfsUiDefaults.CardShape
        isFirst -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        isLast -> RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onPlay),
        shape = shape,
        color = if (isCurrent) ObsidianSurfaceElevated else ObsidianSurface,
        border = if (isCurrent) BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.5f)) else null,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrent) AmberContainer else ObsidianSurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = when {
                        isCurrent && isPlaying -> Icons.Default.GraphicEq
                        item.isVideo -> Icons.Default.Videocam
                        isCurrent -> Icons.Default.PlayArrow
                        else -> Icons.Default.MusicNote
                    }
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (isCurrent) AmberPrimary else TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) AmberPrimary else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            item.artist.takeIf { it.isNotBlank() },
                            item.shortFolderLabel.takeIf { it != "Raíz NMPFS" },
                            "%.1f MB".format(item.sizeMb),
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.durationMs > 0L) {
                    Text(
                        text = LibraryRepository.formatDuration(item.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                IconButton(onClick = onOpenExternal, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Abrir con otra app",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (!isLast && !isCurrent) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = 1.dp,
                    color = ObsidianBorder.copy(alpha = 0.6f),
                )
            }
        }
    }
}
