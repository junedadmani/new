package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.model.DiscoveredHost
import com.example.model.NetworkProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class LanScanUpdate(
    val isScanning: Boolean,
    val progress: Float,
    val subnetLabel: String,
    val hosts: List<DiscoveredHost>,
    val statusMessage: String
)

/**
 * Discovers file-sharing servers (SMB, SFTP, FTP, WebDAV) on the active local Wi-Fi,
 * Ethernet, or Hotspot subnet using mDNS/NSD and safe TCP probing.
 */
class LanNetworkScanner(private val context: Context) {

    private val probePorts = listOf(
        445 to NetworkProtocol.SMB,
        139 to NetworkProtocol.SMB,
        22 to NetworkProtocol.SFTP,
        2222 to NetworkProtocol.SFTP,
        21 to NetworkProtocol.FTP,
        2121 to NetworkProtocol.FTP,
        5005 to NetworkProtocol.WEBDAV,
        5006 to NetworkProtocol.WEBDAV,
        8080 to NetworkProtocol.WEBDAV,
        8443 to NetworkProtocol.WEBDAV
    )

    private val mdnsServices = listOf(
        "_smb._tcp." to NetworkProtocol.SMB,
        "_webdav._tcp." to NetworkProtocol.WEBDAV,
        "_webdavs._tcp." to NetworkProtocol.WEBDAV,
        "_ftp._tcp." to NetworkProtocol.FTP,
        "_sftp-ssh._tcp." to NetworkProtocol.SFTP
    )

