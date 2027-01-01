package com.drhapso.nmpfs.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.drhapso.nmpfs.MainActivity
import com.drhapso.nmpfs.NmpfsApp
import com.drhapso.nmpfs.data.DownloadQueueState
import com.drhapso.nmpfs.data.JobTrackEntry
import com.drhapso.nmpfs.data.TrackStatus
import com.drhapso.nmpfs.data.isSystemicError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private val activeProcessIds = ConcurrentHashMap.newKeySet<String>()
    private var wakeLock: PowerManager.WakeLock? = null

    private val app get() = application as NmpfsApp
    private val container get() = app.container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelActiveJob()
                return START_NOT_STICKY
            }
            ACTION_START_JOB -> {
                val jobId = intent.getStringExtra(EXTRA_JOB_ID) ?: return START_NOT_STICKY
                startJob(jobId)
            }
        }
        return START_NOT_STICKY
    }

    private fun startJob(jobId: String) {
        if (activeJob?.isActive == true) return
        val notif = buildNotification("Preparando cola...", 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        acquireWakeLock()

        activeJob = serviceScope.launch {
            try {
                runQueue(jobId)
            } finally {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private suspend fun runQueue(jobId: String) {
        val settings = container.settingsStore.current()
        val entries = container.jobDatabase.loadEntries(jobId).toMutableList()
        if (entries.isEmpty()) return

        val sourceLabel = container.jobDatabase.loadLatestJob()?.second ?: jobId
        val entriesLock = Any()

        fun publishState(
            isRunning: Boolean,
            activeLabel: String = "",
            activeProgress: Float = 0f,
            cbMessage: String? = null,
        ) {
            synchronized(entriesLock) {
                var ok = 0
                var partial = 0
                var failed = 0
                var skipped = 0
                var pending = 0
                entries.forEach {
                    when (it.status) {
                        TrackStatus.COMPLETED -> ok++
                        TrackStatus.PARTIAL -> partial++
                        TrackStatus.FAILED -> failed++
                        TrackStatus.SKIPPED -> skipped++
                        TrackStatus.PENDING, TrackStatus.DOWNLOADING -> pending++
                    }
                }
                _state.value = DownloadQueueState(
                    isRunning = isRunning,
                    jobId = jobId,
                    sourceLabel = sourceLabel,
                    entries = entries.toList(),
                    completedCount = ok,
                    partialCount = partial,
                    failedCount = failed,
                    skippedCount = skipped,
                    pendingCount = pending,
                    activeTrackLabel = activeLabel,
                    activeTrackProgress = activeProgress,
                    circuitBreakerMessage = cbMessage,
                )
            }
        }

        publishState(isRunning = true)

        val pendingIndices = entries.indices.filter { entries[it].status == TrackStatus.PENDING }
        val maxWorkers = settings.concurrentDownloads.coerceIn(1, 4)
        val semaphore = Semaphore(maxWorkers)
        val consecutiveSystemic = AtomicInteger(0)
        val abortReason = AtomicReference<String?>(null)
        val cbThreshold = settings.circuitBreakerThreshold

        try {
            val workerJobs = pendingIndices.map { idx ->
                serviceScope.launch {
                    semaphore.withPermit {
                        if (abortReason.get() != null) return@withPermit
                        val entry = synchronized(entriesLock) { entries[idx] }
                        val procId = "nmpfs_${entry.id}"
                        activeProcessIds += procId

                        synchronized(entriesLock) {
                            entries[idx] = entry.copy(status = TrackStatus.DOWNLOADING, progress = 0f, statusText = "Iniciando...")
                        }
                        container.jobDatabase.updateTrackStatus(entry.id, TrackStatus.DOWNLOADING)
                        publishState(isRunning = true, activeLabel = entry.track.displayName, activeProgress = 0f)
                        updateNotification(
                            entry.track.displayName,
                            _state.value.finishedCount,
                            entries.size,
                        )

                        try {
                            val timeoutMs = settings.timeoutSeconds.coerceIn(30, 1800) * 1000L
                            val outcome = withTimeoutOrNull(timeoutMs) {
                                container.downloadEngine.downloadTrack(
                                    track = entry.track,
                                    settings = settings,
                                    processId = procId,
                                    onProgress = { pct, statusText ->
                                        synchronized(entriesLock) {
                                            entries[idx] = entries[idx].copy(
                                                progress = pct,
                                                statusText = statusText,
                                            )
                                        }
                                        publishState(
                                            isRunning = true,
                                            activeLabel = entry.track.displayName,
                                            activeProgress = pct,
                                        )
                                    },
                                )
                            }

                            if (outcome == null) {
                                container.downloadEngine.cancelProcess("${procId}_audio")
                                container.downloadEngine.cancelProcess("${procId}_video")
                                val err = "Tiempo de espera agotado (${settings.timeoutSeconds}s)."
                                synchronized(entriesLock) {
                                    entries[idx] = entries[idx].copy(
                                        status = TrackStatus.FAILED,
                                        progress = 0f,
                                        statusText = "",
                                        error = err,
                                    )
                                }
                                container.jobDatabase.updateTrackStatus(entry.id, TrackStatus.FAILED, error = err)
                                consecutiveSystemic.set(0)
                            } else if (outcome.success) {
                                val pathStr = outcome.savedPaths.joinToString("\n")
                                synchronized(entriesLock) {
                                    entries[idx] = entries[idx].copy(
                                        status = TrackStatus.COMPLETED,
                                        progress = 100f,
                                        statusText = "Completado",
                                        outputPath = pathStr,
                                        error = "",
                                    )
                                }
                                container.jobDatabase.updateTrackStatus(entry.id, TrackStatus.COMPLETED, outputPath = pathStr)
                                consecutiveSystemic.set(0)
                            } else {
                                val isPartial = outcome.savedPaths.isNotEmpty()
                                val finalStatus = if (isPartial) TrackStatus.PARTIAL else TrackStatus.FAILED
                                val err = outcome.error ?: "Error desconocido"
                                val pathStr = outcome.savedPaths.joinToString("\n")
                                synchronized(entriesLock) {
                                    entries[idx] = entries[idx].copy(
                                        status = finalStatus,
                                        progress = 0f,
                                        statusText = "",
                                        outputPath = pathStr,
                                        error = err,
                                    )
                                }
                                container.jobDatabase.updateTrackStatus(entry.id, finalStatus, outputPath = pathStr, error = err)
                                if (isSystemicError(err)) {
                                    val count = consecutiveSystemic.incrementAndGet()
                                    if (cbThreshold > 0 && count >= cbThreshold) {
                                        abortReason.compareAndSet(null, err)
                                    }
                                } else {
                                    consecutiveSystemic.set(0)
                                }
                            }
                        } catch (ce: CancellationException) {
                            container.downloadEngine.cancelProcess("${procId}_audio")
                            container.downloadEngine.cancelProcess("${procId}_video")
                            synchronized(entriesLock) {
                                entries[idx] = entries[idx].copy(status = TrackStatus.PENDING, progress = 0f, statusText = "")
                            }
                            container.jobDatabase.updateTrackStatus(entry.id, TrackStatus.PENDING)
                            throw ce
                        } finally {
                            activeProcessIds -= procId
                            publishState(isRunning = true, cbMessage = abortReason.get())
                            updateNotification(
                                if (abortReason.get() != null) "Cola pausada por errores" else entry.track.displayName,
                                _state.value.finishedCount,
                                entries.size,
                            )
                        }

                        if (settings.sleepSeconds > 0f && abortReason.get() == null) {
                            delay((settings.sleepSeconds * 1000f).toLong())
                        }
                    }
                }
            }
            workerJobs.forEach { it.join() }
        } catch (_: CancellationException) {
            // Cancelado limpiamente por el usuario
        }

        val finalState = run {
            publishState(isRunning = false, cbMessage = abortReason.get())
            _state.value
        }
        val summaryText = "Listo: ${finalState.completedCount} OK • ${finalState.failedCount} fallidas • ${finalState.skippedCount} omitidas"
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildFinishedNotification(summaryText))
    }

    private fun cancelActiveJob() {
        activeProcessIds.forEach { procId ->
            container.downloadEngine.cancelProcess("${procId}_audio")
            container.downloadEngine.cancelProcess("${procId}_video")
        }
        activeProcessIds.clear()
        activeJob?.cancel()
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NMPFS::DownloadWakeLock").apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).apply { action = ACTION_CANCEL }
        return PendingIntent.getService(this, 1, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(text: String, done: Int, total: Int): Notification {
        val builder = NotificationCompat.Builder(this, NmpfsApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (total > 0) "NMPFS ($done/$total)" else "NMPFS")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelIntent())
        if (total > 0) {
            builder.setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun buildFinishedNotification(summary: String): Notification =
        NotificationCompat.Builder(this, NmpfsApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("NMPFS • Descarga finalizada")
            .setContentText(summary)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun updateNotification(text: String, done: Int, total: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text, done, total))
    }

    override fun onDestroy() {
        cancelActiveJob()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_JOB = "com.drhapso.nmpfs.ACTION_START_JOB"
        const val ACTION_CANCEL = "com.drhapso.nmpfs.ACTION_CANCEL"
        const val EXTRA_JOB_ID = "extra_job_id"
        private const val NOTIF_ID = 1001

        private val _state = MutableStateFlow(DownloadQueueState())
        val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

        fun refreshFromDatabase(context: Context) {
            if (_state.value.isRunning) return
            val db = (context.applicationContext as NmpfsApp).container.jobDatabase
            val latest = db.loadLatestJob() ?: run {
                _state.value = DownloadQueueState()
                return
            }
            val entries = db.loadEntries(latest.first)
            _state.value = DownloadQueueState(
                isRunning = false,
                jobId = latest.first,
                sourceLabel = latest.second,
                entries = entries,
                completedCount = entries.count { it.status == TrackStatus.COMPLETED },
                partialCount = entries.count { it.status == TrackStatus.PARTIAL },
                failedCount = entries.count { it.status == TrackStatus.FAILED },
                skippedCount = entries.count { it.status == TrackStatus.SKIPPED },
                pendingCount = entries.count {
                    it.status == TrackStatus.PENDING || it.status == TrackStatus.DOWNLOADING
                },
            )
        }

        fun start(context: Context, jobId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START_JOB
                putExtra(EXTRA_JOB_ID, jobId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
