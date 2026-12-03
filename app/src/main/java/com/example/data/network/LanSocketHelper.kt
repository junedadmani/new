package com.example.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.SocketFactory
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class ParsedHostInput(
    val host: String,
    val extractedPort: Int? = null,
    val extractedShareOrPath: String? = null
)

object LanSocketHelper {

    fun parseHostInput(rawInput: String): ParsedHostInput {
        var cleaned = rawInput.trim()
        val schemeIdx = cleaned.indexOf("://")
        if (schemeIdx >= 0) {
            cleaned = cleaned.substring(schemeIdx + 3)
        }
        cleaned = cleaned.replace('\\', '/').trimStart('/')

        val slashIdx = cleaned.indexOf('/')
        val hostPortPart: String
        val pathPart: String?
        if (slashIdx >= 0) {
            hostPortPart = cleaned.substring(0, slashIdx)
            pathPart = cleaned.substring(slashIdx + 1).trim('/').ifBlank { null }
        } else {
            hostPortPart = cleaned
            pathPart = null
        }

        val withoutAuth = hostPortPart.substringAfterLast('@')

        val colonIdx = withoutAuth.lastIndexOf(':')
        val parsedHost: String
        val parsedPort: Int?
        if (colonIdx > 0 && !withoutAuth.startsWith("[")) {
            val candidatePort = withoutAuth.substring(colonIdx + 1).toIntOrNull()
            if (candidatePort != null && candidatePort in 1..65535) {
                parsedHost = withoutAuth.substring(0, colonIdx)
                parsedPort = candidatePort
            } else {
                parsedHost = withoutAuth
                parsedPort = null
            }
        } else {
            parsedHost = withoutAuth
            parsedPort = null
        }

        return ParsedHostInput(
            host = parsedHost.trim(),
            extractedPort = parsedPort,
            extractedShareOrPath = pathPart
        )
    }

