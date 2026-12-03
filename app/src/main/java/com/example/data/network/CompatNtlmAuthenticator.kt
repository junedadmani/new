package com.example.data.network

import com.hierynomus.msdtyp.FileTime
import com.hierynomus.ntlm.av.AvId
import com.hierynomus.ntlm.av.AvPair
import com.hierynomus.ntlm.av.AvPairFlags
import com.hierynomus.ntlm.av.AvPairString
import com.hierynomus.ntlm.functions.NtlmFunctions
import com.hierynomus.ntlm.functions.NtlmV2Functions
import com.hierynomus.ntlm.messages.NtlmAuthenticate
import com.hierynomus.ntlm.messages.NtlmChallenge
import com.hierynomus.ntlm.messages.NtlmNegotiateFlag
import com.hierynomus.ntlm.messages.TargetInfo
import com.hierynomus.protocol.commons.buffer.Buffer
import com.hierynomus.protocol.commons.buffer.Endian
import com.hierynomus.security.SecurityProvider
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticateResponse
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.Authenticator
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.ConnectionContext
import com.hierynomus.spnego.NegTokenTarg
import com.hierynomus.spnego.SpnegoException
import com.hierynomus.spnego.SpnegoToken
import java.io.IOException
import java.util.EnumSet
import java.util.Random

/**
 * Permissive NTLMv2 authenticator extending SMBJ's [NtlmAuthenticator].
 *
 * Extends [NtlmAuthenticator] directly so [com.hierynomus.smbj.connection.SMBSessionBuilder]
 * continues to wrap it in [com.hierynomus.smbj.auth.NtlmSealer] when NTLM integrity is enabled.
 * Falls back to permissive NTLMv2 authentication when a server (such as Android/NAS SMB servers on
 * port 4445 or legacy Samba servers) omits `NTLMSSP_NEGOTIATE_128`, sends a 48-byte Type 2
 * challenge without version bytes, or sends raw `NTLMSSP\0` tokens without SPNEGO wrapping.
 */
class CompatNtlmAuthenticator : NtlmAuthenticator() {

    class Factory : com.hierynomus.protocol.commons.Factory.Named<Authenticator> {
        override fun getName(): String = NtlmAuthenticator.Factory().name
        override fun create(): Authenticator = CompatNtlmAuthenticator()
    }

    private enum class CompatState {
        NEGOTIATE,
        AUTHENTICATE,
        COMPLETE
    }

    private lateinit var securityProvider: SecurityProvider
    private lateinit var random: Random
    private lateinit var functions: NtlmV2Functions
    private lateinit var ntlmConfig: com.hierynomus.ntlm.NtlmConfig
    private var compatState: CompatState = CompatState.NEGOTIATE

    override fun init(config: SmbConfig) {
        super.init(config)
        this.securityProvider = config.securityProvider
        this.random = config.randomProvider
        this.ntlmConfig = config.ntlmConfig
        this.compatState = CompatState.NEGOTIATE
        this.functions = NtlmV2Functions(this.random, this.securityProvider)
    }

    override fun supports(context: AuthenticationContext): Boolean = super.supports(context)

    @Throws(IOException::class)
    override fun authenticate(
        context: AuthenticationContext,
        token: ByteArray?,
        connectionContext: ConnectionContext
    ): AuthenticateResponse? {
        if (compatState == CompatState.COMPLETE) {
            return null
        }
        return try {
            if (compatState == CompatState.NEGOTIATE) {
                compatState = CompatState.AUTHENTICATE
                super.authenticate(context, token, connectionContext)
            } else {
                val rawToken = token ?: ByteArray(0)
                if (rawToken.isEmpty()) {
                    compatState = CompatState.COMPLETE
                    return null
                }
                val isRawNtlm = startsWithNtlmsspSignature(rawToken)
                val challengeBytes = extractNtlmChallengeBytes(rawToken, isRawNtlm)
                    ?: run {
                        compatState = CompatState.COMPLETE
                        return null
                    }
                val parseBytes = if (challengeBytes.size in 48..55) {
                    challengeBytes.copyOf(56)
                } else {
                    challengeBytes
                }
                val challenge = NtlmChallenge()
                try {
                    challenge.read(Buffer.PlainBuffer(parseBytes, Endian.LE))
                } catch (e: Buffer.BufferException) {
                    throw IOException("Failed to parse NTLM challenge from server.", e)
                }

                // If SPNEGO-wrapped and 128-bit flag is present, let stock NtlmAuthenticator handle it;
                // otherwise run permissive NTLMv2 authentication without requiring NTLMSSP_NEGOTIATE_128.
                val response = if (!isRawNtlm && NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_128 in challenge.negotiateFlags) {
                    super.authenticate(context, rawToken, connectionContext)
                } else {
                    doPermissiveAuthenticate(context, challenge, challengeBytes)
                }
                compatState = CompatState.COMPLETE
                response
            }
        } catch (e: SpnegoException) {
            throw SMBRuntimeException(e)
        }
    }