    fun scanNetwork(): Flow<LanScanUpdate> = callbackFlow {
        val lanNetwork = LanSocketHelper.findLanNetwork(context)
        val localIp = detectActiveLanIpv4(lanNetwork)
        val subnetPrefix = localIp?.substringBeforeLast('.')
        val subnetLabel = if (subnetPrefix != null) "$subnetPrefix.0/24" else "No Wi-Fi LAN"

        val foundMap = ConcurrentHashMap<String, DiscoveredHost>()
        var currentProgress = 0.05f

        fun emitState(scanning: Boolean, status: String) {
            trySend(
                LanScanUpdate(
                    isScanning = scanning,
                    progress = currentProgress,
                    subnetLabel = subnetLabel,
                    hosts = foundMap.values.sortedBy { ipSortKey(it.ipAddress) },
                    statusMessage = status
                )
            )
        }

        if (subnetPrefix == null) {
            currentProgress = 1f
            emitState(
                false,
                "Connect to a Wi-Fi or Hotspot network to scan your local LAN, or tap Add Server to connect by IP."
            )
            close()
            return@callbackFlow
        }

        emitState(true, "Scanning $subnetLabel for SMB, FTP, SFTP & WebDAV servers...")

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("skyfiles_lan_scan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        // 1. Listen for mDNS / Bonjour file-sharing broadcasts on the local LAN
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
        val resolveMutex = Mutex()

        if (nsdManager != null) {
            mdnsServices.forEach { (serviceType, protocol) ->
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String?) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                        serviceInfo ?: return
                        launch(Dispatchers.IO) {
                            val resolved = resolveMutex.withLock {
                                withTimeoutOrNull(1800L) {
                                    resolveNsdService(nsdManager, serviceInfo)
                                }
                            } ?: return@launch

                            @Suppress("DEPRECATION")
                            val ip = resolved.host?.hostAddress ?: return@launch
                            if (ip == localIp || !LanSocketHelper.isPrivateIpv4(ip)) return@launch

                            val hostName = resolved.serviceName?.ifBlank { ip } ?: ip
                            val port = resolved.port.takeIf { it > 0 } ?: protocol.defaultPort
                            foundMap.compute(ip) { _, existing ->
                                if (existing == null) {
                                    DiscoveredHost(
                                        ipAddress = ip,
                                        hostName = hostName,
                                        detectedProtocols = setOf(protocol),
                                        primaryPort = port,
                                        discoverySource = "mDNS",
                                        protocolPorts = mapOf(protocol to port)
                                    )
                                } else {
                                    existing.copy(
                                        hostName = if (existing.hostName == ip) hostName else existing.hostName,
                                        detectedProtocols = existing.detectedProtocols + protocol,
                                        discoverySource = "mDNS",
                                        protocolPorts = existing.protocolPorts + (protocol to port)
                                    )
                                }
                            }
                            emitState(true, "Found ${foundMap.size} file server(s) on $subnetLabel")
                        }
                    }

                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
                    override fun onDiscoveryStopped(serviceType: String?) {}
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                }
                val started = runCatching {
                    nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                    true
                }.getOrDefault(false)
                if (started) activeListeners.add(listener)
            }
        }

        // 2. Parallel TCP scan with bounded global socket concurrency to avoid socket exhaustion
        val scanJob = launch(Dispatchers.IO) {
            val targetIps = (1..254)
                .map { "$subnetPrefix.$it" }
                .filter { it != localIp }
            val totalHosts = targetIps.size
            val scannedCount = AtomicInteger(0)
            val socketSemaphore = Semaphore(48)

            coroutineScope {
                targetIps.map { ip ->
                    async(Dispatchers.IO) {
                        val openPairs = probePorts.map { (port, proto) ->
                            async(Dispatchers.IO) {
                                socketSemaphore.withPermit {
                                    if (isPortOpen(ip, port, timeoutMs = 320)) {
                                        port to proto
                                    } else {
                                        null
                                    }
                                }
                            }
                        }.awaitAll().filterNotNull()

                        if (openPairs.isNotEmpty()) {
                            val detected = openPairs.map { it.second }.toSet()
                            val primaryPort = openPairs.first().first
                            val portMap = openPairs
                                .groupBy { it.second }
                                .mapValues { (_, list) -> list.first().first }
                            val resolvedName = withTimeoutOrNull(350L) {
                                runCatching {
                                    val addr = lanNetwork?.let { runCatching { it.getByName(ip) }.getOrNull() }
                                        ?: InetAddress.getByName(ip)
                                    val canonical = addr.canonicalHostName
                                    if (canonical.isNotBlank() && canonical != ip) canonical else ip
                                }.getOrDefault(ip)
                            } ?: ip

                            foundMap.compute(ip) { _, existing ->
                                if (existing == null) {
                                    DiscoveredHost(
                                        ipAddress = ip,
                                        hostName = resolvedName,
                                        detectedProtocols = detected,
                                        primaryPort = primaryPort,
                                        discoverySource = "LAN",
                                        protocolPorts = portMap
                                    )
                                } else {
                                    existing.copy(
                                        detectedProtocols = existing.detectedProtocols + detected,
                                        protocolPorts = existing.protocolPorts + portMap
                                    )
                                }
                            }
                        }

                        val done = scannedCount.incrementAndGet()
                        if (done % 12 == 0 || done == totalHosts || openPairs.isNotEmpty()) {
                            currentProgress = (0.08f + (done.toFloat() / totalHosts) * 0.88f)
                                .coerceAtMost(0.96f)
                            emitState(
                                true,
                                "Scanning $subnetLabel ($done/$totalHosts) • ${foundMap.size} server(s)"
                            )
                        }
                    }
                }.awaitAll()
            }

            if (foundMap.isEmpty()) {
                delay(450L)
            }

            currentProgress = 1f
            val finalMsg = if (foundMap.isEmpty()) {
                "Scan finished on $subnetLabel — no SMB, FTP, SFTP, or WebDAV servers responded. Check sharing settings or tap Add Server."
            } else {
                "Found ${foundMap.size} file server(s) on $subnetLabel. Tap a server to connect."
            }
            emitState(false, finalMsg)
            close()
        }

        awaitClose {
            scanJob.cancel()
            activeListeners.forEach { listener ->
                runCatching { nsdManager?.stopServiceDiscovery(listener) }
            }
            runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
        }
    }

    private suspend fun resolveNsdService(
        nsdManager: NsdManager,
        serviceInfo: NsdServiceInfo
    ): NsdServiceInfo? = suspendCancellableCoroutine { cont ->
        runCatching {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onServiceResolved(resolved: NsdServiceInfo?) {
                    if (cont.isActive) cont.resume(resolved)
                }
            })
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            val socket = LanSocketHelper.createSocketForHost(context, ip)
            socket.use { s ->
                s.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun detectActiveLanIpv4(preferredNetwork: Network?): String? {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                if (preferredNetwork != null) {
                    LanSocketHelper.extractLanIpv4(cm, preferredNetwork)?.let { return it }
                }
                cm.activeNetwork?.let { active ->
                    LanSocketHelper.extractLanIpv4(cm, active)?.let { return it }
                }
                @Suppress("DEPRECATION")
                for (network in cm.allNetworks) {
                    LanSocketHelper.extractLanIpv4(cm, network)?.let { return it }
                }
            }
        }

        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val ifaceName = iface.name.lowercase()
                val isLikelyLan = ifaceName.startsWith("wlan") ||
                    ifaceName.startsWith("eth") ||
                    ifaceName.startsWith("en") ||
                    ifaceName.startsWith("ap") ||
                    ifaceName.startsWith("swlan") ||
                    ifaceName.startsWith("rndis") ||
                    ifaceName.startsWith("wifi")
                if (!isLikelyLan) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val hostAddr = addr.hostAddress
                        if (hostAddr != null && LanSocketHelper.isPrivateIpv4(hostAddr)) {
                            return hostAddr
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun ipSortKey(ip: String): Long {
        val parts = ip.split('.').mapNotNull { it.toLongOrNull() }
        if (parts.size != 4) return Long.MAX_VALUE
        return (parts[0] shl 24) + (parts[1] shl 16) + (parts[2] shl 8) + parts[3]
    }
}
