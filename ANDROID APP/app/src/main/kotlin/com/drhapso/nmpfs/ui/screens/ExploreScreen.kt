package com.drhapso.nmpfs.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drhapso.nmpfs.core.AlbumRelease
import com.drhapso.nmpfs.core.ArtistCandidate
import com.drhapso.nmpfs.core.MediaSearchResult
import com.drhapso.nmpfs.core.SearchPlatform
import com.drhapso.nmpfs.core.YtMusicAlbum
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.data.MediaMode
import com.drhapso.nmpfs.data.TrackInfo
import com.drhapso.nmpfs.ui.ExploreTab
import com.drhapso.nmpfs.ui.ExploreUiState
import com.drhapso.nmpfs.ui.YtAlbumFilter
import com.drhapso.nmpfs.ui.components.AmberChip
import com.drhapso.nmpfs.ui.components.NmpfsSwitchRow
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(
    state: ExploreUiState,
    settings: AppSettings,
    contentPadding: PaddingValues,
    onTabChange: (ExploreTab) -> Unit,
    onModeChange: (MediaMode) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAudioFormatSave: (String) -> Boolean,
    onAudioQualitySave: (String) -> Boolean,
    onVideoFormatSave: (String) -> Boolean,
    onSearchQueryChange: (String) -> Unit,
    onPlatformChange: (SearchPlatform) -> Unit,
    onRunSearch: () -> Unit,
    onToggleSearchItem: (String) -> Unit,
    onDownloadSearchSelection: () -> Unit,
    onYtMusicQueryChange: (String) -> Unit,
    onYtAlbumFilterChange: (YtAlbumFilter) -> Unit,
    onSearchYtAlbums: () -> Unit,
    onOpenYtAlbum: (YtMusicAlbum) -> Unit,
    onClearYtAlbum: () -> Unit,
    onToggleYtTrack: (String) -> Unit,
    onToggleAllYtTracks: () -> Unit,
    onDownloadYtTracks: () -> Unit,
    onQuickDownloadYtAlbum: (YtMusicAlbum) -> Unit,
    onArtistQueryChange: (String) -> Unit,
    onSearchArtists: () -> Unit,
    onSelectArtist: (ArtistCandidate) -> Unit,
    onClearArtist: () -> Unit,
    onToggleRelease: (String) -> Unit,
    onSelectAllReleases: () -> Unit,
    onDownloadReleases: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .consumeWindowInsets(contentPadding)
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    top = contentPadding.calculateTopPadding() + 14.dp,
                    bottom = 10.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Explorar",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = NmpfsUiDefaults.PillShape,
                color = ObsidianSurface,
                border = NmpfsUiDefaults.HairlineBorder,
            ) {
                Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ExploreTab.entries.forEach { tab ->
                        val selected = state.activeTab == tab
                        val bg by animateColorAsState(
                            targetValue = if (selected) AmberPrimary else Color.Transparent,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "expTabBg_${tab.name}",
                        )
                        val fg by animateColorAsState(
                            targetValue = if (selected) AmberOnPrimary else TextSecondary,
                            animationSpec = tween(180),
                            label = "expTabFg_${tab.name}",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(NmpfsUiDefaults.PillShape)
                                .drawBehind { drawRect(color = bg) }
                                .clickable(
                                    role = Role.Tab,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { onTabChange(tab) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            ExploreDownloadOptionsBar(
                settings = settings,
                onModeChange = onModeChange,
                onUpdateSettings = onUpdateSettings,
                onAudioFormatSave = onAudioFormatSave,
                onAudioQualitySave = onAudioQualitySave,
                onVideoFormatSave = onVideoFormatSave,
            )
        }

        AnimatedContent(
            targetState = state.activeTab,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
            label = "exploreTabContent",
            modifier = Modifier.weight(1f),
        ) { tab ->
            when (tab) {
                ExploreTab.SEARCH -> SearchPane(
                    state = state,
                    bottomPadding = contentPadding.calculateBottomPadding(),
                    onQueryChange = onSearchQueryChange,
                    onPlatformChange = onPlatformChange,
                    onSearch = onRunSearch,
                    onToggle = onToggleSearchItem,
                    onDownload = onDownloadSearchSelection,
                )
                ExploreTab.YTMUSIC -> YtMusicAlbumsPane(
                    state = state,
                    bottomPadding = contentPadding.calculateBottomPadding(),
                    onQueryChange = onYtMusicQueryChange,
                    onFilterChange = onYtAlbumFilterChange,
                    onSearch = onSearchYtAlbums,
                    onOpenAlbum = onOpenYtAlbum,
                    onClearAlbum = onClearYtAlbum,
                    onToggleTrack = onToggleYtTrack,
                    onToggleAllTracks = onToggleAllYtTracks,
                    onDownloadTracks = onDownloadYtTracks,
                    onQuickDownload = onQuickDownloadYtAlbum,
                )
                ExploreTab.DISCOGRAPHY -> DiscographyPane(
                    state = state,
                    bottomPadding = contentPadding.calculateBottomPadding(),
                    onQueryChange = onArtistQueryChange,
                    onSearchArtists = onSearchArtists,
                    onSelectArtist = onSelectArtist,
                    onClearArtist = onClearArtist,
                    onToggleRelease = onToggleRelease,
                    onToggleAll = onSelectAllReleases,
                    onDownloadReleases = onDownloadReleases,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreDownloadOptionsBar(
    settings: AppSettings,
    onModeChange: (MediaMode) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onAudioFormatSave: (String) -> Boolean,
    onAudioQualitySave: (String) -> Boolean,
    onVideoFormatSave: (String) -> Boolean,
) {
    var expanded by remember { mutableStateOf(false) }

    val audioQualityLabel = if (settings.audioQuality == "0") "Máx" else settings.audioQuality
    val videoQualityLabel = if (settings.videoQuality == "best") "Máx" else "${settings.videoQuality}p"
    val summaryText = when (settings.mediaMode) {
        MediaMode.AUDIO -> "${settings.audioFormat.uppercase()} • $audioQualityLabel"
        MediaMode.VIDEO -> "${settings.videoFormat.uppercase()} • $videoQualityLabel"
        MediaMode.BOTH -> "${settings.audioFormat.uppercase()} ($audioQualityLabel) + ${settings.videoFormat.uppercase()} ($videoQualityLabel)"
    }

    Column(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SegmentedModeSelector(
                selectedMode = settings.mediaMode,
                onModeSelected = onModeChange,
                modifier = Modifier.weight(1f),
            )
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable { expanded = !expanded },
                shape = CircleShape,
                color = if (expanded) AmberPrimary.copy(alpha = 0.18f) else ObsidianSurface,
                border = if (expanded) BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.6f)) else NmpfsUiDefaults.HairlineBorder,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Configuración personalizada",
                        tint = if (expanded) AmberPrimary else TextSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        if (!expanded) {
            Text(
                text = "Salida: $summaryText${if (settings.organizeByArtistAlbum) " • Artista/Álbum" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable { expanded = true }
                    .padding(horizontal = 4.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ObsidianCard(
                contentPadding = 12.dp,
                modifier = Modifier.heightIn(max = 360.dp),
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (settings.mediaMode == MediaMode.AUDIO || settings.mediaMode == MediaMode.BOTH) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Audio (${settings.audioFormat.uppercase()} • $audioQualityLabel)",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberPrimary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FormatDefaults.audioFormats.forEach { fmt ->
                                    AmberChip(
                                        label = fmt.uppercase(),
                                        selected = settings.audioFormat.equals(fmt, ignoreCase = true),
                                        onClick = { onAudioFormatSave(fmt) },
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("128K", "192K", "256K", "320K", "0").forEach { q ->
                                    AmberChip(
                                        label = if (q == "0") "Máx" else q,
                                        selected = settings.audioQuality.equals(q, ignoreCase = true),
                                        onClick = { onAudioQualitySave(q) },
                                    )
                                }
                            }
                        }
                    }

                    if (settings.mediaMode == MediaMode.VIDEO || settings.mediaMode == MediaMode.BOTH) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Video (${settings.videoFormat.uppercase()} • $videoQualityLabel)",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberPrimary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FormatDefaults.videoFormats.forEach { fmt ->
                                    AmberChip(
                                        label = fmt.uppercase(),
                                        selected = settings.videoFormat.equals(fmt, ignoreCase = true),
                                        onClick = { onVideoFormatSave(fmt) },
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("best", "1080", "720", "480", "360").forEach { q ->
                                    AmberChip(
                                        label = if (q == "best") "Máx" else "${q}p",
                                        selected = settings.videoQuality.equals(q, ignoreCase = true),
                                        onClick = { onUpdateSettings { it.copy(videoQuality = q) } },
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.6f))
                    NmpfsSwitchRow(
                        label = "Organizar Artista/Álbum",
                        checked = settings.organizeByArtistAlbum,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(organizeByArtistAlbum = v) } },
                    )
                    NmpfsSwitchRow(
                        label = "Omitir existentes",
                        checked = settings.skipExisting,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(skipExisting = v) } },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchPane(
    state: ExploreUiState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onQueryChange: (String) -> Unit,
    onPlatformChange: (SearchPlatform) -> Unit,
    onSearch: () -> Unit,
    onToggle: (String) -> Unit,
    onDownload: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 4.dp,
                bottom = if (state.selectedSearchIds.isNotEmpty()) 12.dp else bottomPadding + 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "search_controls", contentType = "controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        shape = NmpfsUiDefaults.PillShape,
                        placeholder = { Text("Canción, artista o género…", color = TextSecondary) },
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
                            IconButton(onClick = onSearch, enabled = !state.isSearching) {
                                if (state.isSearching) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = AmberPrimary,
                                    )
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Buscar", tint = AmberPrimary)
                                }
                            }
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SearchPlatform.entries.forEach { p ->
                            AmberChip(
                                label = p.label,
                                selected = state.selectedPlatform == p,
                                onClick = { onPlatformChange(p) },
                            )
                        }
                    }
                }
            }

            if (state.searchResults.isNotEmpty()) {
                item(key = "results_count", contentType = "meta") {
                    Text(
                        text = "${state.searchResults.size} resultados • toca para seleccionar",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }

                itemsIndexed(
                    items = state.searchResults,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "search_row" },
                ) { idx, item ->
                    val selected = item.id in state.selectedSearchIds
                    SearchResultCard(
                        result = item,
                        selected = selected,
                        onClick = { onToggle(item.id) },
                        isFirst = idx == 0,
                        isLast = idx == state.searchResults.lastIndex,
                    )
                }
            } else if (!state.isSearching) {
                item(key = "search_empty", contentType = "empty") {
                    ObsidianCard {
                        Text("Buscador multiplataforma", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Busca en YT Music, iTunes, YouTube y SoundCloud sin salir de NMPFS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = state.selectedSearchIds.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomPadding + 14.dp),
            ) {
                Button(
                    onClick = onDownload,
                    shape = NmpfsUiDefaults.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberPrimary,
                        contentColor = AmberOnPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Descargar (${state.selectedSearchIds.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: MediaSearchResult,
    selected: Boolean,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) ObsidianSurfaceElevated else ObsidianSurface,
        border = if (selected) BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.5f)) else null,
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionDot(selected = selected)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        result.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            result.platform,
                            result.artist.takeIf { it.isNotBlank() },
                            result.album.takeIf { it.isNotBlank() },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                result.durationMs?.takeIf { it > 0L }?.let { ms ->
                    val s = ms / 1000L
                    Spacer(Modifier.width(8.dp))
                    Text("%d:%02d".format(s / 60L, s % 60L), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
            if (!isLast && !selected) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = 1.dp,
                    color = ObsidianBorder.copy(alpha = 0.6f),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YtMusicAlbumsPane(
    state: ExploreUiState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onQueryChange: (String) -> Unit,
    onFilterChange: (YtAlbumFilter) -> Unit,
    onSearch: () -> Unit,
    onOpenAlbum: (YtMusicAlbum) -> Unit,
    onClearAlbum: () -> Unit,
    onToggleTrack: (String) -> Unit,
    onToggleAllTracks: () -> Unit,
    onDownloadTracks: () -> Unit,
    onQuickDownload: (YtMusicAlbum) -> Unit,
) {
    val showBottomCta = state.selectedYtAlbum != null && state.selectedYtTrackKeys.isNotEmpty() && !state.isLoadingYtTracks
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 4.dp,
                bottom = if (showBottomCta) 12.dp else bottomPadding + 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "ytm_controls", contentType = "controls") {
                val album = state.selectedYtAlbum
                if (album == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = state.ytMusicQuery,
                            onValueChange = onQueryChange,
                            modifier = Modifier.fillMaxWidth(),
                            shape = NmpfsUiDefaults.PillShape,
                            placeholder = { Text("Álbum o artista en YT Music…", color = TextSecondary) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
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
                                IconButton(onClick = onSearch, enabled = !state.isSearchingYtAlbums) {
                                    if (state.isSearchingYtAlbums) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = AmberPrimary,
                                        )
                                    } else {
                                        Icon(Icons.Default.Search, contentDescription = "Buscar álbumes", tint = AmberPrimary)
                                    }
                                }
                            },
                        )

                        if (state.ytAlbums.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                YtAlbumFilter.entries.forEach { f ->
                                    AmberChip(
                                        label = f.label,
                                        selected = state.ytAlbumFilter == f,
                                        onClick = { onFilterChange(f) },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = onClearAlbum) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Volver a álbumes",
                                    tint = TextPrimary,
                                )
                            }
                            Column {
                                Text(
                                    album.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOfNotNull(
                                        album.artist.takeIf { it.isNotBlank() },
                                        album.year.takeIf { it.isNotBlank() },
                                        "${state.ytAlbumTracks.size} pistas oficiales".takeIf { !state.isLoadingYtTracks && state.ytAlbumTracks.isNotEmpty() },
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (state.ytAlbumTracks.isNotEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .clip(NmpfsUiDefaults.PillShape)
                                    .clickable(onClick = onToggleAllTracks),
                                shape = NmpfsUiDefaults.PillShape,
                                color = ObsidianSurfaceElevated,
                                border = NmpfsUiDefaults.HairlineBorder,
                            ) {
                                Text(
                                    text = if (state.selectedYtTrackKeys.size == state.ytAlbumTracks.size) "Ninguno" else "Todos",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (state.isLoadingYtTracks || state.isQueueingYtAlbum) {
                item(key = "ytm_loading", contentType = "loading") {
                    ObsidianCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AmberPrimary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (state.isQueueingYtAlbum) "Preparando descarga del álbum oficial…" else "Cargando pistas oficiales de YT Music…",
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (state.selectedYtAlbum == null) {
                val filtered = state.filteredYtAlbums
                if (filtered.isNotEmpty()) {
                    item(key = "ytm_count", contentType = "meta") {
                        Text(
                            text = "${filtered.size} lanzamientos oficiales • toca para ver pistas",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    itemsIndexed(
                        items = filtered,
                        key = { _, a -> a.browseId },
                        contentType = { _, _ -> "ytm_album_row" },
                    ) { _, album ->
                        YtMusicAlbumRow(
                            album = album,
                            busy = state.isQueueingYtAlbum,
                            onOpen = { onOpenAlbum(album) },
                            onQuickDownload = { onQuickDownload(album) },
                        )
                    }
                } else if (!state.isSearchingYtAlbums) {
                    item(key = "ytm_empty", contentType = "empty") {
                        ObsidianCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Verified, contentDescription = null, tint = AmberPrimary, modifier = Modifier.size(18.dp))
                                Text("Álbumes oficiales YT Music", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Encuentra álbumes, EPs y sencillos oficiales de YouTube Music y descarga pistas exactas sin depender de búsquedas aproximadas.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = state.ytAlbumTracks,
                    key = { idx, t -> "${t.stableKey}_$idx" },
                    contentType = { _, _ -> "ytm_track_row" },
                ) { idx, track ->
                    YtMusicTrackRow(
                        track = track,
                        selected = track.stableKey in state.selectedYtTrackKeys,
                        onClick = { onToggleTrack(track.stableKey) },
                        isFirst = idx == 0,
                        isLast = idx == state.ytAlbumTracks.lastIndex,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showBottomCta,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomPadding + 14.dp),
            ) {
                Button(
                    onClick = onDownloadTracks,
                    shape = NmpfsUiDefaults.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberPrimary,
                        contentColor = AmberOnPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Descargar pistas (${state.selectedYtTrackKeys.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun YtMusicAlbumRow(
    album: YtMusicAlbum,
    busy: Boolean,
    onOpen: () -> Unit,
    onQuickDownload: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NmpfsUiDefaults.CardShape)
            .clickable(onClick = onOpen),
        shape = NmpfsUiDefaults.CardShape,
        color = ObsidianSurface,
        border = NmpfsUiDefaults.HairlineBorder,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Album, contentDescription = null, tint = AmberPrimary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    album.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    listOfNotNull(
                        album.releaseType,
                        album.artist.takeIf { it.isNotBlank() },
                        album.year.takeIf { it.isNotBlank() },
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onQuickDownload, enabled = !busy) {
                Icon(
                    Icons.Default.Download,
                    contentDescription = "Descargar álbum completo",
                    tint = AmberPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
    }
}

@Composable
private fun YtMusicTrackRow(
    track: TrackInfo,
    selected: Boolean,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) ObsidianSurfaceElevated else ObsidianSurface,
        border = if (selected) BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.45f)) else null,
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionDot(selected = selected)
                Spacer(Modifier.width(10.dp))
                track.trackNumber?.let { num ->
                    Text(
                        text = "%02d".format(num),
                        style = MaterialTheme.typography.labelMedium,
                        color = AmberPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.width(24.dp),
                    )
                } ?: Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = AmberPrimary.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (track.artist.isNotBlank()) {
                        Text(
                            track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                track.durationMs?.takeIf { it > 0L }?.let { ms ->
                    val s = ms / 1000L
                    Spacer(Modifier.width(8.dp))
                    Text("%d:%02d".format(s / 60L, s % 60L), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
            if (!isLast && !selected) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = 1.dp,
                    color = ObsidianBorder.copy(alpha = 0.6f),
                )
            }
        }
    }
}

@Composable
private fun DiscographyPane(
    state: ExploreUiState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onQueryChange: (String) -> Unit,
    onSearchArtists: () -> Unit,
    onSelectArtist: (ArtistCandidate) -> Unit,
    onClearArtist: () -> Unit,
    onToggleRelease: (String) -> Unit,
    onToggleAll: () -> Unit,
    onDownloadReleases: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 4.dp,
                bottom = if (state.selectedReleaseIds.isNotEmpty()) 12.dp else bottomPadding + 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "artist_input", contentType = "controls") {
                if (state.selectedArtist == null) {
                    OutlinedTextField(
                        value = state.artistQuery,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        shape = NmpfsUiDefaults.PillShape,
                        placeholder = { Text("Nombre del artista…", color = TextSecondary) },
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
                            IconButton(onClick = onSearchArtists, enabled = !state.isLoadingArtists) {
                                if (state.isLoadingArtists) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = AmberPrimary,
                                    )
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Buscar artista", tint = AmberPrimary)
                                }
                            }
                        },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = onClearArtist) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cambiar artista", tint = TextPrimary)
                            }
                            Column {
                                Text(
                                    state.selectedArtist.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${state.releases.size} lanzamientos (${state.selectedArtist.source})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                        if (state.releases.isNotEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .clip(NmpfsUiDefaults.PillShape)
                                    .clickable(onClick = onToggleAll),
                                shape = NmpfsUiDefaults.PillShape,
                                color = ObsidianSurfaceElevated,
                                border = NmpfsUiDefaults.HairlineBorder,
                            ) {
                                Text(
                                    text = if (state.selectedReleaseIds.size == state.releases.size) "Ninguno" else "Todos",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (state.isLoadingDiscography || state.isFetchingAlbumTracks) {
                item(key = "disc_status", contentType = "loading") {
                    ObsidianCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AmberPrimary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(state.discographyStatus.ifBlank { "Cargando…" }, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (state.selectedArtist == null) {
                if (state.artistCandidates.isNotEmpty()) {
                    itemsIndexed(
                        items = state.artistCandidates,
                        key = { _, a -> "${a.source}_${a.id}" },
                        contentType = { _, _ -> "artist_row" },
                    ) { _, artist ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(NmpfsUiDefaults.CardShape)
                                .clickable { onSelectArtist(artist) },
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
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(ObsidianSurfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = AmberPrimary, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artist.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Text(
                                        listOfNotNull(
                                            artist.country.takeIf { it.isNotBlank() },
                                            artist.disambiguation.takeIf { it.isNotBlank() },
                                            artist.source,
                                        ).joinToString(" • "),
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
                } else if (!state.isLoadingArtists) {
                    item(key = "disc_empty", contentType = "empty") {
                        ObsidianCard {
                            Text("Discografía completa", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Indexa álbumes, EPs y sencillos desde MusicBrainz (con respaldo en iTunes).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = state.releases,
                    key = { _, r -> "${r.source}_${r.id}" },
                    contentType = { _, _ -> "release_row" },
                ) { _, release ->
                    ReleaseRow(
                        release = release,
                        selected = release.id in state.selectedReleaseIds,
                        onClick = { onToggleRelease(release.id) },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.selectedReleaseIds.isNotEmpty() && !state.isFetchingAlbumTracks,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomPadding + 14.dp),
            ) {
                Button(
                    onClick = onDownloadReleases,
                    shape = NmpfsUiDefaults.PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberPrimary,
                        contentColor = AmberOnPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Descargar álbumes (${state.selectedReleaseIds.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ReleaseRow(
    release: AlbumRelease,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NmpfsUiDefaults.CardShape)
            .clickable(onClick = onClick),
        shape = NmpfsUiDefaults.CardShape,
        color = if (selected) ObsidianSurfaceElevated else ObsidianSurface,
        border = if (selected) BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.55f)) else NmpfsUiDefaults.HairlineBorder,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionDot(selected = selected)
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(ObsidianSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Album, contentDescription = null, tint = AmberPrimary.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    release.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(release.year.takeIf { it.isNotBlank() }, release.releaseType).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun SelectionDot(selected: Boolean) {
    val bg by animateColorAsState(
        targetValue = if (selected) AmberPrimary else Color.Transparent,
        animationSpec = tween(160),
        label = "selDotBg",
    )
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .drawBehind {
                drawCircle(color = if (selected) bg else ObsidianBorder)
                if (!selected) {
                    drawCircle(color = ObsidianBg, radius = size.minDimension / 2f - 2.dp.toPx())
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = AmberOnPrimary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
