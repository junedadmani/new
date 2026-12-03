package com.example.data.network

import android.content.Context
import com.example.data.CountingProgressInputStream
import com.example.data.CountingProgressOutputStream
import com.example.data.FileUtils
import com.example.data.TransferControl
import com.example.model.FileEntry
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.SocketFactory as JSchSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties

class SftpClientEngine(private val context: Context) {

    internal fun buildJschConfig(): Properties = Properties().apply {
        put("StrictHostKeyChecking", "no")
        val ciphers = "aes128-gcm@openssh.com,aes128-ctr,aes128-cbc,aes192-ctr,aes192-cbc,aes256-gcm@openssh.com,aes256-ctr,aes256-cbc,3des-cbc"
        put("cipher.c2s", ciphers)
        put("cipher.s2c", ciphers)
        put(
            "kex",
            "curve25519-sha256,curve25519-sha256@libssh.org,ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,diffie-hellman-group-exchange-sha256,diffie-hellman-group16-sha512,diffie-hellman-group18-sha512,diffie-hellman-group14-sha256,diffie-hellman-group14-sha1,diffie-hellman-group-exchange-sha1"
        )
        put(
            "server_host_key",
            "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256,ssh-rsa"
        )
        put(
            "PubkeyAcceptedAlgorithms",
            "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256,ssh-rsa"
        )
        val macs = "hmac-sha2-256-etm@openssh.com,hmac-sha2-512-etm@openssh.com,hmac-sha1-etm@openssh.com,hmac-sha2-256,hmac-sha2-512,hmac-sha1"
        put("mac.c2s", macs)
        put("mac.s2c", macs)
    }

    private inline fun <T> withSftp(
        conn: NetworkConnection,
        control: TransferControl? = null,
        block: (ChannelSftp) -> T
    ): T {
        control?.checkCancelled()
        val parsed = LanSocketHelper.parseHostInput(conn.host)
        val rawHost = parsed.host.ifBlank { conn.host.trim() }
        val resolvedHost = LanSocketHelper.resolveHostAddress(context, rawHost)?.hostAddress ?: rawHost
        val targetPort = parsed.extractedPort ?: conn.port

        val jsch = JSch()
        val session = jsch.getSession(conn.username.ifBlank { "root" }, resolvedHost, targetPort)
        if (!conn.isAnonymous && conn.password.isNotEmpty()) {
            session.setPassword(conn.password)
        }

        val lanFactory = LanSocketHelper.getLanSocketFactory(context, rawHost)
        if (lanFactory != null) {
            session.setSocketFactory(object : JSchSocketFactory {
                override fun createSocket(host: String, port: Int): Socket {
                    val s = lanFactory.createSocket()
                    s.connect(InetSocketAddress(host, port), 15_000)
                    return s
                }

                override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
                override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
            })
        }

        session.setConfig(buildJschConfig())
        session.timeout = 15_000
        var channel: ChannelSftp? = null
        val cancelHandle = Closeable {
            runCatching { channel?.disconnect() }
            runCatching { session.disconnect() }
        }
        control?.register(cancelHandle)
        try {
            session.connect(15_000)
            channel = session.openChannel("sftp") as ChannelSftp
            channel.connect(15_000)
            return block(channel)
        } finally {
            control?.unregister(cancelHandle)
            runCatching { channel?.disconnect() }
            runCatching { session.disconnect() }
        }
    }