    private fun extractNtlmChallengeBytes(token: ByteArray, isRawNtlm: Boolean): ByteArray? {
        if (isRawNtlm) {
            return token
        }
        return NegTokenTarg().read(token).responseToken
    }

    private fun startsWithNtlmsspSignature(bytes: ByteArray): Boolean {
        if (bytes.size < NTLMSSP_SIGNATURE.size) return false
        for (i in NTLMSSP_SIGNATURE.indices) {
            if (bytes[i] != NTLMSSP_SIGNATURE[i]) return false
        }
        return true
    }

    @Throws(SpnegoException::class)
    private fun doPermissiveAuthenticate(
        context: AuthenticationContext,
        challenge: NtlmChallenge,
        challengeToken: ByteArray
    ): AuthenticateResponse {
        val delegateFlags = readSuperNegotiateFlags()
        val serverFlags = challenge.negotiateFlags
        val negotiatedFlags = EnumSet.noneOf(NtlmNegotiateFlag::class.java).apply {
            addAll(delegateFlags)
            removeIf { it !in serverFlags }
        }

        val response = AuthenticateResponse()
        response.windowsVersion = challenge.version
        val challengeTargetInfo = challenge.targetInfo
        if (challengeTargetInfo != null && challengeTargetInfo.hasAvPair(AvId.MsvAvNbComputerName)) {
            val nbName = challengeTargetInfo.getAvPair<AvPair<*>>(AvId.MsvAvNbComputerName)?.value as? String
            response.netBiosName = nbName
        }

        if (context.isAnonymous) {
            val ntlmAuth = NtlmAuthenticate(
                null,
                null,
                context.username,
                context.domain,
                ntlmConfig.workstationName,
                null,
                negotiatedFlags,
                ntlmConfig.windowsVersion
            )
            response.negToken = negTokenTarg(ntlmAuth)
            response.negotiateFlags = negotiatedFlags
            return response
        }

        if (challengeTargetInfo != null) {
            negotiatedFlags.add(NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_TARGET_INFO)
        }

        val clientTargetInfo = createClientTargetInfo(challenge)
        val timestampValue = clientTargetInfo
            ?.takeIf { it.hasAvPair(AvId.MsvAvTimestamp) }
            ?.let { it.getAvPair<AvPair<*>>(AvId.MsvAvTimestamp)?.value as? FileTime }
            ?.windowsTimeStamp
            ?: FileTime.now().windowsTimeStamp

        val computed = functions.computeResponse(
            context.username,
            context.domain,
            context.password,
            challenge,
            timestampValue,
            clientTargetInfo
        )
        val sessionBaseKey = computed.sessionBaseKey
        val ntResponse = computed.ntResponse
        val lmResponse = ByteArray(0)
        val kxKey = functions.kxKey(sessionBaseKey, computed.lmResponse, challenge.serverChallenge)

        val useKeyExch = NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_KEY_EXCH in serverFlags && (
            NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_SEAL in serverFlags ||
                NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_SIGN in serverFlags ||
                NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_ALWAYS_SIGN in serverFlags
            )

        val exportedSessionKey: ByteArray
        val encryptedRandomSessionKey: ByteArray
        if (useKeyExch) {
            val randomKey = ByteArray(16)
            random.nextBytes(randomKey)
            val encrypted = runCatching {
                NtlmFunctions.rc4k(securityProvider, kxKey, randomKey)
            }.getOrNull()
            if (encrypted != null) {
                exportedSessionKey = randomKey
                encryptedRandomSessionKey = encrypted
            } else {
                exportedSessionKey = kxKey
                encryptedRandomSessionKey = kxKey
            }
        } else {
            exportedSessionKey = kxKey
            encryptedRandomSessionKey = kxKey
        }

        val authFlags = EnumSet.noneOf(NtlmNegotiateFlag::class.java).apply { addAll(serverFlags) }
        val ntlmAuth = NtlmAuthenticate(
            lmResponse,
            ntResponse,
            context.username,
            context.domain,
            ntlmConfig.workstationName,
            encryptedRandomSessionKey,
            authFlags,
            ntlmConfig.windowsVersion
        )

        val avFlagsVal = (clientTargetInfo?.getAvPair<AvPair<*>>(AvId.MsvAvFlags)?.value as? Number)?.toLong() ?: 0L
        val negotiateMsg = readSuperNegotiateMessage()
        if ((avFlagsVal and 2L) > 0L && negotiateMsg != null) {
            ntlmAuth.setMic(ByteArray(16))
            val authBuf = Buffer.PlainBuffer(Endian.LE)
            ntlmAuth.write(authBuf)
            val mic = NtlmFunctions.hmac_md5(
                securityProvider,
                exportedSessionKey,
                negotiateMsg,
                challengeToken,
                authBuf.compactData
            )
            ntlmAuth.setMic(mic)
        }

        response.sessionKey = exportedSessionKey
        response.negToken = negTokenTarg(ntlmAuth)
        response.negotiateFlags = negotiatedFlags
        return response
    }

