package com.example.data.network

import android.content.Context
import com.example.data.FileUtils
import com.example.data.StreamDataSource
import com.example.data.TransferControl
import com.example.data.TransferStreamHelper
import com.example.model.FileEntry
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.security.jce.JceSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.ArrayDeque
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class SmbClientEngine(private val context: Context) {

    internal data class SmbAttemptConfig(
        val encryptData: Boolean,
        val multiProtocolNegotiate: Boolean,
        val useJceProvider: Boolean,
        val dfsEnabled: Boolean,
        val smb2Only: Boolean = false,
        val usePermissiveNtlm: Boolean = false,
        val ntlmIntegrity: Boolean = true
    )

    private data class WinningProfile(
        val attempt: SmbAttemptConfig,
        val authContext: AuthenticationContext
    )

    private class PooledSmbSession(
        val client: SMBClient,
        val connection: Connection,
        val session: Session,
        val profile: WinningProfile,
        val shares: ConcurrentHashMap<String, DiskShare> = ConcurrentHashMap()
    ) {
        private val shareConnectLock = Any()
        private val activeOps = AtomicInteger(0)
        private val retired = AtomicBoolean(false)
        private val closed = AtomicBoolean(false)
        private val lastUsedAtMs = AtomicLong(System.currentTimeMillis())
        private val retiredShares = java.util.Collections.synchronizedList(mutableListOf<DiskShare>())

        fun isAlive(): Boolean {
            if (retired.get() || closed.get()) return false
            if (!connection.isConnected) return false
            val idleMs = System.currentTimeMillis() - lastUsedAtMs.get()
            return idleMs < MAX_IDLE_SESSION_MS
        }

        fun touch() {
            lastUsedAtMs.set(System.currentTimeMillis())
        }

        fun tryEnterUse(): Boolean {
            if (retired.get() || closed.get() || !connection.isConnected) return false
            activeOps.incrementAndGet()
            if (retired.get() || closed.get() || !connection.isConnected) {
                exitUse()
                return false
            }
            touch()
            return true
        }

        fun exitUse() {
            touch()
            if (activeOps.decrementAndGet() <= 0 && retired.get()) {
                closeInternal()
            }
        }

        fun getOrConnectShare(shareName: String): DiskShare {
            shares[shareName]?.let { existing ->
                if (existing.isConnected) return existing
            }
            synchronized(shareConnectLock) {
                shares[shareName]?.let { existing ->
                    if (existing.isConnected) return existing
                    shares.remove(shareName, existing)
                    retiredShares.add(existing)
                }
                val connected = session.connectShare(shareName) as? DiskShare
                    ?: throw IllegalStateException("'$shareName' is not a file share.")
                shares[shareName] = connected
                return connected
            }
        }

        fun invalidateShare(shareName: String, share: DiskShare) {
            if (shares.remove(shareName, share)) {
                if (activeOps.get() <= 1) {
                    runCatching { share.close() }
                } else {
                    retiredShares.add(share)
                }
            }
        }

        fun retire(forceCloseNow: Boolean = false) {
            retired.set(true)
            if (forceCloseNow || activeOps.get() <= 0) {
                closeInternal()
            }
        }

        private fun closeInternal() {
            if (!closed.compareAndSet(false, true)) return
            val activeShares = shares.values.toList()
            shares.clear()
            activeShares.forEach { runCatching { it.close() } }
            val extraShares = synchronized(retiredShares) {
                val copy = retiredShares.toList()
                retiredShares.clear()
                copy
            }
            extraShares.forEach { runCatching { it.close() } }
            runCatching { session.close() }
            runCatching { connection.close(true) }
            runCatching { client.close() }
        }
    }

    private data class CachedShareList(
        val shares: List<SmbShareInfo>,
        val timestampMs: Long
    )

    companion object {
        private const val MAX_IDLE_SESSION_MS = 120_000L
        private const val NT_STATUS_CANNOT_DELETE = 0xC0000121L
        private const val NT_STATUS_FILE_CLOSED = 0xC0000128L
        private const val NT_STATUS_USER_SESSION_DELETED = 0xC0000203L
        private const val NT_STATUS_CONNECTION_DISCONNECTED = 0xC000020CL
        private const val NT_STATUS_INVALID_INFO_CLASS = 0xC0000003L

        internal fun isShareOrConnectionError(t: Throwable): Boolean {
            for (cause in generateSequence(t) { it.cause }) {
                if (cause is CancellationException) return false
                if (cause is SMBApiException) {
                    val code = cause.statusCode
                    val status = cause.status
                    if (status == NtStatus.STATUS_NETWORK_NAME_DELETED ||
                        code == NT_STATUS_USER_SESSION_DELETED ||
                        code == NT_STATUS_CONNECTION_DISCONNECTED ||
                        code == NT_STATUS_FILE_CLOSED
                    ) {
                        return true
                    }
                }
                if (cause is TransportException ||
                    cause is EOFException ||
                    cause is SocketException ||
                    cause is SocketTimeoutException ||
                    cause is TimeoutException
                ) {
                    return true
                }
                val msg = cause.message?.lowercase().orEmpty()
                if (msg.contains("already been closed") ||
                    msg.contains("disc closed") ||
                    msg.contains("diskshare") ||
                    msg.contains("share is closed") ||
                    msg.contains("share is disconnected") ||
                    msg.contains("tree is disconnected") ||
                    msg.contains("transport is disconnected") ||
                    msg.contains("transport got disconnected") ||
                    msg.contains("connection closed") ||
                    msg.contains("socket closed") ||
                    msg.contains("broken pipe") ||
                    msg.contains("connection reset") ||
                    msg.contains("status_network_name_deleted") ||
                    msg.contains("status_user_session_deleted") ||
                    msg.contains("status_connection_disconnected") ||
                    msg.contains("status_file_closed") ||
                    msg.contains("status_invalid_handle") ||
                    msg.contains("timed out")
                ) {
                    return true
                }
                if (cause is SMBRuntimeException && cause !is SMBApiException) {
                    if (msg.contains("closed") || msg.contains("disconnect") || msg.contains("timeout")) {
                        return true
                    }
                }
            }
            return false
        }
    }

    private val bcProvider by lazy { BCSecurityProvider() }
    private val jceProvider by lazy { JceSecurityProvider() }
    private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val winningProfiles = ConcurrentHashMap<String, WinningProfile>()
    private val browseSessions = ConcurrentHashMap<String, PooledSmbSession>()
    private val browseLocks = ConcurrentHashMap<String, Any>()
    private val fallbackShareCache = ConcurrentHashMap<String, CachedShareList>()

    internal fun isCustomSmbPort(port: Int): Boolean = port !in listOf(445, 139)

    internal fun buildSmbConfig(
        host: String,
        encryptData: Boolean,
        useJceProvider: Boolean = false,
        multiProtocolNegotiate: Boolean = false,
        dfsEnabled: Boolean = false,
        smb2Only: Boolean = false,
        usePermissiveNtlm: Boolean = false,
        ntlmIntegrity: Boolean = true,
        forBulkTransfer: Boolean = false,
        port: Int = 445
    ): SmbConfig {
        val dialects = if (smb2Only && !encryptData) {
            listOf(SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)
        } else {
            listOf(
                SMB2Dialect.SMB_3_1_1,
                SMB2Dialect.SMB_3_0_2,
                SMB2Dialect.SMB_3_0,
                SMB2Dialect.SMB_2_1,
                SMB2Dialect.SMB_2_0_2
            )
        }
        val customPort = isCustomSmbPort(port)
        // Custom-port SMB servers (e.g. 4445) often grant limited SMB2 credits or stall on 2MB
        // multi-credit packets and 45-60s disconnects. Keep 64KB single-credit frames there while
        // preserving 2MB bulk buffers for standard port 445 NAS servers like TrueNAS.
        val smbBufferBytes = if (customPort) 64 * 1024 else 2 * 1024 * 1024
        val requestTimeoutSec = when {
            customPort && forBulkTransfer -> 20L
            customPort -> 15L
            forBulkTransfer -> 45L
            else -> 15L
        }
        val socketTimeoutSec = when {
            customPort && forBulkTransfer -> 30L
            customPort -> 25L
            forBulkTransfer -> 60L
            else -> 25L
        }
        val builder = SmbConfig.builder()
            .withDialects(dialects)
            .withSecurityProvider(if (useJceProvider) jceProvider else bcProvider)
            .withEncryptData(encryptData)
            .withMultiProtocolNegotiate(multiProtocolNegotiate)
            .withDfsEnabled(dfsEnabled)
            .withSigningRequired(false)
            .withBufferSize(smbBufferBytes)
            .withTimeout(requestTimeoutSec, TimeUnit.SECONDS)
            .withSoTimeout(socketTimeoutSec, TimeUnit.SECONDS)
            .withSocketFactory(LanSocketHelper.getSmbSocketFactory(context, host))

        if (usePermissiveNtlm) {
            builder.withAuthenticators(CompatNtlmAuthenticator.Factory())
        }
        if (!ntlmIntegrity) {
            builder.withNtlmConfig().withIntegrity(false)
        }

        return builder.build()
    }

    private fun createClient(
        host: String,
        port: Int,
        attempt: SmbAttemptConfig,
        forBulkTransfer: Boolean = false
    ): SMBClient =
        SMBClient(
            buildSmbConfig(
                host = host,
                encryptData = attempt.encryptData,
                useJceProvider = attempt.useJceProvider,
                multiProtocolNegotiate = attempt.multiProtocolNegotiate,
                dfsEnabled = attempt.dfsEnabled,
                smb2Only = attempt.smb2Only,
                usePermissiveNtlm = attempt.usePermissiveNtlm,
                ntlmIntegrity = attempt.ntlmIntegrity,
                forBulkTransfer = forBulkTransfer,
                port = port
            )
        )

    internal fun buildAttemptMatrix(conn: NetworkConnection): List<SmbAttemptConfig> {
        val isGuest = conn.isAnonymous || conn.username.isBlank()
        val isCustomPort = conn.port !in listOf(445, 139)
        return when {
            isGuest && isCustomPort -> {
                // Custom-port SMB servers (e.g. port 4445) frequently omit 128-bit NTLM flags or use SMB2.1:
                // start with permissive NTLM (which still delegates to stock NTLM if 128-bit is present)
                // to connect immediately on the first try without wasting round-trips.
                listOf(
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = true, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = true, useJceProvider = false, dfsEnabled = false, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = false),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true)
                )
            }
            isGuest -> {
                // Standard port 445/139 guest sessions: stock SMBJ first, then permissive NTLM & SMB2.1 fallbacks.
                listOf(
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = true, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = true, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = true, useJceProvider = false, dfsEnabled = false, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = false)
                )
            }
            else -> {
                // Signed-in user accounts: preserve standard 445 behavior first (stock NTLM + SMB3 encryption,
                // then unencrypted SMB2/3 & DFS), then permissive NTLM + SMB2.1/2.0.2 / multi-protocol.
                listOf(
                    SmbAttemptConfig(encryptData = true, multiProtocolNegotiate = false, useJceProvider = true, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = true, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = true, smb2Only = false, usePermissiveNtlm = false, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = false, useJceProvider = false, dfsEnabled = false, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = true),
                    SmbAttemptConfig(encryptData = false, multiProtocolNegotiate = true, useJceProvider = false, dfsEnabled = true, smb2Only = true, usePermissiveNtlm = true, ntlmIntegrity = false)
                )
            }
        }
    }

    private fun shouldRetryAttempt(t: Throwable, isGuest: Boolean, attempt: SmbAttemptConfig): Boolean {
        if (t is CancellationException ||
            t is UnknownHostException ||
            t is ConnectException ||
            t is SocketTimeoutException
        ) {
            return false
        }
        if (isGuest || attempt.encryptData) {
            return true
        }
        val msg = generateSequence(t) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
            .lowercase()
        if (msg.contains("status_wrong_password") ||
            msg.contains("status_account_disabled") ||
            (!attempt.usePermissiveNtlm && msg.contains("status_logon_failure"))
        ) {
            return false
        }
        return true
    }

    private fun resolveTargetHostAndPort(conn: NetworkConnection): Pair<String, Int> {
        val parsed = LanSocketHelper.parseHostInput(conn.host)
        val rawHost = parsed.host.ifBlank { conn.host.trim() }
        val resolvedHost = LanSocketHelper.resolveHostAddress(context, rawHost)?.hostAddress ?: rawHost
        val port = parsed.extractedPort ?: conn.port
        return resolvedHost to port
    }

    private fun poolKey(host: String, port: Int, conn: NetworkConnection): String {
        val isGuest = conn.isAnonymous || conn.username.isBlank()
        return "$host:$port:$isGuest:${conn.username.trim()}:${conn.password.hashCode()}"
    }

    private fun buildAuthContext(conn: NetworkConnection): AuthenticationContext {
        if (conn.isAnonymous || conn.username.isBlank()) {
            return AuthenticationContext.guest()
        }
        val trimmedUser = conn.username.trim()
        return when {
            trimmedUser.contains("\\") -> {
                val parts = trimmedUser.split("\\", limit = 2)
                AuthenticationContext(parts[1], conn.password.toCharArray(), parts[0])
            }
            trimmedUser.contains("@") -> {
                val parts = trimmedUser.split("@", limit = 2)
                AuthenticationContext(parts[0], conn.password.toCharArray(), parts[1])
            }
            else -> {
                AuthenticationContext(trimmedUser, conn.password.toCharArray(), null)
            }
        }
    }

    private fun guestAuthCandidates(): List<AuthenticationContext> = listOf(
        AuthenticationContext.guest(),
        AuthenticationContext.anonymous(),
        AuthenticationContext("guest", CharArray(0), null)
    )

    private fun orderedProfilePairs(conn: NetworkConnection, key: String): List<WinningProfile> {
        val isGuest = conn.isAnonymous || conn.username.isBlank()
        val authCandidates = if (isGuest) guestAuthCandidates() else listOf(buildAuthContext(conn))
        val attempts = buildAttemptMatrix(conn)
        val all = buildList {
            for (attempt in attempts) {
                for (auth in authCandidates) {
                    add(WinningProfile(attempt, auth))
                }
            }
        }
        val cached = winningProfiles[key] ?: return all
        return buildList {
            add(cached)
            all.forEach { candidate ->
                val sameAuth = candidate.authContext.username == cached.authContext.username &&
                    candidate.authContext.domain == cached.authContext.domain &&
                    candidate.authContext.password.contentEquals(cached.authContext.password)
                if (candidate.attempt != cached.attempt || !sameAuth) {
                    add(candidate)
                }
            }
        }
    }

    private fun evictSession(
        pool: ConcurrentHashMap<String, PooledSmbSession>,
        key: String,
        target: PooledSmbSession,
        forceCloseNow: Boolean = false
    ) {
        pool.remove(key, target)
        if (forceCloseNow) {
            teardownScope.launch {
                target.retire(forceCloseNow = true)
            }
        } else {
            target.retire(forceCloseNow = false)
        }
    }

    private fun openFreshSession(
        conn: NetworkConnection,
        targetHost: String,
        targetPort: Int,
        key: String,
        forBulkTransfer: Boolean,
        control: TransferControl?
    ): PooledSmbSession {
        val isGuest = conn.isAnonymous || conn.username.isBlank()
        val profiles = orderedProfilePairs(conn, key)
        var firstError: Throwable? = null
        var bestApiError: SMBApiException? = null

        for ((idx, profile) in profiles.withIndex()) {
            control?.checkCancelled()
            val client = createClient(
                host = targetHost,
                port = targetPort,
                attempt = profile.attempt,
                forBulkTransfer = forBulkTransfer
            )
            var connection: Connection? = null
            var session: Session? = null
            try {
                connection = client.connect(targetHost, targetPort)
                session = connection.authenticate(profile.authContext)
                val fresh = PooledSmbSession(client, connection, session, profile)
                winningProfiles[key] = profile
                return fresh
            } catch (t: Throwable) {
                runCatching { session?.close() }
                runCatching { connection?.close() }
                runCatching { client.close() }
                if (t is CancellationException) throw t
                if (firstError == null) firstError = t
                if (t is SMBApiException) bestApiError = t
                if (!shouldRetryAttempt(t, isGuest, profile.attempt)) {
                    winningProfiles.remove(key)
                    LanSocketHelper.invalidateHostCache(conn.host)
                    throw t
                }
                if (idx == profiles.lastIndex) {
                    winningProfiles.remove(key)
                    LanSocketHelper.invalidateHostCache(conn.host)
                    throw bestApiError ?: firstError ?: t
                }
            }
        }
        throw bestApiError ?: firstError ?: IllegalStateException("SMB connection failed.")
    }

    private fun acquireOrCreateSession(
        pool: ConcurrentHashMap<String, PooledSmbSession>,
        locks: ConcurrentHashMap<String, Any>,
        conn: NetworkConnection,
        targetHost: String,
        targetPort: Int,
        key: String,
        forBulkTransfer: Boolean,
        control: TransferControl?
    ): PooledSmbSession {
        val lock = locks.computeIfAbsent(key) { Any() }
        synchronized(lock) {
            control?.checkCancelled()
            pool[key]?.let { existing ->
                if (existing.isAlive() && existing.tryEnterUse()) {
                    return existing
                }
                pool.remove(key, existing)
                existing.retire()
            }
            val fresh = openFreshSession(
                conn = conn,
                targetHost = targetHost,
                targetPort = targetPort,
                key = key,
                forBulkTransfer = forBulkTransfer,
                control = control
            )
            pool[key] = fresh
            if (!fresh.tryEnterUse()) {
                pool.remove(key, fresh)
                fresh.retire()
                throw IllegalStateException("SMB session closed immediately after connect.")
            }
            return fresh
        }
    }

    private inline fun <T> withPooledSession(
        conn: NetworkConnection,
        block: (PooledSmbSession, String) -> T
    ): T {
        val (targetHost, targetPort) = resolveTargetHostAndPort(conn)
        val key = poolKey(targetHost, targetPort, conn)

        for (attemptIdx in 0..2) {
            val pooled = acquireOrCreateSession(
                pool = browseSessions,
                locks = browseLocks,
                conn = conn,
                targetHost = targetHost,
                targetPort = targetPort,
                key = key,
                forBulkTransfer = false,
                control = null
            )
            try {
                return block(pooled, targetHost)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                val shouldRetry = isShareOrConnectionError(t) || !pooled.isAlive()
                if (!shouldRetry || attemptIdx == 2) {
                    if (shouldRetry) evictSession(browseSessions, key, pooled)
                    throw t
                }
                evictSession(browseSessions, key, pooled)
            } finally {
                pooled.exitUse()
            }
        }
        error("Unreachable")
    }

    private inline fun <T> withPooledShare(
        conn: NetworkConnection,
        shareName: String,
        control: TransferControl? = null,
        maxAttempts: Int = 3,
        canRetryAfterStart: () -> Boolean = { true },
        block: (DiskShare) -> T
    ): T {
        if (shareName.isBlank()) {
            throw IllegalArgumentException(
                "Open an SMB shared folder first before modifying or uploading files."
            )
        }
        control?.checkCancelled()
        val (targetHost, targetPort) = resolveTargetHostAndPort(conn)
        val key = poolKey(targetHost, targetPort, conn)

        for (attemptIdx in 0 until maxAttempts) {
            control?.checkCancelled()
            val pooled = acquireOrCreateSession(
                pool = browseSessions,
                locks = browseLocks,
                conn = conn,
                targetHost = targetHost,
                targetPort = targetPort,
                key = key,
                forBulkTransfer = false,
                control = control
            )
            val cancelHook = control?.let { ctrl ->
                Closeable { evictSession(browseSessions, key, pooled, forceCloseNow = true) }.also { hook ->
                    ctrl.register(hook)
                }
            }
            var share: DiskShare? = null
            var enteredBlock = false
            try {
                share = pooled.getOrConnectShare(shareName)
                enteredBlock = true
                return block(share)
            } catch (t: Throwable) {
                if (t is CancellationException || control?.isCancelled?.get() == true) {
                    throw if (t is CancellationException) t else CancellationException("Transfer cancelled by user")
                }
                val currentShare = share
                val shareOrConnLost = isShareOrConnectionError(t) ||
                    (currentShare != null && !currentShare.isConnected) ||
                    !pooled.isAlive()
                if (!shareOrConnLost || (enteredBlock && !canRetryAfterStart())) {
                    if (shareOrConnLost) {
                        if (currentShare != null) pooled.invalidateShare(shareName, currentShare)
                        evictSession(browseSessions, key, pooled)
                    }
                    throw t
                }
                if (currentShare != null) {
                    pooled.invalidateShare(shareName, currentShare)
                }
                if (attemptIdx >= 1 || !pooled.isAlive()) {
                    evictSession(browseSessions, key, pooled)
                }
                if (attemptIdx >= maxAttempts - 1) throw t
            } finally {
                if (cancelHook != null && control != null) {
                    control.unregister(cancelHook)
                }
                pooled.exitUse()
            }
        }
        error("Unreachable")
    }

    private inline fun <T> withIsolatedBulkShare(
        conn: NetworkConnection,
        shareName: String,
        control: TransferControl? = null,
        maxAttempts: Int = 3,
        allowRetryAfterStart: Boolean = true,
        canRetryAfterStart: () -> Boolean = { allowRetryAfterStart },
        block: (DiskShare) -> T
    ): T {
        if (shareName.isBlank()) {
            throw IllegalArgumentException(
                "Open an SMB shared folder first before modifying or uploading files."
            )
        }
        control?.checkCancelled()
        val (targetHost, targetPort) = resolveTargetHostAndPort(conn)
        val key = poolKey(targetHost, targetPort, conn)

        for (attemptIdx in 0 until maxAttempts) {
            control?.checkCancelled()
            val isolated = openFreshSession(
                conn = conn,
                targetHost = targetHost,
                targetPort = targetPort,
                key = key,
                forBulkTransfer = true,
                control = control
            )
            val cancelHook = control?.let { ctrl ->
                Closeable { isolated.retire(forceCloseNow = true) }.also { hook ->
                    ctrl.register(hook)
                }
            }
            var enteredBlock = false
            try {
                val share = isolated.getOrConnectShare(shareName)
                enteredBlock = true
                return block(share)
            } catch (t: Throwable) {
                if (t is CancellationException || control?.isCancelled?.get() == true) {
                    throw if (t is CancellationException) t else CancellationException("Transfer cancelled by user")
                }
                val recoverable = isShareOrConnectionError(t)
                val canRetry = attemptIdx < maxAttempts - 1 && recoverable && (!enteredBlock || canRetryAfterStart())
                if (!canRetry) throw t
            } finally {
                if (cancelHook != null && control != null) {
                    control.unregister(cancelHook)
                }
                // Retire off the caller thread after file handles have closed so slow TREE_DISCONNECT/LOGOFF
                // ACKs never stall the UI/notification in "Copying..." after the transfer is done.
                teardownScope.launch {
                    isolated.retire(forceCloseNow = true)
                }
            }
        }
        error("Unreachable")
    }

    private inline fun <T> withDedicatedTransferShare(
        conn: NetworkConnection,
        shareName: String,
        control: TransferControl?,
        canRetryAfterStart: () -> Boolean = { true },
        block: (DiskShare) -> T
    ): T {
        val (_, resolvedPort) = resolveTargetHostAndPort(conn)
        if (control == null || isCustomSmbPort(resolvedPort)) {
            return withPooledShare(
                conn = conn,
                shareName = shareName,
                control = control,
                maxAttempts = if (control == null) 3 else 2,
                canRetryAfterStart = canRetryAfterStart,
                block = block
            )
        }
        return withIsolatedBulkShare(
            conn = conn,
            shareName = shareName,
            control = control,
            maxAttempts = 2,
            canRetryAfterStart = canRetryAfterStart,
            block = block
        )
    }

    private fun splitShareAndSubPath(conn: NetworkConnection, remotePath: String): Pair<String, String> {
        val hostParsed = LanSocketHelper.parseHostInput(conn.host)
        val candidate = remotePath.ifBlank { conn.shareOrPath }.ifBlank {
            hostParsed.extractedShareOrPath.orEmpty()
        }
        val raw = candidate.replace('\\', '/').trim('/')
        if (raw.isEmpty()) return "" to ""
        val share = raw.substringBefore('/')
        val sub = if (raw.contains('/')) raw.substringAfter('/').replace('/', '\\') else ""
        return share to sub
    }

    private fun isIpcUnsupportedError(t: Throwable): Boolean {
        val msg = generateSequence(t) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
            .lowercase()
        return msg.contains("status_bad_network_name") ||
            msg.contains("status_object_name_not_found") ||
            msg.contains("status_not_supported") ||
            msg.contains("srvsvc")
    }

    private fun probeFallbackShares(session: Session, cacheKey: String? = null): List<SmbShareInfo> {
        val now = System.currentTimeMillis()
        if (cacheKey != null) {
            fallbackShareCache[cacheKey]?.let { cached ->
                if (now - cached.timestampMs < 60_000L) {
                    return cached.shares
                }
            }
        }
        val commonNames = listOf(
            "share", "Share", "shared", "Shared", "public", "Public", "files", "Files",
            "Internal", "internal", "Storage", "storage", "sdcard", "SDCard",
            "Device", "device", "Root", "root", "Media", "Downloads", "Documents", "DCIM",
            "Home", "Drive", "Phone", "Data"
        )
        val found = mutableListOf<SmbShareInfo>()
        for (candidate in commonNames) {
            val ok = runCatching {
                val share = session.connectShare(candidate)
                share.close()
                true
            }.getOrDefault(false)
            if (ok) {
                found.add(SmbShareInfo(name = candidate, type = 0, remark = ""))
            }
        }
        if (cacheKey != null && found.isNotEmpty()) {
            fallbackShareCache[cacheKey] = CachedShareList(found, now)
        }
        return found
    }

    private fun enumerateOrProbeShares(
        session: Session,
        targetHost: String,
        cacheKey: String? = null
    ): List<SmbShareInfo> {
        val enumResult = runCatching { SmbShareEnumerator.enumerateDiskShares(session, targetHost) }
        if (enumResult.isSuccess) {
            val listed = enumResult.getOrThrow()
            return listed.ifEmpty { probeFallbackShares(session, cacheKey) }
        }
        val err = enumResult.exceptionOrNull()!!
        // If IPC$ / srvsvc is explicitly absent/unsupported, probe common shares directly;
        // otherwise let auth/dialect retries run first without 26 wasted TREE_CONNECT round trips.
        if (isIpcUnsupportedError(err)) {
            val probed = probeFallbackShares(session, cacheKey)
            if (probed.isNotEmpty()) return probed
        }
        throw err
    }

    private fun mapFriendlyError(throwable: Throwable, conn: NetworkConnection, shareName: String): Throwable {
        if (throwable is CancellationException) return throwable
        val msg = generateSequence(throwable) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
        val isGuest = conn.isAnonymous || conn.username.isBlank()
        val portHint = if (conn.port !in listOf(445, 139)) {
            " Note: SMB usually runs on port 445 (current port is ${conn.port})."
        } else {
            ""
        }
        return when {
            throwable is UnknownHostException -> IllegalStateException(
                "Could not resolve '${conn.host}'. Verify the IP address or hostname and Wi-Fi connection.",
                throwable
            )
            throwable is ConnectException -> IllegalStateException(
                "Connection refused by ${conn.host}:${conn.port}. Ensure SMB sharing is enabled.$portHint",
                throwable
            )
            throwable is SocketTimeoutException -> IllegalStateException(
                "Timed out reaching ${conn.host}:${conn.port}. Check Wi-Fi and port ${conn.port}.$portHint",
                throwable
            )
            msg.contains("STATUS_BAD_NETWORK_NAME", ignoreCase = true) -> IllegalStateException(
                if (shareName.isBlank()) {
                    "Connected to ${conn.host}:${conn.port}, but share listing (IPC$) isn't enabled on this server. Enter the exact SMB Share Name."
                } else {
                    "SMB share '$shareName' was not found on ${conn.host}. Leave Share Name blank to list all shares."
                },
                throwable
            )
            msg.contains("STATUS_LOGON_FAILURE", ignoreCase = true) -> IllegalStateException(
                if (isGuest) {
                    "Server ${conn.host}:${conn.port} rejected Guest login. Disable Guest Access and enter a username & password."
                } else {
                    "SMB login failed for ${conn.host}. Check your username/password or toggle Guest Access."
                },
                throwable
            )
            msg.contains("STATUS_ACCESS_DENIED", ignoreCase = true) -> IllegalStateException(
                if (isGuest && shareName.isBlank()) {
                    "Access denied listing shares as Guest on ${conn.host}:${conn.port}. Try entering the SMB Share Name directly or signing in with a user account."
                } else {
                    "Access denied on SMB share '${shareName.ifBlank { "IPC$" }}'. Check user permissions on the server."
                },
                throwable
            )
            msg.contains("STATUS_CANNOT_DELETE", ignoreCase = true) -> IllegalStateException(
                "Cannot delete item on SMB share '$shareName': it may be read-only or protected by server permissions.",
                throwable
            )
            msg.contains("STATUS_SHARING_VIOLATION", ignoreCase = true) -> IllegalStateException(
                "Cannot modify or delete item on SMB share '$shareName' because it is currently open on the server.",
                throwable
            )
            msg.contains("STATUS_DIRECTORY_NOT_EMPTY", ignoreCase = true) -> IllegalStateException(
                "Folder on SMB share '$shareName' could not be deleted because some items inside are locked or protected.",
                throwable
            )
            msg.contains("does not support 128-bit", ignoreCase = true) -> IllegalStateException(
                "Server ${conn.host}:${conn.port} uses legacy NTLM without 128-bit session keys. Try entering a share name or checking server SMB2 settings.",
                throwable
            )
            msg.contains("no encryption key", ignoreCase = true) ||
                msg.contains("encrypt", ignoreCase = true) ||
                msg.contains("cipher", ignoreCase = true) -> IllegalStateException(
                if (isGuest) {
                    "Server ${conn.host}:${conn.port} requires encrypted SMB3 authentication. Turn off Guest Access and sign in with a username & password."
                } else {
                    "SMB encryption negotiation failed on ${conn.host}:${conn.port}. Verify SMB 2.1/3.x (AES-128) settings and credentials."
                },
                throwable
            )
            isShareOrConnectionError(throwable) -> IllegalStateException(
                "SMB connection to ${conn.host}:${conn.port} was closed or interrupted. Please try again.$portHint",
                throwable
            )
            portHint.isNotEmpty() && !msg.contains("port 445") -> IllegalStateException(
                "${throwable.message.orEmpty().ifBlank { "SMB connection error." }}$portHint",
                throwable
            )
            else -> throwable
        }
    }

    suspend fun testConnection(conn: NetworkConnection): Result<String> = withContext(Dispatchers.IO) {
        val (shareName, _) = splitShareAndSubPath(conn, conn.shareOrPath)
        runCatching {
            if (shareName.isBlank()) {
                withPooledSession(conn) { pooled, targetHost ->
                    val enumerated = runCatching {
                        SmbShareEnumerator.enumerateDiskShares(pooled.session, targetHost)
                    }.getOrNull()
                    val shares = if (!enumerated.isNullOrEmpty()) {
                        enumerated
                    } else {
                        probeFallbackShares(pooled.session)
                    }
                    val visibleShares = shares.filterNot { it.isSpecialShare }
                    when {
                        visibleShares.isNotEmpty() -> {
                            val preview = visibleShares.take(3).joinToString(", ") { it.name }
                            val extra = if (visibleShares.size > 3) " +${visibleShares.size - 3} more" else ""
                            "Connected to ${conn.host}:${conn.port}! Found ${visibleShares.size} share(s): $preview$extra"
                        }
                        shares.isNotEmpty() -> {
                            "Connected to ${conn.host}:${conn.port}! Found ${shares.size} share(s)."
                        }
                        enumerated == null -> {
                            "Connected to ${conn.host}:${conn.port}! This server doesn't advertise shares—enter your SMB Share Name if Connect shows empty."
                        }
                        else -> {
                            "Connected to ${conn.host}:${conn.port}! Tap Connect to browse or specify a share name."
                        }
                    }
                }
            } else {
                withPooledShare(conn, shareName) { share ->
                    share.list("")
                    "Connected to SMB share //$shareName"
                }
            }
        }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
    }

    suspend fun listDirectory(conn: NetworkConnection, remotePath: String): Result<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            val (shareName, subPath) = splitShareAndSubPath(conn, remotePath)
            runCatching {
                if (shareName.isBlank()) {
                    withPooledSession(conn) { pooled, targetHost ->
                        val cacheKey = "${conn.id}_$targetHost:${conn.port}"
                        val shares = enumerateOrProbeShares(pooled.session, targetHost, cacheKey)
                        shares.map { shareInfo ->
                            val sharePath = "/${shareInfo.name}"
                            FileEntry(
                                id = "smb_share_${conn.id}_${shareInfo.name}",
                                name = shareInfo.name,
                                path = sharePath,
                                isDirectory = true,
                                sizeBytes = 0L,
                                lastModifiedMs = 0L,
                                mimeType = FileUtils.inferMimeType(shareInfo.name, true),
                                isHidden = shareInfo.isSpecialShare,
                                isImage = false,
                                sourceType = StorageSourceType.SMB,
                                connectionId = conn.id
                            )
                        }
                    }
                } else {
                    withPooledShare(conn, shareName) { share ->
                        share.list(subPath).mapNotNull { info ->
                            val name = info.fileName
                            if (name == "." || name == "..") return@mapNotNull null
                            val isDir = EnumWithValue.EnumUtils.isSet(
                                info.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                            )
                            val isHiddenAttr = EnumWithValue.EnumUtils.isSet(
                                info.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_HIDDEN
                            )
                            val fullLogicalPath = buildString {
                                append("/").append(shareName)
                                if (subPath.isNotEmpty()) append("/").append(subPath.replace('\\', '/'))
                                append("/").append(name)
                            }
                            val mime = FileUtils.inferMimeType(name, isDir)
                            FileEntry(
                                id = "smb_${conn.id}_$fullLogicalPath",
                                name = name,
                                path = fullLogicalPath,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else info.endOfFile,
                                lastModifiedMs = info.lastWriteTime.toEpochMillis(),
                                mimeType = mime,
                                isHidden = isHiddenAttr || name.startsWith("."),
                                isImage = !isDir && FileUtils.isImageFile(name, mime),
                                sourceType = StorageSourceType.SMB,
                                connectionId = conn.id
                            )
                        }
                    }
                }
            }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
        }

    suspend fun createDirectory(conn: NetworkConnection, parentPath: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val (shareName, subPath) = splitShareAndSubPath(conn, parentPath)
            runCatching {
                val safe = FileUtils.sanitizeSingleName(name) ?: throw IllegalArgumentException("Invalid folder name.")
                val target = if (subPath.isEmpty()) safe else "$subPath\\$safe"
                withPooledShare(conn, shareName) { share ->
                    if (!share.folderExists(target)) {
                        share.mkdir(target)
                    }
                }
            }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
        }

    private fun isNotFoundOrAlreadyDeleted(e: SMBApiException): Boolean {
        val status = e.status
        if (status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND ||
            status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND ||
            status == NtStatus.STATUS_NO_SUCH_FILE ||
            status == NtStatus.STATUS_DELETE_PENDING
        ) {
            return true
        }
        val msg = e.message?.lowercase().orEmpty()
        return msg.contains("status_object_name_not_found") ||
            msg.contains("status_object_path_not_found") ||
            msg.contains("status_no_such_file") ||
            msg.contains("status_delete_pending")
    }

    private fun isReadOnlyDeleteBlocked(e: SMBApiException): Boolean {
        val code = e.statusCode
        if (code == NT_STATUS_CANNOT_DELETE || e.status == NtStatus.STATUS_ACCESS_DENIED) {
            return true
        }
        val msg = e.message?.lowercase().orEmpty()
        return msg.contains("status_cannot_delete")
    }

    private fun isUnsupportedOptionOrInfo(e: SMBApiException): Boolean {
        val status = e.status
        val code = e.statusCode
        if (status == NtStatus.STATUS_NOT_SUPPORTED ||
            status == NtStatus.STATUS_INVALID_PARAMETER ||
            code == NT_STATUS_INVALID_INFO_CLASS
        ) {
            return true
        }
        val msg = e.message?.lowercase().orEmpty()
        return msg.contains("status_not_supported") ||
            msg.contains("status_invalid_parameter") ||
            msg.contains("status_invalid_info_class")
    }

    private fun clearReadOnlyAttribute(share: DiskShare, path: String, isDir: Boolean) {
        val createOptions = if (isDir) {
            EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE)
        } else {
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
        }
        val opened = try {
            share.open(
                path,
                EnumSet.of(AccessMask.FILE_WRITE_ATTRIBUTES),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                createOptions
            )
        } catch (e: SMBApiException) {
            if (!isUnsupportedOptionOrInfo(e)) throw e
            share.open(
                path,
                EnumSet.of(AccessMask.FILE_WRITE_ATTRIBUTES),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            )
        }
        opened.use { entry ->
            entry.setFileInformation(
                FileBasicInformation(
                    FileBasicInformation.DONT_UPDATE,
                    FileBasicInformation.DONT_UPDATE,
                    FileBasicInformation.DONT_UPDATE,
                    FileBasicInformation.DONT_UPDATE,
                    if (isDir) FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value else FileAttributes.FILE_ATTRIBUTE_NORMAL.value
                )
            )
        }
    }

    private fun tryDeleteFileFallback(share: DiskShare, filePath: String) {
        try {
            share.rm(filePath)
        } catch (rmErr: SMBApiException) {
            if (isNotFoundOrAlreadyDeleted(rmErr)) return
            if (!isUnsupportedOptionOrInfo(rmErr)) throw rmErr
            share.openFile(
                filePath,
                EnumSet.of(AccessMask.DELETE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE, SMB2CreateOptions.FILE_DELETE_ON_CLOSE)
            ).close()
        }
    }

    private fun deleteFileCompat(
        share: DiskShare,
        filePath: String,
        knownReadOnly: Boolean = false,
        knownReparsePoint: Boolean = false
    ) {
        if (knownReadOnly) {
            runCatching { clearReadOnlyAttribute(share, filePath, isDir = false) }
        }
        val opts = if (knownReparsePoint) {
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE, SMB2CreateOptions.FILE_OPEN_REPARSE_POINT)
        } else {
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
        }
        for (retry in 0..2) {
            try {
                share.openFile(
                    filePath,
                    EnumSet.of(AccessMask.DELETE),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    opts
                ).use { file ->
                    file.deleteOnClose()
                }
                return
            } catch (e: SMBApiException) {
                if (isNotFoundOrAlreadyDeleted(e)) return
                if (isUnsupportedOptionOrInfo(e)) {
                    try {
                        tryDeleteFileFallback(share, filePath)
                        return
                    } catch (fallbackErr: SMBApiException) {
                        if (isNotFoundOrAlreadyDeleted(fallbackErr)) return
                        if (retry == 0 && isReadOnlyDeleteBlocked(fallbackErr)) {
                            runCatching { clearReadOnlyAttribute(share, filePath, isDir = false) }
                            continue
                        }
                        throw fallbackErr
                    }
                }
                if (retry == 0 && isReadOnlyDeleteBlocked(e)) {
                    runCatching { clearReadOnlyAttribute(share, filePath, isDir = false) }
                    continue
                }
                if (retry < 2 && e.status == NtStatus.STATUS_SHARING_VIOLATION) {
                    runCatching { Thread.sleep(80L * (retry + 1)) }
                    continue
                }
                throw e
            }
        }
    }

    private fun deleteEmptyDirCompat(
        share: DiskShare,
        dirPath: String,
        knownReadOnly: Boolean = false,
        knownReparsePoint: Boolean = false
    ): Boolean {
        if (knownReadOnly) {
            runCatching { clearReadOnlyAttribute(share, dirPath, isDir = true) }
        }
        val opts = if (knownReparsePoint) {
            EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE, SMB2CreateOptions.FILE_OPEN_REPARSE_POINT)
        } else {
            EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE)
        }
        for (retry in 0..2) {
            try {
                share.openDirectory(
                    dirPath,
                    EnumSet.of(AccessMask.DELETE),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    opts
                ).use { dir ->
                    dir.deleteOnClose()
                }
                return true
            } catch (e: SMBApiException) {
                if (isNotFoundOrAlreadyDeleted(e)) return true
                if (e.status == NtStatus.STATUS_DIRECTORY_NOT_EMPTY) return false
                if (isUnsupportedOptionOrInfo(e)) {
                    try {
                        share.rmdir(dirPath, false)
                        return true
                    } catch (rmdirErr: SMBApiException) {
                        if (isNotFoundOrAlreadyDeleted(rmdirErr)) return true
                        if (rmdirErr.status == NtStatus.STATUS_DIRECTORY_NOT_EMPTY) return false
                        if (retry == 0 && isReadOnlyDeleteBlocked(rmdirErr)) {
                            runCatching { clearReadOnlyAttribute(share, dirPath, isDir = true) }
                            continue
                        }
                        throw rmdirErr
                    }
                }
                if (retry == 0 && isReadOnlyDeleteBlocked(e)) {
                    runCatching { clearReadOnlyAttribute(share, dirPath, isDir = true) }
                    continue
                }
                if (retry < 2 && e.status == NtStatus.STATUS_SHARING_VIOLATION) {
                    runCatching { Thread.sleep(80L * (retry + 1)) }
                    continue
                }
                throw e
            }
        }
        return false
    }

    private fun deleteDirectoryFast(share: DiskShare, rootSubPath: String) {
        val rootAttrs = runCatching {
            share.getFileInformation(rootSubPath).basicInformation.fileAttributes
        }.getOrNull()
        if (rootAttrs != null &&
            EnumWithValue.EnumUtils.isSet(rootAttrs, FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT)
        ) {
            val isRo = EnumWithValue.EnumUtils.isSet(rootAttrs, FileAttributes.FILE_ATTRIBUTE_READONLY)
            if (deleteEmptyDirCompat(share, rootSubPath, knownReadOnly = isRo, knownReparsePoint = true)) {
                return
            }
        }

        val queue = ArrayDeque<String>()
        val dirsPostOrder = ArrayDeque<String>()
        val dirReadOnlyHint = HashMap<String, Boolean>()
        queue.addLast(rootSubPath)
        dirsPostOrder.addFirst(rootSubPath)
        if (rootAttrs != null) {
            dirReadOnlyHint[rootSubPath] = EnumWithValue.EnumUtils.isSet(
                rootAttrs,
                FileAttributes.FILE_ATTRIBUTE_READONLY
            )
        }

        while (queue.isNotEmpty()) {
            val currentDir = queue.removeFirst()
            val children = try {
                share.list(currentDir)
            } catch (e: SMBApiException) {
                if (isNotFoundOrAlreadyDeleted(e)) continue
                throw e
            }
            for (info in children) {
                val name = info.fileName
                if (name == "." || name == "..") continue
                val childPath = "$currentDir\\$name"
                val attrs = info.fileAttributes
                val isDir = EnumWithValue.EnumUtils.isSet(attrs, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                val isRo = EnumWithValue.EnumUtils.isSet(attrs, FileAttributes.FILE_ATTRIBUTE_READONLY)
                val isReparse = EnumWithValue.EnumUtils.isSet(attrs, FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT)
                if (isDir) {
                    if (isReparse && deleteEmptyDirCompat(share, childPath, knownReadOnly = isRo, knownReparsePoint = true)) {
                        continue
                    }
                    dirReadOnlyHint[childPath] = isRo
                    queue.addLast(childPath)
                    dirsPostOrder.addFirst(childPath)
                } else {
                    deleteFileCompat(share, childPath, knownReadOnly = isRo, knownReparsePoint = isReparse)
                }
            }
        }

        while (dirsPostOrder.isNotEmpty()) {
            val dirToRemove = dirsPostOrder.removeFirst()
            val isRo = dirReadOnlyHint[dirToRemove] == true
            if (!deleteEmptyDirCompat(share, dirToRemove, knownReadOnly = isRo)) {
                // Straggler or delayed unlink inside folder: clean remaining children once then retry
                runCatching {
                    share.list(dirToRemove).forEach { rem ->
                        val remName = rem.fileName
                        if (remName != "." && remName != "..") {
                            val remPath = "$dirToRemove\\$remName"
                            val remIsDir = EnumWithValue.EnumUtils.isSet(
                                rem.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                            )
                            val remIsRo = EnumWithValue.EnumUtils.isSet(
                                rem.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_READONLY
                            )
                            if (remIsDir) {
                                share.rmdir(remPath, true)
                            } else {
                                deleteFileCompat(share, remPath, knownReadOnly = remIsRo)
                            }
                        }
                    }
                }
                if (!deleteEmptyDirCompat(share, dirToRemove, knownReadOnly = isRo)) {
                    try {
                        share.rmdir(dirToRemove, true)
                    } catch (e: SMBApiException) {
                        if (!isNotFoundOrAlreadyDeleted(e)) throw e
                    }
                }
            }
        }
    }

    private fun verifyDeletedOrFallback(
        share: DiskShare,
        conn: NetworkConnection,
        subPath: String,
        isDirectory: Boolean
    ) {
        val existsInitially = runCatching {
            if (isDirectory) share.folderExists(subPath) else share.fileExists(subPath)
        }.getOrDefault(false)
        if (!existsInitially) return

        // Brief pause in case server finalizes unlink asynchronously on handle close
        runCatching { Thread.sleep(50) }
        val stillAfterWait = runCatching {
            if (isDirectory) share.folderExists(subPath) else share.fileExists(subPath)
        }.getOrDefault(false)
        if (!stillAfterWait) return

        // Last-chance stock SMBJ delete fallback
        try {
            if (isDirectory) {
                share.rmdir(subPath, true)
            } else {
                share.rm(subPath)
            }
        } catch (e: SMBApiException) {
            if (isNotFoundOrAlreadyDeleted(e)) return
            throw e
        }

        val existsAfterFallback = runCatching {
            if (isDirectory) share.folderExists(subPath) else share.fileExists(subPath)
        }.getOrDefault(false)
        if (existsAfterFallback) {
            throw IllegalStateException(
                "SMB server ${conn.host} kept '$subPath' after delete. Check folder permissions or open file locks."
            )
        }
    }

    suspend fun delete(conn: NetworkConnection, remotePath: String, isDirectory: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            val (shareName, subPath) = splitShareAndSubPath(conn, remotePath)
            runCatching {
                if (subPath.isEmpty()) throw IllegalArgumentException("Cannot delete a top-level SMB share.")
                if (isDirectory) {
                    withIsolatedBulkShare(conn, shareName, maxAttempts = 3, allowRetryAfterStart = true) { share ->
                        deleteDirectoryFast(share, subPath)
                        verifyDeletedOrFallback(share, conn, subPath, isDirectory = true)
                    }
                } else {
                    withPooledShare(conn, shareName) { share ->
                        deleteFileCompat(share, subPath)
                        verifyDeletedOrFallback(share, conn, subPath, isDirectory = false)
                    }
                }
            }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
        }

    suspend fun rename(conn: NetworkConnection, oldPath: String, newName: String, isDirectory: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            val (shareName, subPath) = splitShareAndSubPath(conn, oldPath)
            runCatching {
                val safe = FileUtils.sanitizeSingleName(newName) ?: throw IllegalArgumentException("Invalid name.")
                val parentSub = subPath.substringBeforeLast('\\', "")
                val newSub = if (parentSub.isEmpty()) safe else "$parentSub\\$safe"
                withPooledShare(conn, shareName) { share ->
                    if (isDirectory) {
                        share.openDirectory(
                            subPath,
                            EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { dir -> dir.rename(newSub, false) }
                    } else {
                        share.openFile(
                            subPath,
                            EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { file -> file.rename(newSub, false) }
                    }
                }
            }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
        }

    suspend fun downloadToFile(
        conn: NetworkConnection,
        remotePath: String,
        destFile: File,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null
    ): Result<File> =
        withContext(Dispatchers.IO) {
            val (shareName, subPath) = splitShareAndSubPath(conn, remotePath)
            val (_, resolvedPort) = resolveTargetHostAndPort(conn)
            val chunkSize = if (isCustomSmbPort(resolvedPort)) 64 * 1024 else 256 * 1024
            runCatching {
                var succeeded = false
                try {
                    withDedicatedTransferShare(conn, shareName, control) { share ->
                        share.openFile(
                            subPath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { smbFile ->
                            smbFile.inputStream.use { input ->
                                destFile.outputStream().use { output ->
                                    TransferStreamHelper.copyWithProgress(
                                        input = input,
                                        output = output,
                                        control = control,
                                        onBytesDelta = onBytesDelta,
                                        bufferSize = chunkSize
                                    )
                                }
                            }
                        }
                        succeeded = true
                        destFile
                    }
                } finally {
                    if (!succeeded) {
                        runCatching { destFile.delete() }
                    }
                }
            }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
        }

    private fun openUploadTargetFile(share: DiskShare, target: String): com.hierynomus.smbj.share.File {
        return try {
            share.openFile(
                target,
                EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.FILE_READ_ATTRIBUTES),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
            )
        } catch (e: SMBApiException) {
            if (!isUnsupportedOptionOrInfo(e)) throw e
            share.openFile(
                target,
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null
            )
        }
    }

    suspend fun uploadStream(
        conn: NetworkConnection,
        parentPath: String,
        fileName: String,
        inputStream: InputStream,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        uniqueIfExists: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (shareName, subPath) = splitShareAndSubPath(conn, parentPath)
        val (_, resolvedPort) = resolveTargetHostAndPort(conn)
        val chunkSize = if (isCustomSmbPort(resolvedPort)) 64 * 1024 else 1024 * 1024
        runCatching {
            val safe = FileUtils.sanitizeSingleName(fileName) ?: throw IllegalArgumentException("Invalid file name.")
            var startedReadingStream = false
            withDedicatedTransferShare(
                conn = conn,
                shareName = shareName,
                control = control,
                canRetryAfterStart = { !startedReadingStream }
            ) { share ->
                var finalName = safe
                var target = if (subPath.isEmpty()) finalName else "$subPath\\$finalName"
                if (uniqueIfExists && share.fileExists(target)) {
                    val dotIdx = safe.lastIndexOf('.')
                    val base = if (dotIdx > 0) safe.substring(0, dotIdx) else safe
                    val ext = if (dotIdx > 0) safe.substring(dotIdx) else ""
                    finalName = "${base}_copy_${System.currentTimeMillis() % 10000}$ext"
                    target = if (subPath.isEmpty()) finalName else "$subPath\\$finalName"
                }

                var succeeded = false
                try {
                    openUploadTargetFile(share, target).use { smbFile ->
                        smbFile.outputStream.use { output ->
                            startedReadingStream = true
                            TransferStreamHelper.copyWithProgress(
                                input = inputStream,
                                output = output,
                                control = control,
                                onBytesDelta = onBytesDelta,
                                bufferSize = chunkSize
                            )
                        }
                    }
                    succeeded = true
                    Unit
                } finally {
                    if (!succeeded && share.isConnected && control?.isCancelled?.get() != true) {
                        runCatching { share.rm(target) }
                    }
                }
            }
        }.recoverCatching { throw mapFriendlyError(it, conn, shareName) }
    }

    fun openStreamDataSource(
        conn: NetworkConnection,
        remotePath: String,
        mimeType: String,
        fallbackLength: Long = 0L
    ): StreamDataSource? {
        val (shareName, subPath) = splitShareAndSubPath(conn, remotePath)
        val (targetHost, targetPort) = resolveTargetHostAndPort(conn)
        val key = poolKey(targetHost, targetPort, conn)
        return runCatching {
            val session = openFreshSession(conn, targetHost, targetPort, key, forBulkTransfer = true, control = null)
            try {
                val share = session.getOrConnectShare(shareName)
                val smbFile = share.openFile(
                    subPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null
                )
                val endOfFile = runCatching {
                    smbFile.fileInformation.standardInformation.endOfFile
                }.getOrDefault(0L)
                val size = if (endOfFile > 0L) endOfFile else fallbackLength
                SmbStreamDataSource(
                    smbFile = smbFile,
                    totalLength = size,
                    mimeType = mimeType,
                    onCloseSession = { runCatching { session.retire(forceCloseNow = true) } }
                )
            } catch (t: Throwable) {
                runCatching { session.retire(forceCloseNow = true) }
                throw t
            }
        }.getOrNull()
    }
}

class SmbStreamDataSource(
    private val smbFile: com.hierynomus.smbj.share.File,
    override val totalLength: Long,
    override val mimeType: String,
    private val onCloseSession: () -> Unit = {}
) : StreamDataSource {
    private val lock = Any()
    private val isClosed = AtomicBoolean(false)

    override fun read(buffer: ByteArray, offset: Long, len: Int): Int {
        if (isClosed.get() || offset >= totalLength) return -1
        val safeLen = minOf(len.toLong(), totalLength - offset).toInt()
        if (safeLen <= 0) return -1
        return synchronized(lock) {
            if (isClosed.get()) return -1
            runCatching {
                smbFile.read(buffer, offset, 0, safeLen)
            }.getOrDefault(-1)
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        runCatching { smbFile.close() }
        onCloseSession()
    }
}
