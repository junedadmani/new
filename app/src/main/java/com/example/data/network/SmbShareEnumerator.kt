package com.example.data.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.PipeShare
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.EnumSet

data class SmbShareInfo(
    val name: String,
    val type: Int,
    val remark: String
) {
    val isDiskShare: Boolean get() = (type and 0x0FFFFFFF) == 0
    val isSpecialShare: Boolean get() = (type and Int.MIN_VALUE) != 0 || name.endsWith("$")
}

/**
 * Enumerates SMB file shares over IPC$ using the standard MS-SRVS DCE/RPC NetrShareEnum (opnum 15, Level 1).
 * This allows connecting directly to an SMB server (TrueNAS, Windows, macOS, Samba) without typing a share name upfront.
 */
object SmbShareEnumerator {

    private const val STYPE_IPC = 3

    // SRVSVC UUID: 4b324fc8-1670-01d3-1278-5a47bf6ee188 v3.0
    private val SRVSVC_UUID = byteArrayOf(
        0xc8.toByte(), 0x4f, 0x32, 0x4b,
        0x70, 0x16,
        0xd3.toByte(), 0x01,
        0x12, 0x78,
        0x5a, 0x47, 0xbf.toByte(), 0x6e, 0xe1.toByte(), 0x88.toByte()
    )

    // NDR32 Transfer Syntax UUID: 8a885d04-1ceb-11c9-9fe8-08002b104860 v2.0
    private val NDR32_UUID = byteArrayOf(
        0x04, 0x5d, 0x88.toByte(), 0x8a.toByte(),
        0xeb.toByte(), 0x1c,
        0xc9.toByte(), 0x11,
        0x9f.toByte(), 0xe8.toByte(),
        0x08, 0x00, 0x2b, 0x10, 0x48, 0x60
    )

    fun enumerateDiskShares(session: Session, serverHost: String): List<SmbShareInfo> {
        val ipcShare = session.connectShare("IPC$") as? PipeShare
            ?: throw IllegalStateException("Could not open IPC$ on SMB server.")
        ipcShare.use { pipeShare ->
            val pipe = pipeShare.open(
                "srvsvc",
                SMB2ImpersonationLevel.Impersonation,
                EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            )
            pipe.use { namedPipe ->
                val bindPdu = buildSrvsvcBindPdu(callId = 1)
                namedPipe.write(bindPdu, 0, bindPdu.size)

                val bindAck = readSingleDceRpcPdu { chunkSize ->
                    val buf = ByteArray(chunkSize)
                    val read = namedPipe.read(buf, 0, buf.size)
                    if (read <= 0) ByteArray(0) else buf.copyOf(read)
                }
                if (bindAck.size < 24 || bindAck[2].toInt() != 0x0C) {
                    throw IllegalStateException("SMB server rejected SRVSVC RPC bind.")
                }

                val requestPdu = buildNetrShareEnumRequestPdu(serverHost = serverHost, callId = 2)
                namedPipe.write(requestPdu, 0, requestPdu.size)

                val stubBytes = readCompleteResponseStub { chunkSize ->
                    val buf = ByteArray(chunkSize)
                    val read = namedPipe.read(buf, 0, buf.size)
                    if (read <= 0) ByteArray(0) else buf.copyOf(read)
                }
                return parseNetrShareEnumLevel1Stub(stubBytes)
                    .filter { it.isDiskShare && (it.type and 0x0FFFFFFF) != STYPE_IPC && !it.name.equals("IPC$", ignoreCase = true) }
            }
        }
    }

    internal fun buildSrvsvcBindPdu(callId: Int = 1): ByteArray {
        val totalLen = 72
        val buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        // Common DCE/RPC header (16 bytes)
        buf.put(5) // rpc_vers
        buf.put(0) // rpc_vers_minor
        buf.put(11) // PTYPE = Bind (0x0B)
        buf.put(0x03) // PFC_FIRST_FRAG | PFC_LAST_FRAG
        buf.put(byteArrayOf(0x10, 0x00, 0x00, 0x00)) // NDR little-endian drep
        buf.putShort(totalLen.toShort()) // frag_length
        buf.putShort(0) // auth_length
        buf.putInt(callId) // call_id

        // Bind fields
        buf.putShort(4280.toShort()) // max_xmit_frag
        buf.putShort(4280.toShort()) // max_recv_frag
        buf.putInt(0) // assoc_group_id
        buf.put(1) // n_context_elem
        buf.put(0); buf.put(0); buf.put(0) // reserved alignment

        // Context element 0
        buf.putShort(0) // p_cont_id
        buf.put(1) // n_transfer_syn
        buf.put(0) // reserved
        buf.put(SRVSVC_UUID)
        buf.putShort(3) // if_vers_major = 3
        buf.putShort(0) // if_vers_minor = 0
        buf.put(NDR32_UUID)
        buf.putShort(2) // transfer syntax version = 2
        buf.putShort(0)

        return buf.array()
    }

