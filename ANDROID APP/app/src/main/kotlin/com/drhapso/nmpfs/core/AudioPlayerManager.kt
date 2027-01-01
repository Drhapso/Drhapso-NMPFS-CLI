package com.drhapso.nmpfs.core

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudioPlayerState(
    val currentItem: LibraryMediaItem? = null,
    val queue: List<LibraryMediaItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null,
) {
    val hasPrev: Boolean get() = currentIndex > 0
    val hasNext: Boolean get() = currentIndex in 0 until (queue.size - 1)
    val progress: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

class AudioPlayerManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    fun playQueue(items: List<LibraryMediaItem>, startIndex: Int) {
        val audioItems = items.filter { !it.isVideo }
        val target = items.getOrNull(startIndex) ?: return
        if (target.isVideo) return
        val audioIndex = audioItems.indexOfFirst { it.uri == target.uri }.coerceAtLeast(0)
        startTrack(audioItems, audioIndex)
    }

    fun playSingle(item: LibraryMediaItem) {
        if (item.isVideo) return
        startTrack(listOf(item), 0)
    }

    private fun startTrack(queue: List<LibraryMediaItem>, index: Int) {
        val item = queue.getOrNull(index) ?: return
        stopProgressTicker()
        releasePlayer()

        _state.value = AudioPlayerState(
            currentItem = item,
            queue = queue,
            currentIndex = index,
            isPlaying = false,
            positionMs = 0L,
            durationMs = item.durationMs.coerceAtLeast(0L),
            error = null,
        )

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, item.uri)
                setOnPreparedListener { player ->
                    val dur = player.duration.toLong().coerceAtLeast(item.durationMs)
                    player.start()
                    _state.update {
                        it.copy(isPlaying = true, durationMs = dur, positionMs = 0L, error = null)
                    }
                    startProgressTicker()
                }
                setOnCompletionListener {
                    if (_state.value.hasNext) {
                        next()
                    } else {
                        stopProgressTicker()
                        _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stopProgressTicker()
                    _state.update {
                        it.copy(isPlaying = false, error = "No se pudo reproducir '${item.title}'.")
                    }
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (exc: Exception) {
            _state.update {
                it.copy(isPlaying = false, error = "Error de reproducción: ${exc.message}")
            }
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        try {
            if (mp.isPlaying) {
                mp.pause()
                stopProgressTicker()
                _state.update { it.copy(isPlaying = false, positionMs = mp.currentPosition.toLong()) }
            } else {
                mp.start()
                _state.update { it.copy(isPlaying = true, error = null) }
                startProgressTicker()
            }
        } catch (exc: Exception) {
            _state.update { it.copy(error = "Error al pausar/reanudar: ${exc.message}") }
        }
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        try {
            val dur = _state.value.durationMs.takeIf { it > 0L } ?: mp.duration.toLong()
            val clamped = positionMs.coerceIn(0L, dur.coerceAtLeast(0L))
            mp.seekTo(clamped.toInt())
            _state.update { it.copy(positionMs = clamped) }
        } catch (_: Exception) {
        }
    }

    fun next() {
        val st = _state.value
        if (st.hasNext) startTrack(st.queue, st.currentIndex + 1)
    }

    fun previous() {
        val st = _state.value
        if (st.positionMs > 3000L) {
            seekTo(0L)
        } else if (st.hasPrev) {
            startTrack(st.queue, st.currentIndex - 1)
        }
    }

    fun stopAndClose() {
        stopProgressTicker()
        releasePlayer()
        _state.value = AudioPlayerState()
    }

    fun release() {
        stopProgressTicker()
        releasePlayer()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                if (mp != null && mp.isPlaying) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                    _state.update { it.copy(positionMs = pos) }
                }
                delay(300L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.reset()
            mediaPlayer?.release()
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
    }
}