    fun isPrivateOrLanHost(rawHost: String): Boolean {
        val host = parseHostInput(rawHost).host.lowercase()
        if (host.isBlank()) return false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || !host.contains('.')) {
            return true
        }
        return isPrivateIpv4(host)
    }

    fun isPrivateIpv4(ip: String): Boolean {
        val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return when {
            parts[0] == 192 && parts[1] == 168 -> true
            parts[0] == 10 -> true
            parts[0] == 172 && parts[1] in 16..31 -> true
            parts[0] == 169 && parts[1] == 254 -> true
            parts[0] == 127 -> true
            else -> false
        }
    }

    fun findLanNetwork(context: Context): Network? {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null

            cm.activeNetwork?.let { active ->
                if (isLanNetwork(cm, active)) return active
            }

            @Suppress("DEPRECATION")
            val all = cm.allNetworks
            for (net in all) {
                if (isLanNetwork(cm, net) && extractLanIpv4(cm, net) != null) {
                    return net
                }
            }
            for (net in all) {
                if (isLanNetwork(cm, net)) return net
            }
            null
        }.getOrNull()
    }

    private fun isLanAlreadyDefaultRoute(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = cm.activeNetwork ?: return false
            isLanNetwork(cm, active)
        }.getOrDefault(false)
    }

    private fun isLanNetwork(cm: ConnectivityManager, network: Network): Boolean {
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val isLanTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        return isLanTransport && !isVpn
    }

    fun extractLanIpv4(cm: ConnectivityManager, network: Network): String? {
        if (!isLanNetwork(cm, network)) return null
        val linkProps = cm.getLinkProperties(network) ?: return null
        for (linkAddr in linkProps.linkAddresses) {
            val addr = linkAddr.address
            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                val host = addr.hostAddress
                if (host != null && isPrivateIpv4(host)) {
                    return host
                }
            }
        }
        return null
    }

    private data class CachedResolvedHost(
        val address: InetAddress,
        val timestampMs: Long
    )

    private const val HOST_CACHE_TTL_MS = 60_000L
    private const val ROUTE_CACHE_TTL_MS = 15_000L
    private val resolvedHostCache = java.util.concurrent.ConcurrentHashMap<String, CachedResolvedHost>()

    fun invalidateHostCache(rawHost: String) {
        val host = parseHostInput(rawHost).host.lowercase()
        if (host.isNotBlank()) {
            resolvedHostCache.remove(host)
        }
    }

    /**
     * Applies low-latency TCP options for SMB and LAN file transfers:
     * disables Nagle's algorithm (eliminates 40-200ms Delayed-ACK stalls per SMB2 request)
     * and expands kernel socket send/receive buffers.
     */
    fun tuneTcpSocket(socket: Socket): Socket {
        runCatching { socket.tcpNoDelay = true }
        runCatching { socket.keepAlive = true }
        runCatching { socket.receiveBufferSize = 512 * 1024 }
        runCatching { socket.sendBufferSize = 512 * 1024 }
        return socket
    }

    /**
     * Returns a SocketFactory for LAN hosts that avoids EPERM (Operation not permitted)
     * on OEM Android devices when binding sockets to a Network handle is disallowed or unnecessary.
     *
     * If Wi-Fi/Ethernet is already the system default route, it creates standard Sockets directly.
     * Otherwise it attempts to bind to the Wi-Fi Network, falling back seamlessly to an unbound Socket
     * if bindSocket() fails with EPERM.
     */
    fun getLanSocketFactory(context: Context, host: String): SocketFactory? {
        if (!isPrivateOrLanHost(host)) return null
        val safeCtx = runCatching { context.applicationContext }.getOrNull() ?: context
        return SafeLanSocketFactory(safeCtx, bindLanIfNeeded = true)
    }

    /**
     * Returns a SocketFactory tailored for SMB connections (LAN binding when needed + TCP_NODELAY
     * and larger TCP window buffers for all hosts).
     */
    fun getSmbSocketFactory(context: Context, host: String): SocketFactory {
        val safeCtx = runCatching { context.applicationContext }.getOrNull() ?: context
        return SafeLanSocketFactory(
            appContext = safeCtx,
            bindLanIfNeeded = isPrivateOrLanHost(host)
        )
    }

    fun createSocketForHost(context: Context, host: String): Socket {
        return getLanSocketFactory(context, host)?.createSocket() ?: tuneTcpSocket(Socket())
    }

    private fun parseIpv4LiteralBytes(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v.toByte()
        }
        return out
    }

    fun resolveHostAddress(context: Context, rawHost: String): InetAddress? {
        val host = parseHostInput(rawHost).host
        if (host.isBlank()) return null
        parseIpv4LiteralBytes(host)?.let { ipv4Bytes ->
            return runCatching { InetAddress.getByAddress(host, ipv4Bytes) }.getOrNull()
        }

        val cacheKey = host.lowercase()
        val now = System.currentTimeMillis()
        resolvedHostCache[cacheKey]?.let { cached ->
            if (now - cached.timestampMs < HOST_CACHE_TTL_MS) {
                return cached.address
            }
        }

        val resolved: InetAddress? = run {
            if (isPrivateOrLanHost(host)) {
                findLanNetwork(context)?.let { net ->
                    val netAddr = runCatching { net.getByName(host) }.getOrNull()
                    if (netAddr != null) return@run netAddr
                }
            }
            runCatching { InetAddress.getByName(host) }.getOrNull()
        }

        if (resolved != null) {
            resolvedHostCache[cacheKey] = CachedResolvedHost(resolved, now)
        }
        return resolved
    }

    private class SafeLanSocketFactory(
        private val appContext: Context,
        private val bindLanIfNeeded: Boolean = true
    ) : SocketFactory() {

        @Volatile
        private var cachedNetwork: Network? = null

        @Volatile
        private var cachedAlreadyDefault: Boolean = false

        @Volatile
        private var cacheTimestampMs: Long = 0L

        private fun createMaybeBoundSocket(): Socket {
            val defaultSocket = tuneTcpSocket(Socket())
            if (!bindLanIfNeeded) {
                return defaultSocket
            }
            val now = System.currentTimeMillis()
            val lanNetwork: Network?
            val alreadyDefault: Boolean
            if (now - cacheTimestampMs < ROUTE_CACHE_TTL_MS) {
                alreadyDefault = cachedAlreadyDefault
                lanNetwork = cachedNetwork
            } else {
                alreadyDefault = isLanAlreadyDefaultRoute(appContext)
                lanNetwork = if (alreadyDefault) null else findLanNetwork(appContext)
                cachedAlreadyDefault = alreadyDefault
                cachedNetwork = lanNetwork
                cacheTimestampMs = now
            }

            if (alreadyDefault) {
                return defaultSocket
            }
            if (lanNetwork != null) {
                val boundResult = runCatching {
                    lanNetwork.bindSocket(defaultSocket)
                    defaultSocket
                }
                if (boundResult.isSuccess) {
                    return defaultSocket
                }
                // EPERM or restricted network: close the failed socket and use a fresh standard Socket
                runCatching { defaultSocket.close() }
                return tuneTcpSocket(Socket())
            }
            return defaultSocket
        }

        override fun createSocket(): Socket = createMaybeBoundSocket()

        override fun createSocket(host: String?, port: Int): Socket {
            val s = createMaybeBoundSocket()
            s.connect(InetSocketAddress(host, port))
            return s
        }

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket {
            val s = createMaybeBoundSocket()
            if (localHost != null) {
                s.bind(InetSocketAddress(localHost, localPort))
            }
            s.connect(InetSocketAddress(host, port))
            return s
        }

        override fun createSocket(host: InetAddress?, port: Int): Socket {
            val s = createMaybeBoundSocket()
            s.connect(InetSocketAddress(host, port))
            return s
        }

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket {
            val s = createMaybeBoundSocket()
            if (localAddress != null) {
                s.bind(InetSocketAddress(localAddress, localPort))
            }
            s.connect(InetSocketAddress(address, port))
            return s
        }
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    fun createLanTrustManager(): X509TrustManager {
        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }

    fun createLanSslSocketFactory(trustManager: X509TrustManager = createLanTrustManager()): SSLSocketFactory {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        return CompatTlsSocketFactory(sslContext.socketFactory)
    }

    fun createCompatSslSocketFactory(): SSLSocketFactory {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, null, SecureRandom())
        return CompatTlsSocketFactory(sslContext.socketFactory)
    }

    private class CompatTlsSocketFactory(
        private val delegate: SSLSocketFactory
    ) : SSLSocketFactory() {

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(): Socket = configure(delegate.createSocket())

        override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
            configure(delegate.createSocket(s, host, port, autoClose))

        override fun createSocket(host: String?, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            configure(delegate.createSocket(host, port, localHost, localPort))

        override fun createSocket(host: InetAddress?, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            configure(delegate.createSocket(address, port, localAddress, localPort))

        private fun configure(socket: Socket): Socket {
            if (socket is javax.net.ssl.SSLSocket) {
                val preferredProtocols = listOf("TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1")
                val supported = socket.supportedProtocols.toSet()
                val enabledProtocols = preferredProtocols.filter { it in supported }
                if (enabledProtocols.isNotEmpty()) {
                    socket.enabledProtocols = enabledProtocols.toTypedArray()
                }
                val supportedCiphers = socket.supportedCipherSuites
                if (supportedCiphers.isNotEmpty()) {
                    socket.enabledCipherSuites = supportedCiphers
                }
            }
            return socket
        }
    }

    @SuppressLint("BadHostnameVerifier")
    fun createLanHostnameVerifier(): HostnameVerifier {
        return HostnameVerifier { _, _ -> true }
    }
}
