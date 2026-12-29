package com.dahuacam.viewer.network

import android.content.Context
import android.net.wifi.WifiManager
import com.dahuacam.viewer.logging.AppLogger
import com.dahuacam.viewer.model.CameraBrand
import com.dahuacam.viewer.model.CameraChannel
import com.dahuacam.viewer.model.DiscoveredDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object LanScanner {

    private val probePorts = listOf(554, 37777, 8000, 80, 8899)

    data class LocalNetworkInfo(
        val deviceIp: String,
        val subnetPrefix: String,
        val hasVpnTunnel: Boolean = false
    )

    fun detectLocalNetwork(): LocalNetworkInfo? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var foundLan: LocalNetworkInfo? = null
            var hasVpn = false
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val ifName = ni.name.lowercase()
                if (ifName.startsWith("tun") || ifName.startsWith("wg") || ifName.contains("tailscale")) {
                    hasVpn = true
                }
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("100.") && hasVpn) {
                            // Tailscale CGNAT address detected
                            hasVpn = true
                        }
                        if (foundLan == null && (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))) {
                            foundLan = LocalNetworkInfo(
                                deviceIp = ip,
                                subnetPrefix = ip.substringBeforeLast("."),
                                hasVpnTunnel = hasVpn
                            )
                        }
                    }
                }
            }
            foundLan?.copy(hasVpnTunnel = hasVpn) ?: if (hasVpn) {
                LocalNetworkInfo(deviceIp = "VPN", subnetPrefix = "", hasVpnTunnel = true)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pure decision helper for whether the device is away from home,
     * including disambiguating office/cafe Wi-Fi networks that share the same
     * 192.168.1.x subnet as the home Viettel/FPT/VNPT modem.
     *
     * Returns Pair(isAwayFromHome, isSameSubnetAway).
     */
    fun evaluateAwayStatus(
        subnetMatchesHome: Boolean,
        hasExternalVpn: Boolean,
        isCellularOnly: Boolean,
        hasLanInfo: Boolean,
        hasConfiguredCameras: Boolean,
        homeCameraLanReachable: Boolean
    ): Pair<Boolean, Boolean> {
        if (hasExternalVpn) return false to false
        if (isCellularOnly || !hasLanInfo) return true to false
        if (!subnetMatchesHome) return true to false
        if (hasConfiguredCameras && !homeCameraLanReachable) {
            return true to true
        }
        return false to false
    }

    /**
     * Quickly probes up to 4 real configured cameras on local Wi-Fi/LAN in parallel
     * (850ms timeout) to verify whether a 192.168.1.x Wi-Fi is actually the user's home Wi-Fi
     * rather than an office/cafe Wi-Fi sharing the same subnet prefix.
     */
    suspend fun isHomeCameraLanReachable(
        cameras: List<CameraChannel>,
        timeoutMs: Int = 850
    ): Boolean = withContext(Dispatchers.IO) {
        val targets = cameras
            .filter {
                it.enabled &&
                    it.password.isNotBlank() &&
                    it.ip.trim().count { c -> c == '.' } == 3 &&
                    !it.ip.contains("xxx", ignoreCase = true)
            }
            .take(4)
        if (targets.isEmpty()) return@withContext true

        coroutineScope {
            val checks = targets.map { cam ->
                async {
                    val ip = cam.ip.trim()
                    val port = cam.rtspPort.coerceIn(1, 65535)
                    runCatching {
                        Socket().use { s ->
                            s.connect(InetSocketAddress(ip, port), timeoutMs)
                            true
                        }
                    }.getOrDefault(false)
                }
            }
            checks.awaitAll().any { it }
        }
    }

    suspend fun scanWifiAndLan(
        context: Context,
        subnetPrefix: String,
        onProgress: (phaseLabel: String, progress: Float) -> Unit,
        onDeviceFound: (DiscoveredDevice) -> Unit
    ): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        val foundMap = ConcurrentHashMap<String, DiscoveredDevice>()
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("CamLanDiscoveryLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        fun mergeAndEmit(incoming: DiscoveredDevice) {
            val merged = foundMap.compute(incoming.ip) { _, existing ->
                if (existing == null) {
                    incoming
                } else {
                    val ports = (existing.openPorts + incoming.openPorts).distinct().sorted()
                    val model = incoming.modelName.ifBlank { existing.modelName }
                    val brand = when {
                        existing.suggestedBrand == CameraBrand.IMOU || incoming.suggestedBrand == CameraBrand.IMOU -> CameraBrand.IMOU
                        existing.suggestedBrand == CameraBrand.EZVIZ || incoming.suggestedBrand == CameraBrand.EZVIZ -> CameraBrand.EZVIZ
                        else -> incoming.suggestedBrand
                    }
                    val method = if (existing.discoveryMethod.contains(incoming.discoveryMethod)) {
                        existing.discoveryMethod
                    } else {
                        "${existing.discoveryMethod} + ${incoming.discoveryMethod}"
                    }
                    val type = when {
                        model.isNotBlank() -> "${brand.label} ($model)"
                        incoming.guessedType.length >= existing.guessedType.length -> incoming.guessedType
                        else -> existing.guessedType
                    }
                    existing.copy(
                        openPorts = ports,
                        modelName = model,
                        discoveryMethod = method,
                        guessedType = type,
                        suggestedBrand = brand
                    )
                }
            }
            if (merged != null) {
                onDeviceFound(merged)
            }
        }

        try {
            AppLogger.i("SCAN", "Bắt đầu quét Wi-Fi/LAN trên dải $subnetPrefix.1-254")
            // Phase 1: Fast UDP Discovery (ONVIF WS-Discovery + Ezviz SADP + Dahua/Imou)
            onProgress("Đang quét nhanh ONVIF / Ezviz SADP / Imou Wi-Fi...", 0.1f)
            coroutineScope {
                launch { runOnvifWsDiscovery(::mergeAndEmit) }
                launch { runEzvizSadpDiscovery(::mergeAndEmit) }
                launch { runDahuaImouUdpDiscovery(::mergeAndEmit) }
            }

            // Phase 2: Deep TCP Subnet Probe (.1 .. .254)
            onProgress("Đang quét sâu dải mạng $subnetPrefix.1 - 254...", 0.25f)
            val total = 254
            val scanned = AtomicInteger(0)
            val semaphore = Semaphore(56)

            coroutineScope {
                (1..total).map { hostPart ->
                    async {
                        semaphore.withPermit {
                            val ip = "$subnetPrefix.$hostPart"
                            val openPorts = mutableListOf<Int>()
                            for (port in probePorts) {
                                if (isPortOpen(ip, port, timeoutMs = 190)) {
                                    openPorts += port
                                }
                            }
                            val done = scanned.incrementAndGet()
                            if (done % 5 == 0 || done == total) {
                                val pct = 0.25f + (done.toFloat() / total.toFloat()) * 0.75f
                                onProgress("Đang quét $subnetPrefix.$done / 254...", pct)
                            }
                            if (openPorts.contains(554) || openPorts.contains(37777) || openPorts.contains(8000)) {
                                val rtspServerBanner = if (openPorts.contains(554)) probeRtspServerBanner(ip, 554) else ""
                                val dev = classifyTcpDevice(ip, openPorts, rtspServerBanner)
                                mergeAndEmit(dev)
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            runCatching { multicastLock?.release() }
        }

        val sorted = foundMap.values.sortedBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 }
        AppLogger.i("SCAN", "Quét xong: tìm thấy ${sorted.size} thiết bị (${sorted.joinToString { "${it.ip}[${it.suggestedBrand.label}]" }})")
        sorted
    }

    private fun runOnvifWsDiscovery(onFound: (DiscoveredDevice) -> Unit) {
        val uuid = UUID.randomUUID().toString()
        val probeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
                <e:Header>
                    <w:MessageID>uuid:$uuid</w:MessageID>
                    <w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                    <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
                </e:Header>
                <e:Body>
                    <d:Probe>
                        <d:Types>dn:NetworkVideoTransmitter</d:Types>
                    </d:Probe>
                </e:Body>
            </e:Envelope>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                socket.send(DatagramPacket(probeXml, probeXml.size, group, 3702))

                val deadline = System.currentTimeMillis() + 2000L
                val buf = ByteArray(8192)
                while (System.currentTimeMillis() < deadline) {
                    val resp = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(resp)
                        val senderIp = resp.address.hostAddress ?: continue
                        val xml = String(resp.data, 0, resp.length, Charsets.UTF_8)
                        val lower = xml.lowercase()
                        val brand = when {
                            lower.contains("dahua") || lower.contains("imou") || lower.contains("lechange") -> CameraBrand.IMOU
                            lower.contains("ezviz") || lower.contains("hikvision") -> CameraBrand.EZVIZ
                            else -> CameraBrand.ONVIF
                        }
                        val model = Regex("""onvif://www\.onvif\.org/(?:name|hardware)/([^\s<]+)""")
                            .find(xml)?.groupValues?.getOrNull(1)?.replace("%20", " ") ?: ""
                        onFound(
                            DiscoveredDevice(
                                ip = senderIp,
                                openPorts = listOf(80, 554),
                                modelName = model,
                                discoveryMethod = "ONVIF",
                                guessedType = if (model.isNotBlank()) "Camera ${brand.label} ($model)" else "Camera ${brand.label} (ONVIF)",
                                suggestedBrand = brand
                            )
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            }
        }
    }

    private fun runEzvizSadpDiscovery(onFound: (DiscoveredDevice) -> Unit) {
        val uuid = UUID.randomUUID().toString().uppercase()
        val sadpProbe = """<?xml version="1.0" encoding="utf-8"?><Probe><Uuid>$uuid</Uuid><Types>inquiry</Types></Probe>"""
            .toByteArray(Charsets.UTF_8)

        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                socket.send(DatagramPacket(sadpProbe, sadpProbe.size, group, 37020))

                val deadline = System.currentTimeMillis() + 2000L
                val buf = ByteArray(8192)
                while (System.currentTimeMillis() < deadline) {
                    val resp = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(resp)
                        val xml = String(resp.data, 0, resp.length, Charsets.UTF_8)
                        val ipFromXml = Regex("""<IPv4Address>([^<]+)</IPv4Address>""").find(xml)?.groupValues?.getOrNull(1)?.trim()
                        val ip = ipFromXml?.takeIf { it.isNotBlank() } ?: resp.address.hostAddress ?: continue
                        val model = Regex("""<DeviceDescription>([^<]+)</DeviceDescription>""").find(xml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        onFound(
                            DiscoveredDevice(
                                ip = ip,
                                openPorts = listOf(554, 8000),
                                modelName = model,
                                discoveryMethod = "Ezviz SADP",
                                guessedType = if (model.isNotBlank()) "Camera Ezviz ($model)" else "Camera Ezviz / Hikvision",
                                suggestedBrand = CameraBrand.EZVIZ
                            )
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            }
        }
    }

    private fun runDahuaImouUdpDiscovery(onFound: (DiscoveredDevice) -> Unit) {
        val jsonBody = """{"method":"DHDiscover.search","params":{"mac":"","uni":1}}""".toByteArray(Charsets.UTF_8)
        // Dahua DHIP discovery packet header (32 bytes) + JSON body
        val packetBytes = ByteArray(32 + jsonBody.size)
        packetBytes[0] = 0x20
        packetBytes[4] = 0x44; packetBytes[5] = 0x48; packetBytes[6] = 0x49; packetBytes[7] = 0x50 // DHIP
        val len = jsonBody.size
        packetBytes[16] = (len and 0xFF).toByte()
        packetBytes[17] = ((len shr 8) and 0xFF).toByte()
        packetBytes[24] = (len and 0xFF).toByte()
        packetBytes[25] = ((len shr 8) and 0xFF).toByte()
        System.arraycopy(jsonBody, 0, packetBytes, 32, len)

        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 450
                val multicastAddr = InetAddress.getByName("239.255.255.251")
                socket.send(DatagramPacket(packetBytes, packetBytes.size, multicastAddr, 37810))

                val deadline = System.currentTimeMillis() + 1800L
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val resp = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(resp)
                        val senderIp = resp.address.hostAddress ?: continue
                        val payload = String(resp.data, 0, resp.length, Charsets.UTF_8)
                        val model = Regex(""""DeviceType"\s*:\s*"([^"]+)"""").find(payload)?.groupValues?.getOrNull(1).orEmpty()
                        onFound(
                            DiscoveredDevice(
                                ip = senderIp,
                                openPorts = listOf(554, 37777),
                                modelName = model,
                                discoveryMethod = "Imou/Dahua",
                                guessedType = if (model.isNotBlank()) "Camera Imou ($model)" else "Camera Imou / Dahua",
                                suggestedBrand = CameraBrand.IMOU
                            )
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            }
        }
    }

    private fun probeRtspServerBanner(ip: String, port: Int): String {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 220)
                socket.soTimeout = 250
                val req = "OPTIONS rtsp://$ip:$port/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: CamLANViewer\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val sb = StringBuilder()
                var lines = 0
                while (lines < 8) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    sb.appendLine(line)
                    lines++
                }
                sb.toString()
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun classifyTcpDevice(ip: String, ports: List<Int>, rtspBanner: String): DiscoveredDevice {
        val lowerBanner = rtspBanner.lowercase()
        val hasDahuaPort = ports.contains(37777)
        val hasEzvizPort = ports.contains(8000)

        return when {
            hasDahuaPort || lowerBanner.contains("dahua") || lowerBanner.contains("imou") -> DiscoveredDevice(
                ip = ip,
                openPorts = ports,
                discoveryMethod = "TCP/RTSP",
                guessedType = "Camera Imou / Dahua Wi-Fi",
                suggestedBrand = CameraBrand.IMOU
            )
            hasEzvizPort || lowerBanner.contains("hik") || lowerBanner.contains("ezviz") -> DiscoveredDevice(
                ip = ip,
                openPorts = ports,
                discoveryMethod = "TCP/RTSP",
                guessedType = "Camera Ezviz / Hikvision Wi-Fi",
                suggestedBrand = CameraBrand.EZVIZ
            )
            else -> DiscoveredDevice(
                ip = ip,
                openPorts = ports,
                discoveryMethod = "TCP/RTSP",
                guessedType = "Camera IP (RTSP Port 554)",
                suggestedBrand = CameraBrand.EZVIZ
            )
        }
    }
}