    suspend fun testConnection(conn: NetworkConnection): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            withSftp(conn) { sftp ->
                val pwd = sftp.pwd()
                "Connected to SFTP ($pwd)"
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun listDirectory(conn: NetworkConnection, remotePath: String): Result<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val requested = remotePath.ifBlank { conn.shareOrPath }.ifBlank { "/" }
                withSftp(conn) { sftp ->
                    val target = if (requested == "~") sftp.pwd() else requested
                    val rawList = sftp.ls(target) as java.util.Vector<ChannelSftp.LsEntry>
                    rawList.mapNotNull { entry ->
                        val name = entry.filename ?: return@mapNotNull null
                        if (name == "." || name == "..") return@mapNotNull null
                        val attrs = entry.attrs
                        val isDir = attrs.isDir
                        val cleanParent = target.trimEnd('/')
                        val fullPath = if (cleanParent.isEmpty()) "/$name" else "$cleanParent/$name"
                        val mime = FileUtils.inferMimeType(name, isDir)
                        FileEntry(
                            id = "sftp_${conn.id}_$fullPath",
                            name = name,
                            path = fullPath,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else attrs.size,
                            lastModifiedMs = attrs.mTime.toLong() * 1000L,
                            mimeType = mime,
                            isHidden = name.startsWith("."),
                            isImage = !isDir && FileUtils.isImageFile(name, mime),
                            sourceType = StorageSourceType.SFTP,
                            connectionId = conn.id
                        )
                    }
                }
            }
        }

    suspend fun createDirectory(conn: NetworkConnection, parentPath: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = FileUtils.sanitizeSingleName(name) ?: throw IllegalArgumentException("Invalid folder name.")
                val full = "${parentPath.trimEnd('/')}/$safe"
                withSftp(conn) { sftp -> sftp.mkdir(full) }
            }
        }

    @Suppress("UNCHECKED_CAST")
    suspend fun delete(conn: NetworkConnection, remotePath: String, isDirectory: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                withSftp(conn) { sftp ->
                    if (isDirectory) {
                        deleteSftpRecursive(sftp, remotePath)
                    } else {
                        sftp.rm(remotePath)
                    }
                }
            }
        }

    @Suppress("UNCHECKED_CAST")
    private fun deleteSftpRecursive(sftp: ChannelSftp, dirPath: String) {
        val entries = runCatching {
            sftp.ls(dirPath) as java.util.Vector<ChannelSftp.LsEntry>
        }.getOrNull()
        entries?.forEach { child ->
            val name = child.filename ?: return@forEach
            if (name == "." || name == "..") return@forEach
            val childPath = "${dirPath.trimEnd('/')}/$name"
            if (child.attrs.isDir) {
                deleteSftpRecursive(sftp, childPath)
            } else {
                sftp.rm(childPath)
            }
        }
        sftp.rmdir(dirPath)
    }

    suspend fun rename(conn: NetworkConnection, oldPath: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = FileUtils.sanitizeSingleName(newName) ?: throw IllegalArgumentException("Invalid name.")
                val parent = oldPath.trimEnd('/').substringBeforeLast('/', "")
                val newPath = if (parent.isEmpty()) "/$safe" else "$parent/$safe"
                withSftp(conn) { sftp -> sftp.rename(oldPath, newPath) }
            }
        }

    suspend fun downloadToFile(
        conn: NetworkConnection,
        remotePath: String,
        destFile: File,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null
    ): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                var succeeded = false
                try {
                    withSftp(conn, control) { sftp ->
                        destFile.outputStream().use { rawOut ->
                            val out = CountingProgressOutputStream(rawOut, control, onBytesDelta)
                            sftp.get(remotePath, out)
                        }
                        succeeded = true
                        destFile
                    }
                } finally {
                    if (!succeeded) {
                        runCatching { destFile.delete() }
                    }
                }
            }
        }

    suspend fun uploadStream(
        conn: NetworkConnection,
        parentPath: String,
        fileName: String,
        inputStream: InputStream,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safe = FileUtils.sanitizeSingleName(fileName) ?: throw IllegalArgumentException("Invalid file name.")
            val full = "${parentPath.trimEnd('/')}/$safe"
            withSftp(conn, control) { sftp ->
                val trackedInput = CountingProgressInputStream(inputStream, control, onBytesDelta)
                sftp.put(trackedInput, full)
            }
        }
    }
}