    internal fun buildNetrShareEnumRequestPdu(serverHost: String, callId: Int = 2): ByteArray {
        val stub = ByteArrayOutputStream()

        // 1. ServerName ([in, string, unique]): "\\<host>"
        val cleanHost = serverHost.trim().ifBlank { "localhost" }
        val uncName = "\\\\$cleanHost"
        writeIntLe(stub, 0x00020000) // unique referent ID
        writeNdrUnicodeString(stub, uncName)
        alignStream4(stub)

        // 2. InfoStruct (SHARE_ENUM_STRUCT Level 1)
        writeIntLe(stub, 1) // Level = 1
        writeIntLe(stub, 1) // Union discriminant = 1
        writeIntLe(stub, 0x00020004) // LPSHARE_INFO_1_CONTAINER referent ID
        // Deferred SHARE_INFO_1_CONTAINER:
        writeIntLe(stub, 0) // EntriesRead = 0
        writeIntLe(stub, 0) // Buffer = NULL

        // 3. PreferedMaximumLength = 0xFFFFFFFF (-1)
        writeIntLe(stub, -1)

        // 4. ResumeHandle ([in, out, unique] DWORD*)
        writeIntLe(stub, 0x00020008) // referent ID
        writeIntLe(stub, 0) // initial resume handle = 0

        val stubBytes = stub.toByteArray()
        val totalLen = 24 + stubBytes.size
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.put(5) // rpc_vers
        header.put(0) // rpc_vers_minor
        header.put(0) // PTYPE = Request
        header.put(0x03) // PFC_FIRST_FRAG | PFC_LAST_FRAG
        header.put(byteArrayOf(0x10, 0x00, 0x00, 0x00)) // drep
        header.putShort(totalLen.toShort())
        header.putShort(0) // auth_length
        header.putInt(callId)
        header.putInt(stubBytes.size) // alloc_hint
        header.putShort(0) // p_cont_id
        header.putShort(15) // opnum = 15 (NetrShareEnum)

        return header.array() + stubBytes
    }

    internal fun parseNetrShareEnumLevel1Stub(stubBytes: ByteArray): List<SmbShareInfo> {
        if (stubBytes.size < 20) return emptyList()
        val reader = NdrReader(stubBytes)

        val level = reader.readIntLe()
        if (level != 1) {
            throw IllegalStateException("Unexpected SMB share enumeration level: $level")
        }
        val unionSwitch = reader.readIntLe()
        if (unionSwitch != 1) {
            return emptyList()
        }
        val containerPtr = reader.readIntLe()
        if (containerPtr == 0) {
            return emptyList()
        }

        val entriesRead = reader.readIntLe()
        val bufferPtr = reader.readIntLe()
        if (entriesRead <= 0 || bufferPtr == 0) {
            return emptyList()
        }

        val maxCount = reader.readIntLe()
        val itemCount = minOf(entriesRead, maxCount).coerceAtMost(4096)

        data class RawRow(val netnamePtr: Int, val type: Int, val remarkPtr: Int)
        val rows = ArrayList<RawRow>(itemCount)
        repeat(itemCount) {
            val netnamePtr = reader.readIntLe()
            val type = reader.readIntLe()
            val remarkPtr = reader.readIntLe()
            rows.add(RawRow(netnamePtr, type, remarkPtr))
        }

        val result = ArrayList<SmbShareInfo>(itemCount)
        for (row in rows) {
            val netname = if (row.netnamePtr != 0) reader.readNdrUnicodeString() else ""
            val remark = if (row.remarkPtr != 0) reader.readNdrUnicodeString() else ""
            if (netname.isNotBlank()) {
                result.add(SmbShareInfo(name = netname, type = row.type, remark = remark))
            }
        }
        return result
    }

