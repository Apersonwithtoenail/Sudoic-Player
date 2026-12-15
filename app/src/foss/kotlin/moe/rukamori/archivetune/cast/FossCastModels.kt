/*
 * Sudoic (2026) | FOSS Casting (DLNA / UPnP + FCast)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.cast

import androidx.compose.runtime.Immutable

enum class FossCastProtocol(val label: String) {
    DLNA("DLNA / UPnP"),
    FCAST("FCast"),
}

@Immutable
data class FossCastDevice(
    val id: String,
    val name: String,
    val protocol: FossCastProtocol,
    val host: String,
    val port: Int,
    val avTransportUrl: String? = null,
    val renderingControlUrl: String? = null,
    val modelName: String? = null,
)

@Immutable
data class FossCastDiscoveryState(
    val isScanning: Boolean = false,
    val devices: List<FossCastDevice> = emptyList(),
    val activeDevice: FossCastDevice? = null,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val volume: Float = 0.8f,
    val errorMessage: String? = null,
)

data class RemotePlaybackSnapshot(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isStopped: Boolean = false,
    val volume: Float? = null,
)

data class CastTrackPayload(
    val mediaId: String,
    val streamUrl: String,
    val mimeType: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val durationMs: Long,
    val startPositionMs: Long,
    val playbackSpeed: Float,
)
