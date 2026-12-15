/*
 * Sudoic (2026) | Zero-Dependency DLNA/UPnP (SSDP) + FCast (mDNS/NsdManager) Discovery
 * SPDX-License-Identifier: GPL-3.0
 */

package moe.rukamori.archivetune.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import timber.log.Timber
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

internal class FossCastDiscovery(
    private val context: Context,
    private val onDevicesUpdated: (List<FossCastDevice>) -> Unit,
    private val onScanningChanged: (Boolean) -> Unit,
) {
    private companion object {
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val FCAST_SERVICE_TYPE = "_fcast._tcp."
        const val DEFAULT_FCAST_PORT = 46899
        const val SSDP_SCAN_WINDOW_MS = 4_500L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val discoveredMap = ConcurrentHashMap<String, FossCastDevice>()
    private var scanJob: Job? = null
    private var nsdManager: NsdManager? = null
    private var nsdListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun startDiscovery() {
        stopDiscovery()
        onScanningChanged(true)
        acquireMulticastLock()
        startFCastNsdDiscovery()
        scanJob =
            scope.launch {
                try {
                    runSsdpDiscovery()
                } finally {
                    delay(1_000L)
                    onScanningChanged(false)
                }
            }
    }

    fun stopDiscovery() {
        scanJob?.cancel()
        scanJob = null
        stopFCastNsdDiscovery()
        releaseMulticastLock()
        onScanningChanged(false)
    }

    fun registerManualFCastDevice(
        hostInput: String,
        portInput: Int = DEFAULT_FCAST_PORT,
    ): FossCastDevice? {
        val trimmed = hostInput.trim()
        if (trimmed.isBlank()) return null
        val host = trimmed.substringBefore(':').trim()
        val port =
            trimmed
                .substringAfter(':', "")
                .toIntOrNull()
                ?.takeIf { it in 1..65535 }
                ?: portInput.coerceIn(1, 65535)
        if (host.isBlank()) return null
        val device =
            FossCastDevice(
                id = "fcast:$host:$port",
                name = "FCast ($host)",
                protocol = FossCastProtocol.FCAST,
                host = host,
                port = port,
                modelName = "Manual FCast Receiver",
            )
        discoveredMap[device.id] = device
        emitDevices()
        return device
    }

    fun currentDevices(): List<FossCastDevice> =
        discoveredMap.values.sortedWith(
            compareBy<FossCastDevice> { it.protocol.ordinal }.thenBy { it.name.lowercase() },
        )

    private fun emitDevices() {
        onDevicesUpdated(currentDevices())
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock =
                wifiManager?.createMulticastLock("SudoicFossCastLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            multicastLock = lock
        }.onFailure { Timber.tag("FossCast").w(it, "MulticastLock unavailable") }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
        multicastLock = null
    }

    @Suppress("DEPRECATION")
    private fun startFCastNsdDiscovery() {
        runCatching {
            val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            val listener =
                object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) = Unit

                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        runCatching {
                            manager.resolveService(
                                serviceInfo,
                                object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(
                                        info: NsdServiceInfo,
                                        errorCode: Int,
                                    ) = Unit

                                    override fun onServiceResolved(info: NsdServiceInfo) {
                                        val host = info.host?.hostAddress ?: return
                                        val port = info.port.takeIf { it > 0 } ?: DEFAULT_FCAST_PORT
                                        val cleanName = info.serviceName?.trim().orEmpty().ifBlank { "FCast ($host)" }
                                        val device =
                                            FossCastDevice(
                                                id = "fcast:$host:$port",
                                                name = cleanName,
                                                protocol = FossCastProtocol.FCAST,
                                                host = host,
                                                port = port,
                                                modelName = "FCast Receiver",
                                            )
                                        discoveredMap[device.id] = device
                                        emitDevices()
                                    }
                                },
                            )
                        }
                    }

                    override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

                    override fun onDiscoveryStopped(serviceType: String) = Unit

                    override fun onStartDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) {
                        Timber.tag("FossCast").w("FCast NSD start failed: %d", errorCode)
                    }

                    override fun onStopDiscoveryFailed(
                        serviceType: String,
                        errorCode: Int,
                    ) = Unit
                }
            nsdListener = listener
            manager.discoverServices(FCAST_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Timber.tag("FossCast").w(it, "FCast NSD discovery failed") }
    }

    private fun stopFCastNsdDiscovery() {
        val manager = nsdManager
        val listener = nsdListener
        nsdManager = null
        nsdListener = null
        if (manager != null && listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
    }

    private suspend fun runSsdpDiscovery() =
        withContext(Dispatchers.IO) {
            val seenLocations = ConcurrentHashMap.newKeySet<String>()
            val searchTargets =
                listOf(
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1",
                )

            var socket: DatagramSocket? = null
            try {
                socket =
                    DatagramSocket().apply {
                        reuseAddress = true
                        soTimeout = 750
                    }
                val multicastGroup = InetAddress.getByName(SSDP_ADDRESS)
                for (st in searchTargets) {
                    val query =
                        "M-SEARCH * HTTP/1.1\r\n" +
                            "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
                            "MAN: \"ssdp:discover\"\r\n" +
                            "MX: 2\r\n" +
                            "ST: $st\r\n" +
                            "\r\n"
                    val payload = query.toByteArray(Charsets.UTF_8)
                    val packet = DatagramPacket(payload, payload.size, multicastGroup, SSDP_PORT)
                    runCatching { socket.send(packet) }
                }

                val deadline = System.currentTimeMillis() + SSDP_SCAN_WINDOW_MS
                val buffer = ByteArray(4096)
                while (isActive && System.currentTimeMillis() < deadline) {
                    val responsePacket = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(responsePacket)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        break
                    }
                    val text = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                    val location = parseSsdpLocation(text) ?: continue
                    if (seenLocations.add(location)) {
                        scope.launch {
                            fetchAndParseDlnaDevice(location)?.let { device ->
                                discoveredMap[device.id] = device
                                emitDevices()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag("FossCast").w(e, "SSDP DLNA discovery error")
            } finally {
                runCatching { socket?.close() }
            }
        }

    private fun parseSsdpLocation(response: String): String? =
        response
            .lineSequence()
            .firstOrNull { it.startsWith("location:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }

    private fun fetchAndParseDlnaDevice(locationUrl: String): FossCastDevice? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(locationUrl)
            connection =
                (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3_000
                    readTimeout = 3_000
                    instanceFollowRedirects = true
                }
            if (connection.responseCode !in 200..299) return null
            val xml = connection.inputStream.bufferedReader().use { it.readText() }
            parseDlnaDescriptionXml(locationUrl, xml)
        } catch (e: Exception) {
            Timber.tag("FossCast").d(e, "Skipping UPnP description %s", locationUrl)
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun parseDlnaDescriptionXml(
        locationUrl: String,
        xml: String,
    ): FossCastDevice? {
        val baseUri = runCatching { URI(locationUrl) }.getOrNull() ?: return null
        val parser =
            XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(StringReader(xml))

        var friendlyName: String? = null
        var modelName: String? = null
        var udn: String? = null
        var inService = false
        var currentServiceType: String? = null
        var currentControlUrl: String? = null
        var avTransportUrl: String? = null
        var renderingControlUrl: String? = null
        var currentTag: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.substringAfter(':')
                    currentTag = tag
                    if (tag.equals("service", ignoreCase = true)) {
                        inService = true
                        currentServiceType = null
                        currentControlUrl = null
                    }
                }

                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        when {
                            !inService && currentTag.equals("friendlyName", ignoreCase = true) && friendlyName == null ->
                                friendlyName = text
                            !inService && currentTag.equals("modelName", ignoreCase = true) && modelName == null ->
                                modelName = text
                            !inService && currentTag.equals("UDN", ignoreCase = true) && udn == null ->
                                udn = text
                            inService && currentTag.equals("serviceType", ignoreCase = true) ->
                                currentServiceType = text
                            inService && currentTag.equals("controlURL", ignoreCase = true) ->
                                currentControlUrl = text
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.substringAfter(':')
                    if (tag.equals("service", ignoreCase = true)) {
                        val svcType = currentServiceType.orEmpty()
                        val ctrl = currentControlUrl
                        if (!ctrl.isNullOrBlank()) {
                            val resolved = resolveControlUrl(baseUri, ctrl)
                            if (svcType.contains("AVTransport", ignoreCase = true)) {
                                avTransportUrl = resolved
                            } else if (svcType.contains("RenderingControl", ignoreCase = true)) {
                                renderingControlUrl = resolved
                            }
                        }
                        inService = false
                        currentServiceType = null
                        currentControlUrl = null
                    }
                    currentTag = null
                }
            }
            event = parser.next()
        }

        val transport = avTransportUrl ?: return null
        val host = baseUri.host ?: return null
        val port = baseUri.port.takeIf { it > 0 } ?: 80
        val name = friendlyName?.takeIf { it.isNotBlank() } ?: modelName ?: "DLNA ($host)"
        val id = "dlna:${udn ?: "$host:$port:$transport"}"

        return FossCastDevice(
            id = id,
            name = name,
            protocol = FossCastProtocol.DLNA,
            host = host,
            port = port,
            avTransportUrl = transport,
            renderingControlUrl = renderingControlUrl,
            modelName = modelName,
        )
    }

    private fun resolveControlUrl(
        baseUri: URI,
        controlUrl: String,
    ): String {
        if (controlUrl.startsWith("http://", ignoreCase = true) || controlUrl.startsWith("https://", ignoreCase = true)) {
            return controlUrl
        }
        return runCatching { baseUri.resolve(controlUrl).toString() }
            .getOrElse {
                val portPart = if (baseUri.port > 0) ":${baseUri.port}" else ""
                val pathPart = if (controlUrl.startsWith("/")) controlUrl else "/$controlUrl"
                "${baseUri.scheme}://${baseUri.host}$portPart$pathPart"
            }
    }
}
