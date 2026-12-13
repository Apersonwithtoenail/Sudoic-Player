package moe.rukamori.archivetune.playback.host

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AdvancedSleepTimer(
    private val scope: CoroutineScope,
    private val player: Player,
    private val isFadeOutEnabled: () -> Boolean = { true },
) : Player.Listener {
    companion object {
        const val END_OF_TRACK = -1
        const val END_OF_QUEUE = -2
        private const val FADE_OUT_WINDOW_MS = 15_000L
        private const val FADE_STEP_MS = 200L
    }

    private var timerJob: Job? = null
    private var preFadeVolume: Float? = null

    private val _remainingSeconds = MutableStateFlow(0L)
    val remainingSeconds = _remainingSeconds.asStateFlow()

    private val _pauseWhenSongEnd = MutableStateFlow(false)
    val pauseWhenSongEnd = _pauseWhenSongEnd.asStateFlow()

    private val _pauseAtQueueEnd = MutableStateFlow(false)
    val pauseAtQueueEnd = _pauseAtQueueEnd.asStateFlow()

    fun start(minutes: Int) {
        stop()
        when (minutes) {
            END_OF_TRACK -> {
                _pauseWhenSongEnd.value = true
                player.addListener(this)
            }
            END_OF_QUEUE -> {
                _pauseAtQueueEnd.value = true
                player.addListener(this)
            }
            else -> {
                if (minutes <= 0) return
                val totalSeconds = minutes * 60L
                _remainingSeconds.value = totalSeconds
                timerJob =
                    scope.launch {
                        var remainingMs = totalSeconds * 1000L
                        while (remainingMs > 0L) {
                            val fadeActive = isFadeOutEnabled() && remainingMs <= FADE_OUT_WINDOW_MS
                            val stepMs = if (fadeActive) FADE_STEP_MS else 1000L
                            if (fadeActive) {
                                if (preFadeVolume == null) {
                                    preFadeVolume = player.volume.takeIf { it.isFinite() && it > 0.01f } ?: 1f
                                }
                                val baseVol = preFadeVolume ?: 1f
                                val fraction = (remainingMs.toFloat() / FADE_OUT_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
                                // Smooth ease-out curve for natural fade
                                player.volume = (baseVol * fraction * fraction).coerceIn(0f, baseVol)
                            }
                            delay(stepMs)
                            remainingMs = (remainingMs - stepMs).coerceAtLeast(0L)
                            _remainingSeconds.value = (remainingMs + 999L) / 1000L
                        }
                        player.pause()
                        restoreVolumeAfterFade()
                        stop()
                    }
            }
        }
    }

    private fun restoreVolumeAfterFade() {
        preFadeVolume?.let { saved ->
            runCatching { player.volume = saved }
            preFadeVolume = null
        }
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        restoreVolumeAfterFade()
        _remainingSeconds.value = 0L
        _pauseWhenSongEnd.value = false
        _pauseAtQueueEnd.value = false
        player.removeListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (_pauseWhenSongEnd.value) {
            player.pause()
            stop()
        } else if (_pauseAtQueueEnd.value &&
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
            player.currentMediaItemIndex == 0 &&
            player.mediaItemCount > 1
        ) {
            // Queue wrapped around (repeat-all); stop cleanly at end of queue.
            player.pause()
            stop()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && (_pauseWhenSongEnd.value || _pauseAtQueueEnd.value)) {
            player.pause()
            stop()
        }
    }
}