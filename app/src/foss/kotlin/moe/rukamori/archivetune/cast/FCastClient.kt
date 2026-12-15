/*
 * Sudoic (2026) | Open FCast Protocol v2 TCP Client (https://fcast.org)
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin client for the open **FCast** wire protocol:
 * Frame format = `[uint32_le length = 1 + body.size][uint8 opcode][utf8 json body]`.
 */
internal class FCastClient(
    private val device: FossCastDevice,
    private val onSnapshot: (RemotePlaybackSnapshot) -> Unit,
    private val onDisconnected: (String?) -> Unit,
) {
    private companion object {
        const val OP_PLAY = 1
        const val OP_PAUSE = 2
        const val OP_RESUME = 3
        const val OP_STOP = 4
        const val OP_SEEK = 5
        const val OP_PLAYBACK_UPDATE = 6
        const val OP_VOLUME_UPDATE = 7
        const val OP_SET_VOLUME = 8
        const val OP_PLAYBACK_ERROR = 9
        const val OP_SET_SPEED = 10
        const val OP_VERSION = 11
        const val OP_PING = 12
        const val OP_PONG = 13

        const val MAX_PACKET_BYTES = 256 * 1024
        const val CONNECT_TIMEOUT_MS = 5_000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()

    @Volatile private var socket: Socket? = null
    @Volatile private var outputStream: BufferedOutputStream? = null
    @Volatile private var closed = false
    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null

    suspend fun connect(): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val sock =
                    Socket().apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress(device.host, device.port), CONNECT_TIMEOUT_MS)
                    }
                socket = sock
                outputStream = BufferedOutputStream(sock.getOutputStream())
                closed = false

                // Announce FCast protocol v2
                sendPacketInternal(OP_VERSION, JSONObject().put("version", 2).toString())

                readerJob = scope.launch { readLoop(sock) }
                heartbeatJob =
                    scope.launch {
                        while (isActive && !closed) {
                            delay(10_000L)
                            if (!sendPacketInternal(OP_PING, null)) break
                        }
                    }
                true
            } catch (e: Exception) {
                Timber.tag("FossCast").w(e, "Unable to connect FCast %s:%d", device.host, device.port)
                close(notify = false)
                false
            }
        }

    suspend fun play(payload: CastTrackPayload): Boolean =
        withContext(Dispatchers.IO) {
            val metadataJson =
                JSONObject().apply {
                    put("type", 0)
                    put("title", payload.title)
                    if (payload.artist.isNotBlank()) put("artist", payload.artist)
                    if (payload.album.isNotBlank()) put("album", payload.album)
                    payload.artworkUrl?.let { put("thumbnailUrl", it) }
                }
            val body =
                JSONObject().apply {
                    put("container", payload.mimeType)
                    put("url", payload.streamUrl)
                    put("time", payload.startPositionMs / 1000.0)
                    put("speed", payload.playbackSpeed.toDouble())
                    put("metadata", metadataJson)
                }
            sendPacketInternal(OP_PLAY, body.toString())
        }

    suspend fun pause(): Boolean = withContext(Dispatchers.IO) { sendPacketInternal(OP_PAUSE, null) }

    suspend fun resume(): Boolean = withContext(Dispatchers.IO) { sendPacketInternal(OP_RESUME, null) }

    suspend fun stop(): Boolean = withContext(Dispatchers.IO) { sendPacketInternal(OP_STOP, null) }

    suspend fun seek(positionMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("time", (positionMs.coerceAtLeast(0L) / 1000.0))
            sendPacketInternal(OP_SEEK, body.toString())
        }

    suspend fun setVolume(volumeFraction: Float): Boolean =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("volume", volumeFraction.coerceIn(0f, 1f).toDouble())
            sendPacketInternal(OP_SET_VOLUME, body.toString())
        }

    suspend fun setSpeed(speed: Float): Boolean =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("speed", speed.coerceIn(0.25f, 3f).toDouble())
            sendPacketInternal(OP_SET_SPEED, body.toString())
        }

    fun close(notify: Boolean = false) {
        if (closed) return
        closed = true
        heartbeatJob?.cancel()
        readerJob?.cancel()
        runCatching { outputStream?.close() }
        runCatching { socket?.close() }
        outputStream = null
        socket = null
        scope.cancel()
        if (notify) {
            onDisconnected(null)
        }
    }

    private fun readLoop(sock: Socket) {
        var disconnectError: String? = null
        try {
            val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
            val header = ByteArray(4)
            while (!closed && !sock.isClosed) {
                input.readFully(header)
                val packetLength = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
                if (packetLength <= 0 || packetLength > MAX_PACKET_BYTES) {
                    throw IllegalStateException("Invalid FCast packet length: $packetLength")
                }
                val opcode = input.readUnsignedByte()
                val bodyLen = packetLength - 1
                val bodyText =
                    if (bodyLen > 0) {
                        val bytes = ByteArray(bodyLen)
                        input.readFully(bytes)
                        String(bytes, Charsets.UTF_8)
                    } else {
                        ""
                    }
                handleIncomingPacket(opcode, bodyText)
            }
        } catch (e: Exception) {
            if (!closed) {
                Timber.tag("FossCast").w(e, "FCast connection closed")
                disconnectError = e.message ?: "FCast connection lost"
            }
        } finally {
            val wasClosed = closed
            closed = true
            runCatching { sock.close() }
            if (!wasClosed) {
                onDisconnected(disconnectError)
            }
        }
    }

    private fun handleIncomingPacket(
        opcode: Int,
        body: String,
    ) {
        when (opcode) {
            OP_PING -> sendPacketInternal(OP_PONG, null)
            OP_PLAYBACK_UPDATE -> {
                runCatching {
                    val json = JSONObject(body)
                    val timeSec = json.optDouble("time", 0.0).takeIf { !it.isNaN() } ?: 0.0
                    val durSec = json.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0
                    // FCast PlaybackState: 0 = Idle, 1 = Playing, 2 = Paused
                    val state = json.optInt("state", 0)
                    onSnapshot(
                        RemotePlaybackSnapshot(
                            positionMs = (timeSec * 1000.0).toLong().coerceAtLeast(0L),
                            durationMs = (durSec * 1000.0).toLong().coerceAtLeast(0L),
                            isPlaying = state == 1,
                            isStopped = state == 0,
                        ),
                    )
                }
            }

            OP_VOLUME_UPDATE -> {
                runCatching {
                    val json = JSONObject(body)
                    val vol = json.optDouble("volume", -1.0)
                    if (!vol.isNaN() && vol in 0.0..1.0) {
                        onSnapshot(
                            RemotePlaybackSnapshot(
                                positionMs = -1L,
                                durationMs = -1L,
                                isPlaying = false,
                                isStopped = false,
                                volume = vol.toFloat(),
                            ),
                        )
                    }
                }
            }

            OP_PLAYBACK_ERROR -> {
                Timber.tag("FossCast").w("FCast receiver playback error: %s", body.take(200))
            }
        }
    }

    private fun sendPacketInternal(
        opcode: Int,
        body: String?,
    ): Boolean =
        synchronized(writeLock) {
            val out = outputStream ?: return@synchronized false
            try {
                val bodyBytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                val length = 1 + bodyBytes.size
                val header =
                    ByteBuffer
                        .allocate(5)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(length)
                        .put(opcode.toByte())
                        .array()
                out.write(header)
                if (bodyBytes.isNotEmpty()) {
                    out.write(bodyBytes)
                }
                out.flush()
                true
            } catch (e: Exception) {
                Timber.tag("FossCast").w(e, "FCast send opcode %d failed", opcode)
                false
            }
        }
}
