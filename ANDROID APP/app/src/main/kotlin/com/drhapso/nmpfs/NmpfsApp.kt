package com.drhapso.nmpfs

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.drhapso.nmpfs.core.AppUpdater
import com.drhapso.nmpfs.core.AudioPlayerManager
import com.drhapso.nmpfs.core.DiscographyIndexer
import com.drhapso.nmpfs.core.DownloadEngine
import com.drhapso.nmpfs.core.LibraryRepository
import com.drhapso.nmpfs.core.MediaSearcher
import com.drhapso.nmpfs.core.MediaStorePublisher
import com.drhapso.nmpfs.core.MetadataResolver
import com.drhapso.nmpfs.core.YtMusicClient
import com.drhapso.nmpfs.data.JobDatabase
import com.drhapso.nmpfs.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(app: Application) {
    val settingsStore = SettingsStore(app)
    val jobDatabase = JobDatabase(app)
    val ytMusicClient = YtMusicClient()
    val metadataResolver = MetadataResolver(ytMusicClient)
    val publisher = MediaStorePublisher(app)
    val downloadEngine = DownloadEngine(app, publisher)
    val mediaSearcher = MediaSearcher(downloadEngine, ytMusicClient)
    val discographyIndexer = DiscographyIndexer()
    val appUpdater = AppUpdater(app)
    val libraryRepository = LibraryRepository(app)
    val audioPlayer = AudioPlayerManager(app)
}

class NmpfsApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannel()
        appScope.launch {
            container.downloadEngine.initialize()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                getString(R.string.notif_channel_downloads),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_downloads_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "nmpfs_downloads"
    }
}
