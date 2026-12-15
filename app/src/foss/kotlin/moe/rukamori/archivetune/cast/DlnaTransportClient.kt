/*
 * Sudoic (2026) | Pure-Kotlin UPnP/DLNA AVTransport & RenderingControl SOAP Client
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

internal class DlnaTransportClient(
    private val device: FossCastDevice,
) {
    private companion object {
        const val AV_TRANSPORT_NS = "urn:schemas-upnp-org:service:AVTransport:1"
        const val RENDERING_CONTROL_NS = "urn:schemas-upnp-org:service:RenderingControl:1"
        const val TIMEOUT_MS = 5_000
    }

    suspend fun loadAndPlay(payload: CastTrackPayload): Boolean =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext false
            val didl = buildDidlLiteXml(payload)
            val setUriBody =
                """<u:SetAVTransportURI xmlns:u="$AV_TRANSPORT_NS">
                    |<InstanceID>0</InstanceID>
                    |<CurrentURI>${escapeXml(payload.streamUrl)}</CurrentURI>
                    |<CurrentURIMetaData>${escapeXml(didl)}</CurrentURIMetaData>
                    |</u:SetAVTransportURI>""".trimMargin()

            val setOk = sendSoapAction(avUrl, AV_TRANSPORT_NS, "SetAVTransportURI", setUriBody) != null
            if (!setOk) return@withContext false

            val playOk = play()
            if (playOk && payload.startPositionMs > 1_500L) {
                seek(payload.startPositionMs)
            }
            playOk
        }

    suspend fun play(): Boolean =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext false
            val body =
                """<u:Play xmlns:u="$AV_TRANSPORT_NS">
                    |<InstanceID>0</InstanceID>
                    |<Speed>1</Speed>
                    |</u:Play>""".trimMargin()
            sendSoapAction(avUrl, AV_TRANSPORT_NS, "Play", body) != null
        }

    suspend fun pause(): Boolean =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext false
            val body =
                """<u:Pause xmlns:u="$AV_TRANSPORT_NS">
                    |<InstanceID>0</InstanceID>
                    |</u:Pause>""".trimMargin()
            sendSoapAction(avUrl, AV_TRANSPORT_NS, "Pause", body) != null
        }

    suspend fun stop(): Boolean =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext false
            val body =
                """<u:Stop xmlns:u="$AV_TRANSPORT_NS">
                    |<InstanceID>0</InstanceID>
                    |</u:Stop>""".trimMargin()
            sendSoapAction(avUrl, AV_TRANSPORT_NS, "Stop", body) != null
        }

    suspend fun seek(positionMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext false
            val target = formatDlnaTime(positionMs.coerceAtLeast(0L))
            val body =
                """<u:Seek xmlns:u="$AV_TRANSPORT_NS">
                    |<InstanceID>0</InstanceID>
                    |<Unit>REL_TIME</Unit>
                    |<Target>$target</Target>
                    |</u:Seek>""".trimMargin()
            sendSoapAction(avUrl, AV_TRANSPORT_NS, "Seek", body) != null
        }

    suspend fun setVolume(volumeFraction: Float): Boolean =
        withContext(Dispatchers.IO) {
            val rcUrl = device.renderingControlUrl ?: return@withContext false
            val volPercent = (volumeFraction.coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100)
            val body =
                """<u:SetVolume xmlns:u="$RENDERING_CONTROL_NS">
                    |<InstanceID>0</InstanceID>
                    |<Channel>Master</Channel>
                    |<DesiredVolume>$volPercent</DesiredVolume>
                    |</u:SetVolume>""".trimMargin()
            sendSoapAction(rcUrl, RENDERING_CONTROL_NS, "SetVolume", body) != null
        }

    suspend fun pollSnapshot(): RemotePlaybackSnapshot? =
        withContext(Dispatchers.IO) {
            val avUrl = device.avTransportUrl ?: return@withContext null
            val transportXml =
                sendSoapAction(
                    avUrl,
                    AV_TRANSPORT_NS,
                    "GetTransportInfo",
                    """<u:GetTransportInfo xmlns:u="$AV_TRANSPORT_NS"><InstanceID>0</InstanceID></u:GetTransportInfo>""",
                )
            val positionXml =
                sendSoapAction(
                    avUrl,
                    AV_TRANSPORT_NS,
                    "GetPositionInfo",
                    """<u:GetPositionInfo xmlns:u="$AV_TRANSPORT_NS"><InstanceID>0</InstanceID></u:GetPositionInfo>""",
                )
            if (transportXml == null && positionXml == null) return@withContext null

            val transportState = extractXmlTag(transportXml.orEmpty(), "CurrentTransportState")
            val relTime = extractXmlTag(positionXml.orEmpty(), "RelTime")
            val trackDuration = extractXmlTag(positionXml.orEmpty(), "TrackDuration")

            val posMs = parseDlnaTimeMs(relTime)
            val durMs = parseDlnaTimeMs(trackDuration)
            val isPlaying = transportState.equals("PLAYING", ignoreCase = true) ||
                transportState.equals("TRANSITIONING", ignoreCase = true)
            val isStopped = transportState.equals("STOPPED", ignoreCase = true) ||
                transportState.equals("NO_MEDIA_PRESENT", ignoreCase = true)

            RemotePlaybackSnapshot(
                positionMs = posMs,
                durationMs = durMs,
                isPlaying = isPlaying,
                isStopped = isStopped,
            )
        }

    private fun sendSoapAction(
        controlUrl: String,
        serviceType: String,
        action: String,
        innerBody: String,
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            val envelope =
                """<?xml version="1.0" encoding="utf-8"?>
                  |<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  |<s:Body>$innerBody</s:Body>
                  |</s:Envelope>""".trimMargin()
            val payloadBytes = envelope.toByteArray(Charsets.UTF_8)
            conn =
                (URL(controlUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                    setRequestProperty("SOAPACTION", "\"$serviceType#$action\"")
                    setRequestProperty("Content-Length", payloadBytes.size.toString())
                    setRequestProperty("Connection", "close")
                }
            conn.outputStream.use { it.write(payloadBytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                text
            } else {
                Timber.tag("FossCast").w("DLNA %s HTTP %d: %s", action, code, text.take(180))
                null
            }
        } catch (e: Exception) {
            Timber.tag("FossCast").w(e, "DLNA SOAP %s failed", action)
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun buildDidlLiteXml(payload: CastTrackPayload): String {
        val durationAttr =
            if (payload.durationMs > 0L) {
                " duration=\"${formatDlnaTime(payload.durationMs)}\""
            } else {
                ""
            }
        val artworkElement =
            payload.artworkUrl?.let { "<upnp:albumArtURI>${escapeXml(it)}</upnp:albumArtURI>" }.orEmpty()
        return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
            |<item id="${escapeXml(payload.mediaId)}" parentID="0" restricted="1">
            |<dc:title>${escapeXml(payload.title)}</dc:title>
            |<dc:creator>${escapeXml(payload.artist)}</dc:creator>
            |<upnp:artist>${escapeXml(payload.artist)}</upnp:artist>
            |<upnp:album>${escapeXml(payload.album)}</upnp:album>
            |$artworkElement
            |<upnp:class>object.item.audioItem.musicTrack</upnp:class>
            |<res protocolInfo="http-get:*:${escapeXml(payload.mimeType)}:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"$durationAttr>${escapeXml(payload.streamUrl)}</res>
            |</item>
            |</DIDL-Lite>""".trimMargin()
    }

    private fun extractXmlTag(
        xml: String,
        tagName: String,
    ): String? {
        val openIdx = xml.indexOf("<$tagName", ignoreCase = true)
        if (openIdx < 0) return null
        val contentStart = xml.indexOf('>', openIdx)
        if (contentStart < 0) return null
        val closeIdx = xml.indexOf("</$tagName", contentStart, ignoreCase = true)
        if (closeIdx < 0) return null
        return xml.substring(contentStart + 1, closeIdx).trim()
    }

    private fun formatDlnaTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun parseDlnaTimeMs(text: String?): Long {
        if (text.isNullOrBlank() || text.equals("NOT_IMPLEMENTED", ignoreCase = true)) return 0L
        val clean = text.substringBefore('.')
        val parts = clean.split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    private fun escapeXml(raw: String): String =
        raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