    private fun readSingleDceRpcPdu(readChunk: (Int) -> ByteArray): ByteArray {
        val acc = ByteArrayOutputStream()
        var targetLen = -1
        while (true) {
            val chunk = readChunk(4280)
            if (chunk.isEmpty()) break
            acc.write(chunk)
            val current = acc.toByteArray()
            if (targetLen < 0 && current.size >= 10) {
                targetLen = ((current[9].toInt() and 0xFF) shl 8) or (current[8].toInt() and 0xFF)
            }
            if (targetLen in 16..current.size) {
                return current.copyOf(targetLen)
            }
        }
        return acc.toByteArray()
    }

    private fun readCompleteResponseStub(readChunk: (Int) -> ByteArray): ByteArray {
        val rawBuffer = ByteArrayOutputStream()
        val stubAcc = ByteArrayOutputStream()
        var processedOffset = 0

        while (true) {
            val current = rawBuffer.toByteArray()
            val available = current.size - processedOffset
            if (available >= 16) {
                val fragLen = ((current[processedOffset + 9].toInt() and 0xFF) shl 8) or
                    (current[processedOffset + 8].toInt() and 0xFF)
                if (fragLen >= 24 && available >= fragLen) {
                    val ptype = current[processedOffset + 2].toInt() and 0xFF
                    val flags = current[processedOffset + 3].toInt() and 0xFF
                    val authLen = ((current[processedOffset + 11].toInt() and 0xFF) shl 8) or
                        (current[processedOffset + 10].toInt() and 0xFF)
                    if (ptype == 3) { // Fault PDU
                        throw IllegalStateException("SMB server RPC fault while listing shares.")
                    }
                    val secTrailer = if (authLen > 0) authLen + 8 else 0
                    val stubEnd = (processedOffset + fragLen - secTrailer).coerceAtLeast(processedOffset + 24)
                    if (ptype == 2 && stubEnd > processedOffset + 24) {
                        stubAcc.write(current, processedOffset + 24, stubEnd - (processedOffset + 24))
                    }
                    processedOffset += fragLen
                    val isLastFrag = (flags and 0x02) != 0
                    if (isLastFrag) {
                        break
                    }
                    continue
                }
            }

            val chunk = readChunk(8192)
            if (chunk.isEmpty()) break
            rawBuffer.write(chunk)
        }
        return stubAcc.toByteArray()
    }

    private fun writeIntLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun alignStream4(out: ByteArrayOutputStream) {
        val rem = out.size() % 4
        if (rem != 0) {
            repeat(4 - rem) { out.write(0) }
        }
    }

    private fun writeNdrUnicodeString(out: ByteArrayOutputStream, value: String) {
        alignStream4(out)
        val utf16 = (value + "\u0000").toByteArray(StandardCharsets.UTF_16LE)
        val charCount = value.length + 1
        writeIntLe(out, charCount) // maxCount
        writeIntLe(out, 0) // offset
        writeIntLe(out, charCount) // actualCount
        out.write(utf16)
        alignStream4(out)
    }

    private class NdrReader(private val bytes: ByteArray) {
        private var pos = 0

        fun align4() {
            val rem = pos % 4
            if (rem != 0) pos += (4 - rem)
        }

        fun readIntLe(): Int {
            align4()
            if (pos + 4 > bytes.size) return 0
            val v = (bytes[pos].toInt() and 0xFF) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }

        fun readNdrUnicodeString(): String {
            align4()
            val maxCount = readIntLe()
            val offset = readIntLe()
            val actualCount = readIntLe()
            val byteLen = actualCount.coerceAtLeast(0) * 2
            if (byteLen <= 0 || pos >= bytes.size) return ""
            val safeLen = byteLen.coerceAtMost(bytes.size - pos)
            val raw = String(bytes, pos, safeLen, StandardCharsets.UTF_16LE)
            pos += safeLen
            align4()
            // Ignore offset/maxCount beyond safety checks
            if (offset < 0 || maxCount < 0) return raw.trimEnd('\u0000')
            return raw.trimEnd('\u0000')
        }
    }
}
