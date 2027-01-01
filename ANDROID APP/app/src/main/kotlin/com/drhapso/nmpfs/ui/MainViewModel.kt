package com.drhapso.nmpfs.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drhapso.nmpfs.BuildConfig
import com.drhapso.nmpfs.NmpfsApp
import com.drhapso.nmpfs.core.AlbumRelease
import com.drhapso.nmpfs.core.AppUpdateInfo
import com.drhapso.nmpfs.core.AppUpdater
import com.drhapso.nmpfs.core.ArtistCandidate
import com.drhapso.nmpfs.core.AudioPlayerState
import com.drhapso.nmpfs.core.CookieExporter
import com.drhapso.nmpfs.core.LibraryFolderSummary
import com.drhapso.nmpfs.core.LibraryMediaItem
import com.drhapso.nmpfs.core.LibraryRepository
import com.drhapso.nmpfs.core.MediaSearchResult
import com.drhapso.nmpfs.core.MetadataResolver
import com.drhapso.nmpfs.core.SearchPlatform
import com.drhapso.nmpfs.core.UpdateUiState
import com.drhapso.nmpfs.core.YtMusicAlbum
import com.drhapso.nmpfs.data.AppSettings
import com.drhapso.nmpfs.data.DoctorReport
import com.drhapso.nmpfs.data.DownloadQueueState
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.data.JobTrackEntry
import com.drhapso.nmpfs.data.TrackInfo
import com.drhapso.nmpfs.service.DownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val input: String = "",
    val isResolving: Boolean = false,
    val resolveStatus: String = "",
    val previewTracks: List<TrackInfo> = emptyList(),
    val artistFilter: String = "",
    val genreFilter: String = "",
    val isLoadingGenres: Boolean = false,
    val sourceLabel: String = "",
    val warning: String? = null,
    val error: String? = null,
    val message: String? = null,
    val showWebView: Boolean = false,
    val isUpdatingYtDlp: Boolean = false,
    val doctorReport: DoctorReport = DoctorReport(),
) {
    val filteredPreviewTracks: List<TrackInfo>
        get() {
            val aTerms = artistFilter.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val gTerms = genreFilter.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            return previewTracks.filter { t ->
                val okArtist = aTerms.isEmpty() || aTerms.any { it in t.artist.lowercase() }
                val okGenre = gTerms.isEmpty() || gTerms.any { term -> t.genres.any { term in it.lowercase() } }
                okArtist && okGenre
            }
        }
}

enum class ExploreTab(val label: String) {
    SEARCH("Buscar"),
    YTMUSIC("YT Music"),
    DISCOGRAPHY("Discografía"),
}

enum class YtAlbumFilter(val label: String) {
    ALL("Todos"),
    ALBUM("Álbum"),
    EP("EP"),
    SINGLE("Single"),
}

data class ExploreUiState(
    val activeTab: ExploreTab = ExploreTab.SEARCH,
    val searchQuery: String = "",
    val selectedPlatform: SearchPlatform = SearchPlatform.ALL,
    val isSearching: Boolean = false,
    val searchResults: List<MediaSearchResult> = emptyList(),
    val selectedSearchIds: Set<String> = emptySet(),
    val ytMusicQuery: String = "",
    val ytAlbumFilter: YtAlbumFilter = YtAlbumFilter.ALL,
    val isSearchingYtAlbums: Boolean = false,
    val ytAlbums: List<YtMusicAlbum> = emptyList(),
    val selectedYtAlbum: YtMusicAlbum? = null,
    val isLoadingYtTracks: Boolean = false,
    val ytAlbumTracks: List<TrackInfo> = emptyList(),
    val selectedYtTrackKeys: Set<String> = emptySet(),
    val isQueueingYtAlbum: Boolean = false,
    val artistQuery: String = "",
    val isLoadingArtists: Boolean = false,
    val artistCandidates: List<ArtistCandidate> = emptyList(),
    val selectedArtist: ArtistCandidate? = null,
    val isLoadingDiscography: Boolean = false,
    val discographyStatus: String = "",
    val releases: List<AlbumRelease> = emptyList(),
    val selectedReleaseIds: Set<String> = emptySet(),
    val isFetchingAlbumTracks: Boolean = false,
) {
    val filteredYtAlbums: List<YtMusicAlbum>
        get() = when (ytAlbumFilter) {
            YtAlbumFilter.ALL -> ytAlbums
            YtAlbumFilter.ALBUM -> ytAlbums.filter { it.releaseType == "Álbum" }
            YtAlbumFilter.EP -> ytAlbums.filter { it.releaseType == "EP" }
            YtAlbumFilter.SINGLE -> ytAlbums.filter { it.releaseType == "Single" }
        }
}

