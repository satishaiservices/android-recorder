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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val activeRecording: RecordingEntity? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f
)

/**
 * Media3 ExoPlayer playback controller reading recordings directly from MediaStore URIs.
 */
class DhvaniPlayerController(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var tickerJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(
                    isPlaying = isPlaying,
                    durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
                )
                if (isPlaying) {
                    startTicker()
                } else {
                    stopTicker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _state.value = _state.value.copy(
                        durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
                    )
                } else if (playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                    player.pause()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = 0L
                    )
                }
            }
        })
    }

    fun playRecording(recording: RecordingEntity) {
        val current = _state.value.activeRecording
        if (current?.id == recording.id) {
            togglePlayPause()
            return
        }

        val uri = runCatching { Uri.parse(recording.mediaStoreUri) }.getOrNull() ?: return
        player.stop()
        player.setMediaItem(MediaItem.fromUri(uri))
        player.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
        player.prepare()
        player.play()

        _state.value = _state.value.copy(
            activeRecording = recording,
            positionMs = 0L,
            durationMs = recording.durationMs.coerceAtLeast(1L)
        )
    }

    fun togglePlayPause() {
        if (_state.value.activeRecording == null) return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = _state.value.durationMs.coerceAtLeast(0L)
        val clamped = positionMs.coerceIn(0L, dur)
        player.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun seekBy(deltaMs: Long) {
        seekTo(player.currentPosition + deltaMs)
    }

    fun cycleSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val currentIdx = speeds.indexOfFirst { it == _state.value.playbackSpeed }
        val next = speeds[(currentIdx + 1) % speeds.size]
        player.playbackParameters = PlaybackParameters(next)
        _state.value = _state.value.copy(playbackSpeed = next)
    }

    fun stopAndClear() {
        stopTicker()
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackUiState(playbackSpeed = _state.value.playbackSpeed)
    }

    fun release() {
        stopTicker()
        player.release()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                _state.value = _state.value.copy(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
                )
                delay(100L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }
}
