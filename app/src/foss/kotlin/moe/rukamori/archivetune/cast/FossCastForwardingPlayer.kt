/*
 * Sudoic (2026) | Media3 ForwardingPlayer Bridge for FOSS Casting (DLNA / UPnP + FCast)
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(UnstableApi::class)

package moe.rukamori.archivetune.cast

import android.os.Handler
import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Transparently wraps [localPlayer] so that:
 * - While NOT casting, 100% of calls delegate straight to [localPlayer] with zero overhead.
 * - While casting to a DLNA or FCast receiver, playback commands (Play/Pause/Seek/Skip/Queue
 *   changes/Speed) control the remote receiver while keeping [localPlayer]'s queue, metadata,
 *   and MediaSession notification perfectly in sync (with local audio muted & paused).
 */
internal class FossCastForwardingPlayer(
    private val localPlayer: ExoPlayer,
    private val controller: FossCastSessionBridge,
) : ForwardingPlayer(localPlayer) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val registeredListeners = mutableSetOf<Player.Listener>()

    interface FossCastSessionBridge {
        val isCastingActive: Boolean
        val remoteIsPlaying: Boolean
        val remotePositionMs: Long
        val remoteDurationMs: Long

        fun onRemotePlay()

        fun onRemotePause()

        fun onRemoteSeek(positionMs: Long)

        fun onRemoteSpeedChanged(speed: Float)

        fun onRemoteTrackChanged(
            mediaItem: MediaItem?,
            startPositionMs: Long,
        )
    }

    fun notifyRemoteStateChanged(
        isPlaying: Boolean,
        playbackState: Int = Player.STATE_READY,
    ) {
        mainHandler.post {
            val snapshot = synchronized(registeredListeners) { registeredListeners.toList() }
            snapshot.forEach { listener ->
                runCatching {
                    listener.onPlayWhenReadyChanged(isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
                    listener.onIsPlayingChanged(isPlaying)
                    listener.onPlaybackStateChanged(playbackState)
                }
            }
        }
    }

    override fun addListener(listener: Player.Listener) {
        synchronized(registeredListeners) { registeredListeners.add(listener) }
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        synchronized(registeredListeners) { registeredListeners.remove(listener) }
        super.removeListener(listener)
    }

    override fun play() {
        if (controller.isCastingActive) {
            localPlayer.pause()
            controller.onRemotePlay()
            notifyRemoteStateChanged(isPlaying = true)
            return
        }
        super.play()
    }

    override fun pause() {
        if (controller.isCastingActive) {
            localPlayer.pause()
            controller.onRemotePause()
            notifyRemoteStateChanged(isPlaying = false)
            return
        }
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (controller.isCastingActive) {
            localPlayer.pause()
            if (playWhenReady) controller.onRemotePlay() else controller.onRemotePause()
            notifyRemoteStateChanged(isPlaying = playWhenReady)
            return
        }
        super.setPlayWhenReady(playWhenReady)
    }

    override fun isPlaying(): Boolean =
        if (controller.isCastingActive) controller.remoteIsPlaying else super.isPlaying()

    override fun getPlayWhenReady(): Boolean =
        if (controller.isCastingActive) controller.remoteIsPlaying else super.getPlayWhenReady()

    override fun getPlaybackState(): Int =
        if (controller.isCastingActive) Player.STATE_READY else super.getPlaybackState()

    override fun getCurrentPosition(): Long =
        if (controller.isCastingActive) controller.remotePositionMs else super.getCurrentPosition()

    override fun getDuration(): Long {
        if (controller.isCastingActive) {
            val remoteDur = controller.remoteDurationMs
            if (remoteDur > 0L) return remoteDur
        }
        return super.getDuration()
    }

    override fun seekTo(positionMs: Long) {
        if (controller.isCastingActive) {
            controller.onRemoteSeek(positionMs)
            return
        }
        super.seekTo(positionMs)
    }

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long,
    ) {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekTo(mediaItemIndex, positionMs.coerceAtLeast(0L))
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, positionMs.coerceAtLeast(0L))
            return
        }
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition() {
        if (controller.isCastingActive) {
            controller.onRemoteSeek(0L)
            return
        }
        super.seekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekToDefaultPosition(mediaItemIndex)
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, 0L)
            return
        }
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekToNext() {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekToNext()
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, 0L)
            return
        }
        super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekToNextMediaItem()
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, 0L)
            return
        }
        super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekToPrevious()
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, 0L)
            return
        }
        super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            localPlayer.seekToPreviousMediaItem()
            controller.onRemoteTrackChanged(localPlayer.currentMediaItem, 0L)
            return
        }
        super.seekToPreviousMediaItem()
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        super.setMediaItem(mediaItem)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            controller.onRemoteTrackChanged(mediaItem, 0L)
        }
    }

    override fun setMediaItem(
        mediaItem: MediaItem,
        startPositionMs: Long,
    ) {
        super.setMediaItem(mediaItem, startPositionMs)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            controller.onRemoteTrackChanged(mediaItem, startPositionMs.coerceAtLeast(0L))
        }
    }

    override fun setMediaItem(
        mediaItem: MediaItem,
        resetPosition: Boolean,
    ) {
        super.setMediaItem(mediaItem, resetPosition)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            controller.onRemoteTrackChanged(mediaItem, 0L)
        }
    }

    override fun setMediaItems(mediaItems: List<MediaItem>) {
        super.setMediaItems(mediaItems)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            controller.onRemoteTrackChanged(mediaItems.firstOrNull(), 0L)
        }
    }

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        resetPosition: Boolean,
    ) {
        super.setMediaItems(mediaItems, resetPosition)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            controller.onRemoteTrackChanged(mediaItems.firstOrNull(), 0L)
        }
    }

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
        if (controller.isCastingActive) {
            localPlayer.playWhenReady = false
            val item = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            controller.onRemoteTrackChanged(item, startPositionMs.coerceAtLeast(0L))
        }
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        super.setPlaybackParameters(playbackParameters)
        if (controller.isCastingActive) {
            controller.onRemoteSpeedChanged(playbackParameters.speed)
        }
    }
}
