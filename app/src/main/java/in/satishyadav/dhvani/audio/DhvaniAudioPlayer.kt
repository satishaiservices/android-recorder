package `in`.satishyadav.dhvani.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Built-in in-app audio player wrapping AndroidX Media3 ExoPlayer to stream
 * recordings directly from their MediaStore URIs.
 */
class DhvaniAudioPlayer(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _activeRecording = MutableStateFlow<RecordingEntity?>(null)
    val activeRecording: StateFlow<RecordingEntity?> = _activeRecording.asStateFlow()

    private val _currentlyPlayingId = MutableStateFlow<Long?>(null)
    val currentlyPlayingId: StateFlow<Long?> = _currentlyPlayingId.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _totalDurationMs = MutableStateFlow(0L)
    val totalDurationMs: StateFlow<Long> = _totalDurationMs.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private var tickerJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
                val dur = player.duration
                if (dur > 0L) {
                    _totalDurationMs.value = dur
                }
                if (playing) {
                    startTicker()
                } else {
                    stopTicker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        val dur = player.duration
                        if (dur > 0L) {
                            _totalDurationMs.value = dur
                        }
                    }
                    Player.STATE_ENDED -> {
                        player.seekTo(0L)
                        player.pause()
                        _isPlaying.value = false
                        _currentPositionMs.value = 0L
                    }
                }
            }
        })
    }

    fun playRecording(recording: RecordingEntity) {
        if (_currentlyPlayingId.value == recording.id) {
            togglePlayPause()
            return
        }

        val uri = runCatching { Uri.parse(recording.mediaStoreUri) }.getOrNull() ?: return
        player.stop()
        player.setMediaItem(MediaItem.fromUri(uri))
        player.playbackParameters = PlaybackParameters(_playbackSpeed.value)
        player.prepare()
        player.play()

        _activeRecording.value = recording
        _currentlyPlayingId.value = recording.id
        _currentPositionMs.value = 0L
        _totalDurationMs.value = recording.durationMs.coerceAtLeast(1L)
    }

    fun togglePlayPause() {
        if (_currentlyPlayingId.value == null) return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun pause() {
        if (player.isPlaying) {
            player.pause()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = _totalDurationMs.value.coerceAtLeast(0L)
        val clamped = positionMs.coerceIn(0L, dur)
        player.seekTo(clamped)
        _currentPositionMs.value = clamped
    }

    fun seekBy(deltaMs: Long) {
        seekTo(player.currentPosition + deltaMs)
    }

    fun cycleSpeed() {
        val currentIdx = SUPPORTED_SPEEDS.indexOfFirst { it == _playbackSpeed.value }
        val next = SUPPORTED_SPEEDS[(currentIdx + 1) % SUPPORTED_SPEEDS.size]
        setSpeed(next)
    }

    fun setSpeed(speed: Float) {
        val resolved = if (speed in SUPPORTED_SPEEDS) speed else 1.0f
        player.playbackParameters = PlaybackParameters(resolved)
        _playbackSpeed.value = resolved
    }

    fun stopAndClear() {
        stopTicker()
        player.stop()
        player.clearMediaItems()
        _activeRecording.value = null
        _currentlyPlayingId.value = null
        _isPlaying.value = false
        _currentPositionMs.value = 0L
        _totalDurationMs.value = 0L
    }

    fun release() {
        stopTicker()
        player.release()
        scope.cancel()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                _currentPositionMs.value = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration
                if (dur > 0L) {
                    _totalDurationMs.value = dur
                }
                delay(100L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    companion object {
        val SUPPORTED_SPEEDS = listOf(1.0f, 1.25f, 1.5f, 2.0f)
    }
}