    private fun readSuperNegotiateFlags(): Set<NtlmNegotiateFlag> {
        val reflected = runCatching {
            val f = NtlmAuthenticator::class.java.getDeclaredField("negotiateFlags")
            f.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (f.get(this) as? Set<NtlmNegotiateFlag>)
        }.getOrNull()
        return reflected?.takeIf { it.isNotEmpty() } ?: EnumSet.of(
            NtlmNegotiateFlag.NTLMSSP_REQUEST_TARGET,
            NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_EXTENDED_SESSIONSECURITY
        )
    }

    private fun readSuperNegotiateMessage(): ByteArray? = runCatching {
        val f = NtlmAuthenticator::class.java.getDeclaredField("negotiateMessage")
        f.isAccessible = true
        f.get(this) as? ByteArray
    }.getOrNull()

    private fun createClientTargetInfo(challenge: NtlmChallenge): TargetInfo? {
        val src = challenge.targetInfo ?: return null
        val copy = src.copy()
        if (ntlmConfig.isIntegrityEnabled && src.hasAvPair(AvId.MsvAvTimestamp)) {
            var flags = 2L
            if (copy.hasAvPair(AvId.MsvAvFlags)) {
                val existing = (copy.getAvPair<AvPair<*>>(AvId.MsvAvFlags)?.value as? Number)?.toLong() ?: 0L
                flags = flags or existing
            }
            copy.putAvPair(AvPairFlags(flags))
        }
        if (NtlmNegotiateFlag.NTLMSSP_REQUEST_TARGET in challenge.negotiateFlags) {
            val dnsName = copy.getAvPair<AvPair<*>>(AvId.MsvAvDnsComputerName)?.value as? String
            if (dnsName != null) {
                copy.putAvPair(AvPairString(AvId.MsvAvTargetName, "cifs/$dnsName"))
            }
        } else {
            copy.putAvPair(AvPairString(AvId.MsvAvTargetName, ""))
        }
        return copy
    }

    @Throws(SpnegoException::class)
    private fun negTokenTarg(authenticate: NtlmAuthenticate): SpnegoToken {
        val token = NegTokenTarg()
        val buf = Buffer.PlainBuffer(Endian.LE)
        authenticate.write(buf)
        token.setResponseToken(buf.compactData)
        return token
    }

    companion object {
        private val NTLMSSP_SIGNATURE = byteArrayOf(
            'N'.code.toByte(),
            'T'.code.toByte(),
            'L'.code.toByte(),
            'M'.code.toByte(),
            'S'.code.toByte(),
            'S'.code.toByte(),
            'P'.code.toByte(),
            0
        )
    }
}