enum class LibraryFilter(val label: String) {
    ALL("Todos"),
    AUDIO("Audio"),
    VIDEO("Video"),
}

data class LibraryUiState(
    val items: List<LibraryMediaItem> = emptyList(),
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val showFolders: Boolean = false,
    val selectedFolderPath: String? = null,
    val isLoading: Boolean = false,
) {
    private val mediaFiltered: List<LibraryMediaItem>
        get() = items.filter { item ->
            val okType = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.AUDIO -> !item.isVideo
                LibraryFilter.VIDEO -> item.isVideo
            }
            okType && LibraryRepository.matchesQuery(item, query)
        }

    val folders: List<LibraryFolderSummary>
        get() = LibraryRepository.buildFolders(mediaFiltered)

    val filteredItems: List<LibraryMediaItem>
        get() = if (selectedFolderPath != null) {
            mediaFiltered.filter { it.folderLabel == selectedFolderPath }
        } else {
            mediaFiltered
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NmpfsApp
    private val container = app.container

    val settings: StateFlow<AppSettings> = container.settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val queueState: StateFlow<DownloadQueueState> = DownloadService.state
    val playerState: StateFlow<AudioPlayerState> = container.audioPlayer.state

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _exploreState = MutableStateFlow(ExploreUiState())
    val exploreState: StateFlow<ExploreUiState> = _exploreState.asStateFlow()

    private val _libraryState = MutableStateFlow(LibraryUiState())
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private var pendingPkceVerifier: String? = null
    private var pendingPkceClientId: String? = null

    init {
        DownloadService.refreshFromDatabase(app)
        refreshDoctor()
        viewModelScope.launch {
            val cfg = container.settingsStore.current()
            val elapsed = System.currentTimeMillis() - cfg.lastUpdateCheckMs
            if (cfg.autoCheckUpdates && elapsed >= AppUpdater.CHECK_COOLDOWN_MS) {
                checkForAppUpdate(manual = false)
            }
        }
    }

    fun onInputChanged(value: String) {
        _uiState.update { it.copy(input = value, error = null) }
    }

    fun onSharedText(text: String) {
        val cleaned = text.trim()
        if (cleaned.isNotEmpty()) {
            _uiState.update { it.copy(input = cleaned, message = "Enlace recibido desde Compartir") }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    fun resolveInput() {
        val raw = _uiState.value.input.trim()
        if (raw.isEmpty()) {
            _uiState.update { it.copy(error = "Pega un enlace de Spotify, YouTube, SoundCloud o escribe una búsqueda.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isResolving = true,
                    resolveStatus = "Resolviendo metadatos...",
                    error = null,
                    warning = null,
                    previewTracks = emptyList(),
                )
            }
            try {
                val cfg = settings.value
                val res = container.metadataResolver.resolve(
                    rawInput = raw,
                    clientId = cfg.spotifyClientId,
                    clientSecret = cfg.spotifyClientSecret,
                    refreshToken = cfg.spotifyRefreshToken,
                    onRefreshTokenRotated = { newRt -> container.settingsStore.saveSpotifyRefreshToken(newRt) },
                    onStatus = { st -> _uiState.update { it.copy(resolveStatus = st) } },
                )
                _uiState.update {
                    it.copy(
                        isResolving = false,
                        resolveStatus = "",
                        previewTracks = res.tracks,
                        sourceLabel = raw,
                        warning = res.warning,
                        error = if (res.tracks.isEmpty()) "No se encontraron pistas para esta entrada." else null,
                    )
                }
            } catch (exc: Exception) {
                _uiState.update {
                    it.copy(
                        isResolving = false,
                        resolveStatus = "",
                        error = "Error al resolver: ${exc.message}",
                    )
                }
            }
        }
    }

    fun resolveBatchUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isResolving = true, resolveStatus = "Leyendo archivo .txt...", error = null) }
            try {
                val lines = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { seq ->
                        seq.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
                    } ?: emptyList()
                }
                if (lines.isEmpty()) {
                    _uiState.update { it.copy(isResolving = false, resolveStatus = "", error = "El archivo está vacío.") }
                    return@launch
                }
                val cfg = settings.value
                val allTracks = mutableListOf<TrackInfo>()
                var warn: String? = null
                lines.forEachIndexed { idx, line ->
                    _uiState.update { it.copy(resolveStatus = "Resolviendo (${idx + 1}/${lines.size})...") }
                    try {
                        val res = container.metadataResolver.resolve(
                            rawInput = line,
                            clientId = cfg.spotifyClientId,
                            clientSecret = cfg.spotifyClientSecret,
                            refreshToken = cfg.spotifyRefreshToken,
                            onRefreshTokenRotated = { rt -> container.settingsStore.saveSpotifyRefreshToken(rt) },
                        )
                        allTracks += res.tracks
                        if (res.warning != null) warn = res.warning
                    } catch (_: Exception) {
                    }
                }
                _uiState.update {
                    it.copy(
                        isResolving = false,
                        resolveStatus = "",
                        previewTracks = allTracks,
                        sourceLabel = "Lote (${lines.size} entradas)",
                        warning = warn,
                        error = if (allTracks.isEmpty()) "No se resolvieron pistas válidas del lote." else null,
                    )
                }
            } catch (exc: Exception) {
                _uiState.update {
                    it.copy(isResolving = false, resolveStatus = "", error = "Error leyendo .txt: ${exc.message}")
                }
            }
        }
    }

    fun startPreviewDownload(onStarted: () -> Unit) {
        val tracks = _uiState.value.filteredPreviewTracks
        if (tracks.isEmpty()) return
        val source = _uiState.value.sourceLabel.ifBlank { "Descarga" }
        enqueueTracks(tracks, source) {
            _uiState.update {
                it.copy(
                    previewTracks = emptyList(),
                    artistFilter = "",
                    genreFilter = "",
                    warning = null,
                    message = "Descarga iniciada en segundo plano.",
                )
            }
            onStarted()
        }
    }

    fun onArtistFilterChange(value: String) {
        _uiState.update { it.copy(artistFilter = value) }
    }

    fun onGenreFilterChange(value: String) {
        _uiState.update { it.copy(genreFilter = value) }
    }

    fun loadGenresForPreview() {
        val tracks = _uiState.value.previewTracks
        if (tracks.isEmpty() || _uiState.value.isLoadingGenres) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingGenres = true, resolveStatus = "Consultando géneros...") }
            val cfg = settings.value
            val enriched = container.metadataResolver.enrichGenres(
                tracks = tracks,
                clientId = cfg.spotifyClientId,
                clientSecret = cfg.spotifyClientSecret,
                refreshToken = cfg.spotifyRefreshToken,
                onStatus = { st -> _uiState.update { it.copy(resolveStatus = st) } },
            )
            val countWithGenres = enriched.count { it.genres.isNotEmpty() }
            _uiState.update {
                it.copy(
                    previewTracks = enriched,
                    isLoadingGenres = false,
                    resolveStatus = "",
                    message = if (countWithGenres > 0) "Géneros cargados para $countWithGenres pistas." else "No se encontraron géneros adicionales.",
                )
            }
        }
    }

    private fun enqueueTracks(tracks: List<TrackInfo>, source: String, onDone: () -> Unit) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val cfg = settings.value
            val skippedMap = withContext(Dispatchers.IO) {
                if (!cfg.skipExisting) emptyMap()
                else buildMap {
                    tracks.forEachIndexed { idx, t ->
                        container.publisher.findExisting(t, cfg)?.let { put(idx, it) }
                    }
                }
            }
            val jobId = withContext(Dispatchers.IO) {
                container.jobDatabase.createJob(source, tracks, skippedMap)
            }
            DownloadService.refreshFromDatabase(app)
            if (skippedMap.size == tracks.size) {
                _uiState.update {
                    it.copy(message = "Todas las pistas (${tracks.size}) ya existían en tu biblioteca.")
                }
                onDone()
                return@launch
            }
            DownloadService.start(app, jobId)
            onDone()
        }
    }

    // --- Explorar: Buscador multiplataforma + Discografía completa ---

    fun setExploreTab(tab: ExploreTab) {
        _exploreState.update { it.copy(activeTab = tab) }
    }

    fun onSearchQueryChange(value: String) {
        _exploreState.update { it.copy(searchQuery = value) }
    }

    fun setSearchPlatform(platform: SearchPlatform) {
        _exploreState.update { it.copy(selectedPlatform = platform) }
    }

    fun runInternalSearch() {
        val q = _exploreState.value.searchQuery.trim()
        if (q.isEmpty()) {
            _uiState.update { it.copy(error = "Escribe una canción, artista o género para buscar.") }
            return
        }
        viewModelScope.launch {
            _exploreState.update { it.copy(isSearching = true, selectedSearchIds = emptySet()) }
            val results = container.mediaSearcher.search(q, _exploreState.value.selectedPlatform, limitPerPlatform = 8)
            _exploreState.update { it.copy(isSearching = false, searchResults = results) }
            if (results.isEmpty()) {
                _uiState.update { it.copy(error = "No se encontraron resultados para '$q'.") }
            }
        }
    }

    fun toggleSearchSelection(id: String) {
        _exploreState.update { st ->
            val updated = if (id in st.selectedSearchIds) st.selectedSearchIds - id else st.selectedSearchIds + id
            st.copy(selectedSearchIds = updated)
        }
    }

    fun downloadSelectedSearchResults(onStarted: () -> Unit) {
        val st = _exploreState.value
        val tracks = st.searchResults.filter { it.id in st.selectedSearchIds }.map { it.toTrackInfo() }
        if (tracks.isEmpty()) return
        enqueueTracks(tracks, "Buscar: ${st.searchQuery}") {
            _exploreState.update { it.copy(selectedSearchIds = emptySet()) }
            _uiState.update { it.copy(message = "Descarga iniciada (${tracks.size} pista(s)).") }
            onStarted()
        }
    }

    // --- Explorar: Álbumes oficiales en YT Music ---

    fun onYtMusicQueryChange(value: String) {
        _exploreState.update { it.copy(ytMusicQuery = value) }
    }

    fun setYtAlbumFilter(filter: YtAlbumFilter) {
        _exploreState.update { it.copy(ytAlbumFilter = filter) }
    }

    fun searchYtMusicAlbums() {
        val q = _exploreState.value.ytMusicQuery.trim()
        if (q.isEmpty()) {
            _uiState.update { it.copy(error = "Escribe un álbum o artista para buscar en YT Music.") }
            return
        }
        viewModelScope.launch {
            _exploreState.update {
                it.copy(
                    isSearchingYtAlbums = true,
                    selectedYtAlbum = null,
                    ytAlbumTracks = emptyList(),
                    selectedYtTrackKeys = emptySet(),
                )
            }
            val albums = container.ytMusicClient.searchOfficialAlbums(q, limit = 20)
            _exploreState.update { it.copy(isSearchingYtAlbums = false, ytAlbums = albums) }
            if (albums.isEmpty()) {
                _uiState.update { it.copy(error = "No se encontraron álbumes oficiales en YT Music para '$q'.") }
            }
        }
    }

    fun openYtMusicAlbum(album: YtMusicAlbum) {
        viewModelScope.launch {
            _exploreState.update {
                it.copy(
                    selectedYtAlbum = album,
                    isLoadingYtTracks = true,
                    ytAlbumTracks = emptyList(),
                    selectedYtTrackKeys = emptySet(),
                )
            }
            val tracks = container.ytMusicClient.fetchAlbumTracks(
                browseId = album.browseId,
                fallbackAlbumTitle = album.title,
                fallbackArtist = album.artist,
                fallbackCover = album.coverUrl,
            )
            _exploreState.update {
                it.copy(
                    isLoadingYtTracks = false,
                    ytAlbumTracks = tracks,
                    selectedYtTrackKeys = tracks.map { t -> t.stableKey }.toSet(),
                )
            }
            if (tracks.isEmpty()) {
                _uiState.update { it.copy(error = "No se pudieron cargar las pistas de '${album.title}'.") }
            }
        }
    }

    fun clearSelectedYtAlbum() {
        _exploreState.update {
            it.copy(
                selectedYtAlbum = null,
                ytAlbumTracks = emptyList(),
                selectedYtTrackKeys = emptySet(),
            )
        }
    }

    fun toggleYtAlbumTrack(key: String) {
        _exploreState.update { st ->
            val updated = if (key in st.selectedYtTrackKeys) st.selectedYtTrackKeys - key else st.selectedYtTrackKeys + key
            st.copy(selectedYtTrackKeys = updated)
        }
    }

    fun toggleAllYtAlbumTracks() {
        _exploreState.update { st ->
            val all = if (st.selectedYtTrackKeys.size == st.ytAlbumTracks.size) emptySet()
            else st.ytAlbumTracks.map { it.stableKey }.toSet()
            st.copy(selectedYtTrackKeys = all)
        }
    }

    fun downloadSelectedYtAlbumTracks(onStarted: () -> Unit) {
        val st = _exploreState.value
        val album = st.selectedYtAlbum ?: return
        val chosen = st.ytAlbumTracks.filter { it.stableKey in st.selectedYtTrackKeys }
        if (chosen.isEmpty()) return
        enqueueTracks(chosen, "YT Music: ${album.title}") {
            _exploreState.update { it.copy(selectedYtTrackKeys = emptySet()) }
            _uiState.update { it.copy(message = "Cola iniciada con ${chosen.size} pistas oficiales de '${album.title}'.") }
            onStarted()
        }
    }

    fun quickDownloadYtAlbum(album: YtMusicAlbum, onStarted: () -> Unit) {
        if (_exploreState.value.isQueueingYtAlbum) return
        viewModelScope.launch {
            _exploreState.update { it.copy(isQueueingYtAlbum = true) }
            val tracks = container.ytMusicClient.fetchAlbumTracks(
                browseId = album.browseId,
                fallbackAlbumTitle = album.title,
                fallbackArtist = album.artist,
                fallbackCover = album.coverUrl,
            )
            _exploreState.update { it.copy(isQueueingYtAlbum = false) }
            if (tracks.isEmpty()) {
                _uiState.update { it.copy(error = "No se pudieron cargar las pistas de '${album.title}'.") }
                return@launch
            }
            enqueueTracks(tracks, "YT Music: ${album.title}") {
                _uiState.update { it.copy(message = "Descargando álbum '${album.title}' (${tracks.size} pistas oficiales).") }
                onStarted()
            }
        }
    }

    fun onArtistQueryChange(value: String) {
        _exploreState.update { it.copy(artistQuery = value) }
    }

    fun searchArtistsForDiscography() {
        val q = _exploreState.value.artistQuery.trim()
        if (q.isEmpty()) {
            _uiState.update { it.copy(error = "Escribe el nombre de un artista.") }
            return
        }
        viewModelScope.launch {
            _exploreState.update {
                it.copy(
                    isLoadingArtists = true,
                    artistCandidates = emptyList(),
                    selectedArtist = null,
                    releases = emptyList(),
                    selectedReleaseIds = emptySet(),
                )
            }
            val artists = container.discographyIndexer.searchArtists(q)
            _exploreState.update { it.copy(isLoadingArtists = false, artistCandidates = artists) }
            if (artists.isEmpty()) {
                _uiState.update { it.copy(error = "No se encontró el artista '$q'.") }
            }
        }
    }

    fun selectArtist(artist: ArtistCandidate) {
        viewModelScope.launch {
            _exploreState.update {
                it.copy(
                    selectedArtist = artist,
                    isLoadingDiscography = true,
                    discographyStatus = "Indexando discografía de ${artist.name}…",
                    releases = emptyList(),
                    selectedReleaseIds = emptySet(),
                )
            }
            val releases = container.discographyIndexer.fetchDiscography(artist) { msg ->
                _exploreState.update { it.copy(discographyStatus = msg) }
            }
            _exploreState.update {
                it.copy(
                    isLoadingDiscography = false,
                    discographyStatus = "",
                    releases = releases,
                )
            }
            if (releases.isEmpty()) {
                _uiState.update { it.copy(error = "No se encontraron lanzamientos para ${artist.name}.") }
            }
        }
    }

    fun clearSelectedArtist() {
        _exploreState.update {
            it.copy(selectedArtist = null, releases = emptyList(), selectedReleaseIds = emptySet())
        }
    }

    fun toggleReleaseSelection(id: String) {
        _exploreState.update { st ->
            val updated = if (id in st.selectedReleaseIds) st.selectedReleaseIds - id else st.selectedReleaseIds + id
            st.copy(selectedReleaseIds = updated)
        }
    }

    fun selectAllReleases() {
        _exploreState.update { st ->
            val all = if (st.selectedReleaseIds.size == st.releases.size) emptySet()
            else st.releases.map { it.id }.toSet()
            st.copy(selectedReleaseIds = all)
        }
    }

    fun downloadSelectedReleases(onStarted: () -> Unit) {
        val st = _exploreState.value
        val artist = st.selectedArtist ?: return
        val chosen = st.releases.filter { it.id in st.selectedReleaseIds }
        if (chosen.isEmpty()) return
        viewModelScope.launch {
            _exploreState.update { it.copy(isFetchingAlbumTracks = true, discographyStatus = "Cargando pistas…") }
            val allTracks = mutableListOf<TrackInfo>()
            chosen.forEachIndexed { idx, rel ->
                _exploreState.update {
                    it.copy(discographyStatus = "Cargando (${idx + 1}/${chosen.size}): ${rel.title}")
                }
                allTracks += container.discographyIndexer.fetchAlbumTracks(artist.name, rel)
            }
            _exploreState.update { it.copy(isFetchingAlbumTracks = false, discographyStatus = "") }
            if (allTracks.isEmpty()) {
                _uiState.update { it.copy(error = "No se encontraron pistas en los lanzamientos elegidos.") }
                return@launch
            }
            enqueueTracks(allTracks, "Discografía: ${artist.name}") {
                _exploreState.update { it.copy(selectedReleaseIds = emptySet()) }
                _uiState.update { it.copy(message = "Cola iniciada con ${allTracks.size} pistas de ${artist.name}.") }
                onStarted()
            }
        }
    }

    fun cancelQueue() {
        DownloadService.cancel(app)
    }

    fun retryFailedOrPending() {
        val jobId = queueState.value.jobId
        if (jobId.isBlank() || queueState.value.isRunning) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.jobDatabase.resetFailedAndPending(jobId)
            }
            DownloadService.refreshFromDatabase(app)
            DownloadService.start(app, jobId)
        }
    }

    fun clearQueue() {
        val jobId = queueState.value.jobId
        if (jobId.isBlank() || queueState.value.isRunning) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.jobDatabase.clearJob(jobId)
            }
            DownloadService.refreshFromDatabase(app)
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            container.settingsStore.update(transform)
            refreshDoctor()
        }
    }

    fun updateAudioFormat(raw: String): Boolean {
        val clean = raw.trim().lowercase()
        if (!FormatDefaults.isValidAudioFormat(clean)) {
            _uiState.update {
                it.copy(error = "Formato de audio inválido: '$raw'. Válidos: ${FormatDefaults.audioFormats.joinToString()}")
            }
            return false
        }
        updateSettings { it.copy(audioFormat = clean) }
        return true
    }

    fun updateAudioQuality(raw: String): Boolean {
        val clean = raw.trim()
        if (!FormatDefaults.isValidAudioQuality(clean)) {
            _uiState.update { it.copy(error = "Calidad inválida: '$raw'. Usa 0-10 o bitrate como 192K, 320K.") }
            return false
        }
        updateSettings { it.copy(audioQuality = clean) }
        return true
    }

    fun updateVideoFormat(raw: String): Boolean {
        val clean = raw.trim().lowercase()
        if (!FormatDefaults.isValidVideoFormat(clean)) {
            _uiState.update {
                it.copy(error = "Formato de video inválido: '$raw'. Válidos: ${FormatDefaults.ytDlpVideoFormats.joinToString()}")
            }
            return false
        }
        updateSettings { it.copy(videoFormat = clean) }
        return true
    }

    fun openCookieWebView() {
        _uiState.update { it.copy(showWebView = true) }
    }

    fun closeCookieWebView() {
        _uiState.update { it.copy(showWebView = false) }
    }

    fun exportCookiesFromWebView() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                CookieExporter.exportToNetscapeFile(container.downloadEngine.cookiesFile)
            }
            if (count > 0) {
                container.settingsStore.update { it.copy(useCookiesFile = true) }
                _uiState.update {
                    it.copy(
                        showWebView = false,
                        message = "Se guardaron $count cookies y se activó el archivo cookies.txt.",
                    )
                }
            } else {
                _uiState.update {
                    it.copy(error = "No se encontraron cookies. Inicia sesión primero en la página antes de guardar.")
                }
            }
            refreshDoctor()
        }
    }

    fun importCookiesFile(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        container.downloadEngine.cookiesFile.outputStream().use { out ->
                            input.copyTo(out)
                        }
                    } ?: throw IllegalStateException("No se pudo abrir el archivo.")
                }
                container.settingsStore.update { it.copy(useCookiesFile = true) }
                _uiState.update { it.copy(message = "Archivo cookies.txt importado y activado.") }
                refreshDoctor()
            } catch (exc: Exception) {
                _uiState.update { it.copy(error = "Error importando cookies.txt: ${exc.message}") }
            }
        }
    }

    fun clearCookies() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.downloadEngine.cookiesFile.delete()
                CookieExporter.clearWebViewCookies()
            }
            container.settingsStore.update { it.copy(useCookiesFile = false) }
            _uiState.update { it.copy(message = "Cookies eliminadas.") }
            refreshDoctor()
        }
    }

    fun startSpotifyOAuth(context: Context) {
        val cid = settings.value.spotifyClientId.trim()
        if (cid.isEmpty()) {
            _uiState.update { it.copy(error = "Ingresa primero tu Spotify Client ID.") }
            return
        }
        val (authUrl, verifier) = MetadataResolver.buildPkceAuth(cid)
        pendingPkceVerifier = verifier
        pendingPkceClientId = cid
        val customTabs = CustomTabsIntent.Builder().build()
        customTabs.launchUrl(context, Uri.parse(authUrl))
    }

    fun handleSpotifyCallback(uri: Uri) {
        val code = uri.getQueryParameter("code")
        val err = uri.getQueryParameter("error")
        if (err != null) {
            _uiState.update { it.copy(error = "Spotify OAuth cancelado: $err") }
            return
        }
        val verifier = pendingPkceVerifier
        val clientId = pendingPkceClientId ?: settings.value.spotifyClientId.trim()
        if (code.isNullOrBlank() || verifier.isNullOrBlank() || clientId.isBlank()) {
            _uiState.update { it.copy(error = "Callback OAuth incompleto. Intenta iniciar sesión de nuevo.") }
            return
        }
        viewModelScope.launch {
            try {
                val rt = container.metadataResolver.exchangePkceCode(clientId, code, verifier)
                container.settingsStore.saveSpotifyRefreshToken(rt)
                pendingPkceVerifier = null
                _uiState.update { it.copy(message = "Sesión de Spotify vinculada correctamente.") }
                refreshDoctor()
            } catch (exc: Exception) {
                _uiState.update { it.copy(error = "Error intercambiando token Spotify: ${exc.message}") }
            }
        }
    }

    fun refreshDoctor() {
        viewModelScope.launch {
            val report = container.downloadEngine.buildDoctorReport(settings.value)
            _uiState.update { it.copy(doctorReport = report) }
        }
    }

    fun updateYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingYtDlp = true, error = null) }
            try {
                val status = container.downloadEngine.updateYoutubeDL()
                refreshDoctor()
                _uiState.update {
                    it.copy(isUpdatingYtDlp = false, message = "yt-dlp actualizado ($status).")
                }
            } catch (exc: Exception) {
                _uiState.update {
                    it.copy(isUpdatingYtDlp = false, error = "Error actualizando yt-dlp: ${exc.message}")
                }
            }
        }
    }

    fun requestBatteryExemption(context: Context) {
        val pm = context.getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } else {
            _uiState.update { it.copy(message = "La app ya está exenta de optimización de batería.") }
        }
    }

    // --- Actualizaciones automáticas (GitHub Releases + espejo Telegram) ---

    fun checkForAppUpdate(manual: Boolean = true) {
        val currentState = _updateState.value
        if (currentState is UpdateUiState.Checking || currentState is UpdateUiState.Downloading) return
        viewModelScope.launch {
            if (manual) _updateState.value = UpdateUiState.Checking
            try {
                val cfg = container.settingsStore.current()
                val manifestUrl = cfg.updateManifestUrl.ifBlank { AppUpdater.DEFAULT_MANIFEST_URL }
                val latest = container.appUpdater.fetchLatestManifest(manifestUrl)
                container.settingsStore.update { it.copy(lastUpdateCheckMs = System.currentTimeMillis()) }
                if (latest.versionCode > BuildConfig.VERSION_CODE) {
                    _updateState.value = UpdateUiState.Available(latest)
                } else if (manual) {
                    _updateState.value = UpdateUiState.UpToDate(BuildConfig.VERSION_NAME)
                    _uiState.update { it.copy(message = "Ya tienes la última versión (v${BuildConfig.VERSION_NAME}).") }
                }
            } catch (exc: Exception) {
                if (manual) {
                    _updateState.value = UpdateUiState.Error(exc.message ?: "No se pudo verificar actualizaciones.")
                    _uiState.update { it.copy(error = exc.message ?: "No se pudo verificar actualizaciones.") }
                }
            }
        }
    }

    fun startAppUpdateDownload(info: AppUpdateInfo) {
        if (_updateState.value is UpdateUiState.Downloading) return
        if (info.apkUrl.isBlank()) {
            // If manifest only contains Telegram link (no direct GitHub Release APK yet), open Telegram
            if (info.telegramUrl.isNotBlank()) {
                container.appUpdater.openExternalUrl(info.telegramUrl)
            } else {
                _updateState.value = UpdateUiState.Error("No hay enlace de descarga disponible para esta versión.", info)
            }
            return
        }
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading(info, 0f, 0.0, 0.0)
            try {
                val apkFile = container.appUpdater.downloadApk(info) { progress, downloadedMb, totalMb ->
                    _updateState.value = UpdateUiState.Downloading(info, progress, downloadedMb, totalMb)
                }
                _updateState.value = UpdateUiState.ReadyToInstall(info, apkFile)
                installReadyUpdate()
            } catch (exc: Exception) {
                _updateState.value = UpdateUiState.Error(
                    message = exc.message ?: "Error al descargar la actualización.",
                    info = info,
                )
            }
        }
    }

    fun installReadyUpdate() {
        val ready = _updateState.value as? UpdateUiState.ReadyToInstall ?: return
        if (!container.appUpdater.canInstallPackages()) {
            _uiState.update {
                it.copy(message = "Permite instalar apps desde NMPFS y vuelve a pulsar Instalar.")
            }
            container.appUpdater.openInstallPermissionSettings()
            return
        }
        try {
            container.appUpdater.launchInstaller(ready.apkFile)
        } catch (exc: Exception) {
            _updateState.value = UpdateUiState.Error("No se pudo abrir el instalador: ${exc.message}", ready.info)
        }
    }

    fun openUpdateUrl(url: String) {
        try {
            container.appUpdater.openExternalUrl(url)
        } catch (exc: Exception) {
            _uiState.update { it.copy(error = "No se pudo abrir el enlace: ${exc.message}") }
        }
    }

    fun dismissUpdateDialog() {
        val st = _updateState.value
        if (st is UpdateUiState.Downloading) return
        _updateState.value = UpdateUiState.Idle
    }

    // --- Biblioteca local y reproductor integrado ---

    fun refreshLibrary() {
        viewModelScope.launch {
            _libraryState.update { it.copy(isLoading = true) }
            val loaded = container.libraryRepository.loadAll()
            _libraryState.update { it.copy(items = loaded, isLoading = false) }
        }
    }

    fun onLibraryQueryChange(value: String) {
        _libraryState.update { it.copy(query = value) }
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryState.update { it.copy(filter = filter) }
    }

    fun setLibraryFoldersMode(enabled: Boolean) {
        _libraryState.update { it.copy(showFolders = enabled) }
    }

    fun selectLibraryFolder(path: String?) {
        _libraryState.update { it.copy(selectedFolderPath = path) }
    }

    fun playLibraryItem(item: LibraryMediaItem, queue: List<LibraryMediaItem>) {
        if (item.isVideo) {
            openLibraryExternal(item)
            return
        }
        val idx = queue.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        container.audioPlayer.playQueue(queue, idx)
    }

    fun playQueueEntry(entry: JobTrackEntry) {
        val outPath = entry.outputPath
        if (outPath.isBlank()) return
        viewModelScope.launch {
            var currentItems = _libraryState.value.items
            var match = container.libraryRepository.findMatchForOutputPath(outPath, currentItems)
            if (match == null) {
                currentItems = container.libraryRepository.loadAll()
                _libraryState.update { it.copy(items = currentItems) }
                match = container.libraryRepository.findMatchForOutputPath(outPath, currentItems)
            }
            if (match == null) {
                _uiState.update { it.copy(error = "No se encontró el archivo en la biblioteca ($outPath).") }
                return@launch
            }
            if (match.isVideo) {
                openLibraryExternal(match)
            } else {
                container.audioPlayer.playSingle(match)
            }
        }
    }

    fun openLibraryExternal(item: LibraryMediaItem) {
        container.libraryRepository.openExternal(item).onFailure { exc ->
            _uiState.update { it.copy(error = "No hay app para abrir '${item.displayName}': ${exc.message}") }
        }
    }

    fun openDownloadFolder(relativePath: String = "Music/NMPFS") {
        container.libraryRepository.openDownloadFolder(relativePath)
            .onFailure {
                _uiState.update {
                    it.copy(message = "Carpeta de descargas: $relativePath (no se encontró explorador compatible).")
                }
            }
    }

    fun togglePlayPause() = container.audioPlayer.togglePlayPause()
    fun seekPlayer(positionMs: Long) = container.audioPlayer.seekTo(positionMs)
    fun playerNext() = container.audioPlayer.next()
    fun playerPrev() = container.audioPlayer.previous()
    fun closePlayer() = container.audioPlayer.stopAndClose()
}
