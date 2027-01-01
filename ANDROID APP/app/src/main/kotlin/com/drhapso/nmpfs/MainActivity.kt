package com.drhapso.nmpfs

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drhapso.nmpfs.core.UpdateUiState
import com.drhapso.nmpfs.ui.MainViewModel
import com.drhapso.nmpfs.ui.components.MiniPlayerBar
import com.drhapso.nmpfs.ui.components.ObsidianBottomBar
import com.drhapso.nmpfs.ui.components.NmpfsUiDefaults
import com.drhapso.nmpfs.ui.screens.CookieWebViewScreen
import com.drhapso.nmpfs.ui.screens.ExploreScreen
import com.drhapso.nmpfs.ui.screens.HomeScreen
import com.drhapso.nmpfs.ui.screens.LibraryScreen
import com.drhapso.nmpfs.ui.screens.QueueScreen
import com.drhapso.nmpfs.ui.screens.SettingsScreen
import com.drhapso.nmpfs.ui.theme.AmberOnPrimary
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.NMPFSTheme
import com.drhapso.nmpfs.ui.theme.ObsidianBg
import com.drhapso.nmpfs.ui.theme.ObsidianSurface
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.ObsidianTrackBg
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* opcional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            NMPFSTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val exploreState by viewModel.exploreState.collectAsStateWithLifecycle()
                val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
                val playerState by viewModel.playerState.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val queueState by viewModel.queueState.collectAsStateWithLifecycle()
                val updateState by viewModel.updateState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                var selectedTab by remember { mutableIntStateOf(0) }
                var showSplash by rememberSaveable { mutableStateOf(true) }

                LaunchedEffect(Unit) {
                    if (showSplash) {
                        delay(700L)
                        showSplash = false
                    }
                }

                LaunchedEffect(uiState.message, uiState.error, playerState.error) {
                    val text = uiState.error ?: playerState.error ?: uiState.message
                    if (!text.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(text)
                        viewModel.clearMessage()
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (uiState.showWebView) {
                        CookieWebViewScreen(
                            onSaveCookies = viewModel::exportCookiesFromWebView,
                            onClose = viewModel::closeCookieWebView,
                        )
                    } else {
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = ObsidianBg,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                Column(modifier = Modifier.background(ObsidianBg)) {
                                    AnimatedVisibility(
                                        visible = playerState.currentItem != null,
                                        enter = fadeIn(tween(180)),
                                        exit = fadeOut(tween(160)),
                                    ) {
                                        MiniPlayerBar(
                                            state = playerState,
                                            onTogglePlay = viewModel::togglePlayPause,
                                            onSeek = viewModel::seekPlayer,
                                            onPrev = viewModel::playerPrev,
                                            onNext = viewModel::playerNext,
                                            onClose = viewModel::closePlayer,
                                        )
                                    }
                                    ObsidianBottomBar(
                                        selectedTab = selectedTab,
                                        queueBadgeCount = if (queueState.isRunning) queueState.pendingCount else queueState.failedCount,
                                        queueIsRunning = queueState.isRunning,
                                        onTabSelected = { selectedTab = it },
                                    )
                                }
                            },
                        ) { innerPadding ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                AnimatedContent(
                                    targetState = selectedTab,
                                    transitionSpec = {
                                        val direction = if (targetState > initialState) 1 else -1
                                        (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 14 * direction }) togetherWith
                                            (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 14 * direction })
                                    },
                                    label = "mainTabTransition",
                                ) { targetTab ->
                                    when (targetTab) {
                                        0 -> HomeScreen(
                                            uiState = uiState,
                                            settings = settings,
                                            contentPadding = innerPadding,
                                            onInputChange = viewModel::onInputChanged,
                                            onResolve = viewModel::resolveInput,
                                            onBatchPicked = viewModel::resolveBatchUri,
                                            onModeChange = { mode -> viewModel.updateSettings { it.copy(mediaMode = mode) } },
                                            onSkipExistingChange = { skip -> viewModel.updateSettings { it.copy(skipExisting = skip) } },
                                            onArtistFilterChange = viewModel::onArtistFilterChange,
                                            onGenreFilterChange = viewModel::onGenreFilterChange,
                                            onLoadGenres = viewModel::loadGenresForPreview,
                                            onStartDownload = { viewModel.startPreviewDownload { selectedTab = 3 } },
                                            onOpenDoctor = { selectedTab = 4 },
                                        )
                                        1 -> ExploreScreen(
                                            state = exploreState,
                                            settings = settings,
                                            contentPadding = innerPadding,
                                            onTabChange = viewModel::setExploreTab,
                                            onModeChange = { mode -> viewModel.updateSettings { it.copy(mediaMode = mode) } },
                                            onUpdateSettings = viewModel::updateSettings,
                                            onAudioFormatSave = viewModel::updateAudioFormat,
                                            onAudioQualitySave = viewModel::updateAudioQuality,
                                            onVideoFormatSave = viewModel::updateVideoFormat,
                                            onSearchQueryChange = viewModel::onSearchQueryChange,
                                            onPlatformChange = viewModel::setSearchPlatform,
                                            onRunSearch = viewModel::runInternalSearch,
                                            onToggleSearchItem = viewModel::toggleSearchSelection,
                                            onDownloadSearchSelection = { viewModel.downloadSelectedSearchResults { selectedTab = 3 } },
                                            onYtMusicQueryChange = viewModel::onYtMusicQueryChange,
                                            onYtAlbumFilterChange = viewModel::setYtAlbumFilter,
                                            onSearchYtAlbums = viewModel::searchYtMusicAlbums,
                                            onOpenYtAlbum = viewModel::openYtMusicAlbum,
                                            onClearYtAlbum = viewModel::clearSelectedYtAlbum,
                                            onToggleYtTrack = viewModel::toggleYtAlbumTrack,
                                            onToggleAllYtTracks = viewModel::toggleAllYtAlbumTracks,
                                            onDownloadYtTracks = { viewModel.downloadSelectedYtAlbumTracks { selectedTab = 3 } },
                                            onQuickDownloadYtAlbum = { album -> viewModel.quickDownloadYtAlbum(album) { selectedTab = 3 } },
                                            onArtistQueryChange = viewModel::onArtistQueryChange,
                                            onSearchArtists = viewModel::searchArtistsForDiscography,
                                            onSelectArtist = viewModel::selectArtist,
                                            onClearArtist = viewModel::clearSelectedArtist,
                                            onToggleRelease = viewModel::toggleReleaseSelection,
                                            onSelectAllReleases = viewModel::selectAllReleases,
                                            onDownloadReleases = { viewModel.downloadSelectedReleases { selectedTab = 3 } },
                                        )
                                        2 -> LibraryScreen(
                                            state = libraryState,
                                            playerState = playerState,
                                            contentPadding = innerPadding,
                                            onRefresh = viewModel::refreshLibrary,
                                            onQueryChange = viewModel::onLibraryQueryChange,
                                            onFilterChange = viewModel::setLibraryFilter,
                                            onToggleFoldersMode = viewModel::setLibraryFoldersMode,
                                            onSelectFolder = viewModel::selectLibraryFolder,
                                            onPlayItem = viewModel::playLibraryItem,
                                            onOpenExternal = viewModel::openLibraryExternal,
                                            onOpenFolder = viewModel::openDownloadFolder,
                                        )
                                        3 -> QueueScreen(
                                            queueState = queueState,
                                            contentPadding = innerPadding,
                                            onCancel = viewModel::cancelQueue,
                                            onRetry = viewModel::retryFailedOrPending,
                                            onClear = viewModel::clearQueue,
                                            onOpenLibrary = { selectedTab = 2 },
                                            onPlayEntry = viewModel::playQueueEntry,
                                        )
                                        else -> SettingsScreen(
                                            settings = settings,
                                            doctorReport = uiState.doctorReport,
                                            updateState = updateState,
                                            isUpdatingYtDlp = uiState.isUpdatingYtDlp,
                                            contentPadding = innerPadding,
                                            onUpdateSettings = viewModel::updateSettings,
                                            onAudioFormatSave = viewModel::updateAudioFormat,
                                            onAudioQualitySave = viewModel::updateAudioQuality,
                                            onVideoFormatSave = viewModel::updateVideoFormat,
                                            onOpenCookieWebView = viewModel::openCookieWebView,
                                            onImportCookies = viewModel::importCookiesFile,
                                            onClearCookies = viewModel::clearCookies,
                                            onSpotifyOAuth = viewModel::startSpotifyOAuth,
                                            onRefreshDoctor = viewModel::refreshDoctor,
                                            onUpdateYtDlp = viewModel::updateYtDlp,
                                            onCheckAppUpdate = { viewModel.checkForAppUpdate(manual = true) },
                                            onBatteryExemption = viewModel::requestBatteryExemption,
                                        )
                                    }
                                }
                                StatusBarProtection(modifier = Modifier.align(Alignment.TopCenter))
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showSplash,
                        exit = fadeOut(tween(300)) + scaleOut(tween(300), targetScale = 1.04f),
                        label = "nmpfsSplashExit",
                    ) {
                        NmpfsSplashOverlay()
                    }

                    AppUpdateDialog(
                        updateState = updateState,
                        onDownload = viewModel::startAppUpdateDownload,
                        onInstall = viewModel::installReadyUpdate,
                        onOpenTelegram = viewModel::openUpdateUrl,
                        onDismiss = viewModel::dismissUpdateDialog,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.let(viewModel::onSharedText)
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data
                if (uri?.scheme == "nmpfs" && uri.host == "callback") {
                    viewModel.handleSpotifyCallback(uri)
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun AppUpdateDialog(
    updateState: UpdateUiState,
    onDownload: (com.drhapso.nmpfs.core.AppUpdateInfo) -> Unit,
    onInstall: () -> Unit,
    onOpenTelegram: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val info = when (updateState) {
        is UpdateUiState.Available -> updateState.info
        is UpdateUiState.Downloading -> updateState.info
        is UpdateUiState.ReadyToInstall -> updateState.info
        is UpdateUiState.Error -> updateState.info
        else -> null
    } ?: return

    AlertDialog(
        onDismissRequest = { if (updateState !is UpdateUiState.Downloading) onDismiss() },
        containerColor = ObsidianSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Actualización disponible", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Surface(
                    shape = NmpfsUiDefaults.PillShape,
                    color = AmberPrimary.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = "v${info.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (info.changelog.isNotBlank()) {
                    Text(info.changelog, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
                if (info.selectedAbi.isNotBlank()) {
                    Text(
                        text = "Paquete: ${info.selectedAbi}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                when (updateState) {
                    is UpdateUiState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (updateState.totalMb > 0.0) {
                                LinearProgressIndicator(
                                    progress = { updateState.progress },
                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                    color = AmberPrimary,
                                    trackColor = ObsidianTrackBg,
                                )
                                Text(
                                    text = "%.1f / %.1f MB (%d%%)".format(
                                        updateState.downloadedMb,
                                        updateState.totalMb,
                                        (updateState.progress * 100f).toInt(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                    color = AmberPrimary,
                                    trackColor = ObsidianTrackBg,
                                )
                                Text(
                                    text = "Descargando %.1f MB…".format(updateState.downloadedMb),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                    is UpdateUiState.ReadyToInstall -> {
                        Text(
                            text = "Descarga verificada y lista para instalar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberPrimary,
                        )
                    }
                    is UpdateUiState.Error -> {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = ComposeColor(0xFFF87171),
                        )
                    }
                    else -> Unit
                }
                if (info.telegramUrl.isNotBlank() && updateState !is UpdateUiState.Downloading) {
                    OutlinedButton(
                        onClick = { onOpenTelegram(info.telegramUrl) },
                        shape = NmpfsUiDefaults.PillShape,
                        border = NmpfsUiDefaults.HairlineBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Ver copia en Telegram", color = TextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            when (updateState) {
                is UpdateUiState.ReadyToInstall -> {
                    Button(
                        onClick = onInstall,
                        shape = NmpfsUiDefaults.PillShape,
                        colors = ButtonDefaults.buttonColors(containerColor = AmberPrimary, contentColor = AmberOnPrimary),
                    ) { Text("Instalar", fontWeight = FontWeight.Bold) }
                }
                is UpdateUiState.Downloading -> Unit
                else -> {
                    Button(
                        onClick = { onDownload(info) },
                        shape = NmpfsUiDefaults.PillShape,
                        colors = ButtonDefaults.buttonColors(containerColor = AmberPrimary, contentColor = AmberOnPrimary),
                    ) { Text(if (info.apkUrl.isNotBlank()) "Actualizar" else "Abrir Telegram", fontWeight = FontWeight.Bold) }
                }
            }
        },
        dismissButton = {
            if (updateState !is UpdateUiState.Downloading) {
                TextButton(onClick = onDismiss) {
                    Text("Más tarde", color = TextSecondary)
                }
            }
        },
    )
}

@Composable
private fun NmpfsSplashOverlay() {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val transition = updateTransition(targetState = revealed, label = "splashReveal")
    val emblemScale by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 480, easing = FastOutSlowInEasing) },
        label = "splashEmblemScale",
    ) { isRevealed -> if (isRevealed) 1f else 0.9f }
    val contentAlpha by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 420, easing = FastOutSlowInEasing) },
        label = "splashContentAlpha",
    ) { isRevealed -> if (isRevealed) 1f else 0f }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to ComposeColor(0xFF090612),
                    0.55f to ComposeColor(0xFF0D0819),
                    1f to ComposeColor(0xFF090612),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                alpha = contentAlpha
                scaleX = emblemScale
                scaleY = emblemScale
            },
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_synthwave),
                contentDescription = "NMPFS",
                modifier = Modifier.size(168.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "NMPFS",
                color = ComposeColor(0xFFF8FAFC),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 6.sp,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(2.dp)
                    .background(
                        brush = Brush.horizontalGradient(
                            0f to ComposeColor(0xFF22D3EE),
                            0.5f to ComposeColor(0xFFEC4899),
                            1f to ComposeColor(0xFFF59E0B),
                        ),
                        shape = RoundedCornerShape(999.dp),
                    )
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "DESCARGAS SIN LÍMITES",
                color = ComposeColor(0xFF94A3B8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.4.sp,
            )
        }
    }
}

@Composable
private fun StatusBarProtection(modifier: Modifier = Modifier) {
    val topHeight = with(LocalDensity.current) {
        (WindowInsets.statusBars.getTop(this) * 1.4f).toDp()
    }
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(topHeight)
            .background(
                brush = Brush.verticalGradient(
                    0f to ObsidianBg,
                    0.72f to ObsidianBg,
                    1f to ComposeColor.Transparent,
                )
            )
    )
}
