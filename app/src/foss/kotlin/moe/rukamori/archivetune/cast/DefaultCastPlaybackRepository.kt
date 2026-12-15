/*
 * Sudoic (2026) | FOSS Casting Repository (DLNA / UPnP + FCast — Zero Play Services)
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(UnstableApi::class)

package moe.rukamori.archivetune.cast

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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
import kotlinx.coroutines.withContext
import timber.log.Timber

class DefaultCastPlaybackRepository(
    context: Context,
) : CastPlaybackRepository, FossCastForwardingPlayer.FossCastSessionBridge {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mediaServer = FossCastMediaServer(appContext)

    private val _screenState =
        MutableStateFlow<CastScreenState>(
            CastScreenState.Success(
                CastUiState(
                    isAvailable = true,
                    isConnected = false,
                    device = null,
                    volume = 0.8f,
                ),
            ),
        )
    override val screenState: StateFlow<CastScreenState> = _screenState.asStateFlow()

    private val _discoveryState = MutableStateFlow(FossCastDiscoveryState())
    val discoveryState: StateFlow<FossCastDiscoveryState> = _discoveryState.asStateFlow()

    private val discovery =
        FossCastDiscovery(
            context = appContext,
            onDevicesUpdated = { devices ->
                _discoveryState.update { it.copy(devices = devices) }
            },
            onScanningChanged = { scanning ->
                _discoveryState.update { it.copy(isScanning = scanning) }
            },
        )

    @Volatile private var localPlayerRef: ExoPlayer? = null
    @Volatile private var forwardingPlayerRef: FossCastForwardingPlayer? = null
    @Volatile private var mediaItemResolverRef: CastMediaItemResolver? = null

    @Volatile private var activeDevice: FossCastDevice? = null
    @Volatile private var dlnaClient: DlnaTransportClient? = null
    @Volatile private var fcastClient: FCastClient? = null
    private var pollJob: Job? = null
    private var connectJob: Job? = null
    private var savedLocalVolume: Float = 1f

    @Volatile private var _isCastingActive: Boolean = false
    @Volatile private var _remoteIsPlaying: Boolean = false
    @Volatile private var _remoteBasePositionMs: Long = 0L
    @Volatile private var _remotePositionAnchorElapsedMs: Long = 0L
    @Volatile private var _remoteDurationMs: Long = 0L
    @Volatile private var _remoteSpeed: Float = 1f
    @Volatile private var _hasSeenRemotePlayingForCurrentTrack: Boolean = false
    @Volatile private var _lastLoadedMediaId: String? = null
    @Volatile private var _lastTrackLoadElapsedMs: Long = 0L

    override val isCastingActive: Boolean
        get() = _isCastingActive

    override val remoteIsPlaying: Boolean
        get() = _remoteIsPlaying

    override val remotePositionMs: Long
        get() {
            if (!_isCastingActive) return 0L
            val base = _remoteBasePositionMs
            if (!_remoteIsPlaying) return base.coerceAtLeast(0L)
            val elapsed = (SystemClock.elapsedRealtime() - _remotePositionAnchorElapsedMs).coerceAtLeast(0L)
            val estimated = base + (elapsed * _remoteSpeed).toLong()
            val dur = _remoteDurationMs
            return if (dur > 0L) estimated.coerceIn(0L, dur) else estimated.coerceAtLeast(0L)
        }

    override val remoteDurationMs: Long
        get() = _remoteDurationMs

    override fun createPlayer(
        context: Context,
        localPlayer: ExoPlayer,
        mediaItemResolver: CastMediaItemResolver,
    ): Player {
        localPlayerRef = localPlayer
        mediaItemResolverRef = mediaItemResolver
        val forwarding = FossCastForwardingPlayer(localPlayer = localPlayer, controller = this)
        forwardingPlayerRef = forwarding
        return forwarding
    }

    fun startDiscovery() {
        _discoveryState.update { it.copy(errorMessage = null) }
        discovery.startDiscovery()
    }

    fun stopDiscovery() {
        discovery.stopDiscovery()
    }

    fun connectManualFCast(hostPort: String) {
        val device = discovery.registerManualFCastDevice(hostPort)
        if (device == null) {
            _discoveryState.update { it.copy(errorMessage = "Enter a valid host or IP (e.g. 192.168.1.50:46899)") }
            return
        }
        connect(device)
    }

    fun connect(device: FossCastDevice) {
        connectJob?.cancel()
        connectJob =
            scope.launch {
                teardownRemoteClients(stopServer = false, restoreLocal = false)
                _discoveryState.update {
                    it.copy(
                        isConnecting = true,
                        isConnected = false,
                        activeDevice = device,
                        errorMessage = null,
                    )
                }

                val local = localPlayerRef
                val (currentItem, currentPosMs, currentDurationMs, currentSpeed) =
                    if (local != null) {
                        withContext(Dispatchers.Main) {
                            savedLocalVolume = local.volume.takeIf { it > 0.05f } ?: 1f
                            val dur = local.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                            val pos = local.currentPosition.coerceAtLeast(0L)
                            val spd = local.playbackParameters.speed.coerceIn(0.25f, 3f)
                            Quad(local.currentMediaItem, pos, dur, spd)
                        }
                    } else {
                        Quad<MediaItem?, Long, Long, Float>(null, 0L, 0L, 1f)
                    }

                val connected =
                    when (device.protocol) {
                        FossCastProtocol.FCAST -> {
                            val client =
                                FCastClient(
                                    device = device,
                                    onSnapshot = ::handleRemoteSnapshot,
                                    onDisconnected = { reason ->
                                        scope.launch {
                                            handleUnexpectedDisconnect(reason)
                                        }
                                    },
                                )
                            if (client.connect()) {
                                fcastClient = client
                                true
                            } else {
                                false
                            }
                        }

                        FossCastProtocol.DLNA -> {
                            dlnaClient = DlnaTransportClient(device)
                            true
                        }
                    }

                if (!connected) {
                    teardownRemoteClients(stopServer = true, restoreLocal = false)
                    _discoveryState.update {
                        it.copy(
                            isConnecting = false,
                            isConnected = false,
                            activeDevice = null,
                            errorMessage = "Could not connect to ${device.name}",
                        )
                    }
                    syncPublicCastState()
                    return@launch
                }

                activeDevice = device
                _isCastingActive = true
                _remoteSpeed = currentSpeed
                _remoteDurationMs = currentDurationMs
                setRemotePositionAnchor(currentPosMs, isPlaying = currentItem != null)

                if (local != null) {
                    withContext(Dispatchers.Main) {
                        local.pause()
                        local.volume = 0f
                    }
                }

                _discoveryState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = true,
                        activeDevice = device,
                        errorMessage = null,
                    )
                }
                syncPublicCastState()

                if (currentItem != null) {
                    val pushed = pushMediaItemToRemote(currentItem, currentPosMs, currentDurationMs, currentSpeed)
                    if (!pushed && device.protocol == FossCastProtocol.DLNA) {
                        _discoveryState.update {
                            it.copy(errorMessage = "${device.name} rejected the stream. Try another format or FCast.")
                        }
                    }
                }

                if (device.protocol == FossCastProtocol.DLNA) {
                    startDlnaPolling()
                }
            }
    }

    override fun disconnect() {
        connectJob?.cancel()
        scope.launch {
            val resumePos = remotePositionMs
            val wasPlaying = _remoteIsPlaying
            teardownRemoteClients(stopServer = true, restoreLocal = true, resumePositionMs = resumePos, resumePlaying = wasPlaying)
            _discoveryState.update {
                it.copy(
                    isConnecting = false,
                    isConnected = false,
                    activeDevice = null,
                    errorMessage = null,
                )
            }
            syncPublicCastState()
        }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _discoveryState.update { it.copy(volume = clamped) }
        syncPublicCastState()
        scope.launch {
            fcastClient?.setVolume(clamped)
            dlnaClient?.setVolume(clamped)
        }
    }

    override fun onRemotePlay() {
        setRemotePositionAnchor(remotePositionMs, isPlaying = true)
        scope.launch {
            fcastClient?.resume()
            dlnaClient?.play()
        }
    }

    override fun onRemotePause() {
        setRemotePositionAnchor(remotePositionMs, isPlaying = false)
        scope.launch {
            fcastClient?.pause()
            dlnaClient?.pause()
        }
    }

    override fun onRemoteSeek(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        setRemotePositionAnchor(target, isPlaying = _remoteIsPlaying)
        scope.launch {
            fcastClient?.seek(target)
            dlnaClient?.seek(target)
        }
    }

    override fun onRemoteSpeedChanged(speed: Float) {
        _remoteSpeed = speed.coerceIn(0.25f, 3f)
        scope.launch {
            fcastClient?.setSpeed(_remoteSpeed)
        }
    }

    override fun onRemoteTrackChanged(
        mediaItem: MediaItem?,
        startPositionMs: Long,
    ) {
        if (!_isCastingActive || mediaItem == null) return
        scope.launch {
            val local = localPlayerRef
            val (dur, spd) =
                if (local != null) {
                    withContext(Dispatchers.Main) {
                        val d = local.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                        val s = local.playbackParameters.speed.coerceIn(0.25f, 3f)
                        d to s
                    }
                } else {
                    0L to _remoteSpeed
                }
            pushMediaItemToRemote(mediaItem, startPositionMs, dur, spd)
        }
    }

    private suspend fun pushMediaItemToRemote(
        mediaItem: MediaItem,
        startPositionMs: Long,
        durationMs: Long,
        playbackSpeed: Float,
    ): Boolean {
        val payload =
            mediaServer.preparePayload(
                mediaItem = mediaItem,
                mediaItemResolver = mediaItemResolverRef,
                startPositionMs = startPositionMs,
                durationMs = durationMs,
                playbackSpeed = playbackSpeed,
            ) ?: return false

        _lastLoadedMediaId = mediaItem.mediaId
        _lastTrackLoadElapsedMs = SystemClock.elapsedRealtime()
        _hasSeenRemotePlayingForCurrentTrack = false
        _remoteDurationMs = durationMs
        setRemotePositionAnchor(startPositionMs, isPlaying = true)
        forwardingPlayerRef?.notifyRemoteStateChanged(isPlaying = true)

        val ok =
            when {
                fcastClient != null -> fcastClient?.play(payload) == true
                dlnaClient != null -> dlnaClient?.loadAndPlay(payload) == true
                else -> false
            }
        if (!ok) {
            Timber.tag("FossCast").w("Remote device failed to load %s", payload.title)
        }
        return ok
    }

    private fun startDlnaPolling() {
        pollJob?.cancel()
        pollJob =
            scope.launch {
                while (isActive && _isCastingActive && dlnaClient != null) {
                    delay(1_500L)
                    val snapshot = dlnaClient?.pollSnapshot() ?: continue
                    handleRemoteSnapshot(snapshot)
                }
            }
    }

    private fun handleRemoteSnapshot(snapshot: RemotePlaybackSnapshot) {
        if (!_isCastingActive) return

        snapshot.volume?.let { vol ->
            val clamped = vol.coerceIn(0f, 1f)
            _discoveryState.update { it.copy(volume = clamped) }
            syncPublicCastState()
        }

        if (snapshot.positionMs < 0L) return

        if (snapshot.durationMs > 0L) {
            _remoteDurationMs = snapshot.durationMs
        }

        val wasPlaying = _remoteIsPlaying
        if (snapshot.isPlaying) {
            _hasSeenRemotePlayingForCurrentTrack = true
        }
        setRemotePositionAnchor(snapshot.positionMs, isPlaying = snapshot.isPlaying)

        if (wasPlaying != snapshot.isPlaying) {
            forwardingPlayerRef?.notifyRemoteStateChanged(isPlaying = snapshot.isPlaying)
        }

        // Auto-advance queue when the remote receiver naturally finishes a track
        val elapsedSinceLoad = SystemClock.elapsedRealtime() - _lastTrackLoadElapsedMs
        if (snapshot.isStopped && _hasSeenRemotePlayingForCurrentTrack && elapsedSinceLoad > 4_000L) {
            _hasSeenRemotePlayingForCurrentTrack = false
            scope.launch { autoAdvanceNextTrack() }
        }
    }

    private suspend fun autoAdvanceNextTrack() {
        val local = localPlayerRef ?: return
        val nextItem =
            withContext(Dispatchers.Main) {
                if (local.hasNextMediaItem()) {
                    local.playWhenReady = false
                    local.seekToNextMediaItem()
                    local.currentMediaItem
                } else {
                    null
                }
            }
        if (nextItem != null && _isCastingActive) {
            val dur =
                withContext(Dispatchers.Main) {
                    local.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                }
            pushMediaItemToRemote(nextItem, 0L, dur, _remoteSpeed)
        }
    }

    private suspend fun handleUnexpectedDisconnect(reason: String?) {
        if (!_isCastingActive) return
        val resumePos = remotePositionMs
        teardownRemoteClients(stopServer = true, restoreLocal = true, resumePositionMs = resumePos, resumePlaying = false)
        _discoveryState.update {
            it.copy(
                isConnecting = false,
                isConnected = false,
                activeDevice = null,
                errorMessage = reason,
            )
        }
        syncPublicCastState()
    }

    private suspend fun teardownRemoteClients(
        stopServer: Boolean,
        restoreLocal: Boolean,
        resumePositionMs: Long = 0L,
        resumePlaying: Boolean = false,
    ) {
        pollJob?.cancel()
        pollJob = null
        val prevFcast = fcastClient
        val prevDlna = dlnaClient
        fcastClient = null
        dlnaClient = null
        activeDevice = null
        _isCastingActive = false
        _remoteIsPlaying = false
        _hasSeenRemotePlayingForCurrentTrack = false

        runCatching { prevFcast?.stop() }
        runCatching { prevFcast?.close(notify = false) }
        runCatching { prevDlna?.stop() }

        if (stopServer) {
            mediaServer.stop()
        }

        if (restoreLocal) {
            val local = localPlayerRef
            if (local != null) {
                withContext(Dispatchers.Main) {
                    local.volume = savedLocalVolume.coerceIn(0.1f, 1f)
                    if (resumePositionMs > 0L) {
                        local.seekTo(resumePositionMs)
                    }
                    if (resumePlaying) {
                        local.play()
                    }
                }
            }
            forwardingPlayerRef?.notifyRemoteStateChanged(isPlaying = resumePlaying)
        }
    }

    private fun setRemotePositionAnchor(
        positionMs: Long,
        isPlaying: Boolean,
    ) {
        _remoteBasePositionMs = positionMs.coerceAtLeast(0L)
        _remotePositionAnchorElapsedMs = SystemClock.elapsedRealtime()
        _remoteIsPlaying = isPlaying
    }

    private fun syncPublicCastState() {
        val state = _discoveryState.value
        val dev = state.activeDevice
        _screenState.value =
            CastScreenState.Success(
                CastUiState(
                    isAvailable = true,
                    isConnected = state.isConnected,
                    device = dev?.let { CastDeviceUiModel(id = it.id, name = it.name) },
                    volume = state.volume,
                ),
            )
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )
}
