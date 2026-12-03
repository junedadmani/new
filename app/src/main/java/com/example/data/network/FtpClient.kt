package com.example.data.network

import android.content.Context
import com.example.data.CountingProgressInputStream
import com.example.data.CountingProgressOutputStream
import com.example.data.FileUtils
import com.example.data.TransferControl
import com.example.model.FileEntry
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.Closeable
import java.io.File
import java.io.InputStream

class FtpClientEngine(private val context: Context) {

    private inline fun <T> withFtp(
        conn: NetworkConnection,
        control: TransferControl? = null,
        block: (FTPClient) -> T
    ): T {
        control?.checkCancelled()
        val parsed = LanSocketHelper.parseHostInput(conn.host)
        val rawHost = parsed.host.ifBlank { conn.host.trim() }
        val resolvedHost = LanSocketHelper.resolveHostAddress(context, rawHost)?.hostAddress ?: rawHost
        val targetPort = parsed.extractedPort ?: conn.port
        val isLan = LanSocketHelper.isPrivateOrLanHost(rawHost)

        val client: FTPClient = if (conn.useTls) {
            FTPSClient(false).apply {
                enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1")
                if (isLan) {
                    val tm = LanSocketHelper.createLanTrustManager()
                    trustManager = tm
                    hostnameVerifier = LanSocketHelper.createLanHostnameVerifier()
                    setSocketFactory(LanSocketHelper.createLanSslSocketFactory(tm))
                } else {
                    setSocketFactory(LanSocketHelper.createCompatSslSocketFactory())
                }
            }
        } else {
            FTPClient()
        }

        if (!conn.useTls) {
            LanSocketHelper.getLanSocketFactory(context, rawHost)?.let { factory ->
                client.setSocketFactory(factory)
            }
        }
        client.controlEncoding = "UTF-8"
        client.connectTimeout = 15_000
        client.defaultTimeout = 20_000
        val cancelHandle = Closeable { runCatching { client.disconnect() } }
        control?.register(cancelHandle)
        try {
            client.connect(resolvedHost, targetPort)
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                throw IllegalStateException("FTP server refused connection (${client.replyCode}).")
            }
            val user = if (conn.isAnonymous || conn.username.isBlank()) "anonymous" else conn.username
            val pass = if (conn.isAnonymous || conn.username.isBlank()) "skyfiles@local" else conn.password
            if (!client.login(user, pass)) {
                throw IllegalStateException("FTP login failed: ${client.replyString.trim()}")
            }
            if (client is FTPSClient) {
                runCatching {
                    client.execPBSZ(0)
                    client.execPROT("P")
                }
            }
            client.enterLocalPassiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            return block(client)
        } finally {
            control?.unregister(cancelHandle)
            runCatching {
                if (client.isConnected) {
                    client.logout()
                    client.disconnect()
                }
            }
        }
    }

    suspend fun testConnection(conn: NetworkConnection): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            withFtp(conn) { client ->
                val pwd = client.printWorkingDirectory() ?: "/"
                "Connected to FTP ($pwd)"
            }
        }
    }

    suspend fun listDirectory(conn: NetworkConnection, remotePath: String): Result<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = remotePath.ifBlank { conn.shareOrPath }.ifBlank { "/" }
                withFtp(conn) { client ->
                    val files = runCatching {
                        if (client.changeWorkingDirectory(target)) {
                            client.listFiles()
                        } else {
                            client.listFiles(target)
                        }
                    }.getOrElse { client.listFiles(target) }

                    files.mapNotNull { ftpFile ->
                        val name = ftpFile.name ?: return@mapNotNull null
                        if (name == "." || name == "..") return@mapNotNull null
                        val isDir = ftpFile.isDirectory
                        val cleanParent = target.trimEnd('/')
                        val fullPath = if (cleanParent.isEmpty()) "/$name" else "$cleanParent/$name"
                        val mime = FileUtils.inferMimeType(name, isDir)
                        FileEntry(
                            id = "ftp_${conn.id}_$fullPath",
                            name = name,
                            path = fullPath,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else ftpFile.size,
                            lastModifiedMs = ftpFile.timestamp?.timeInMillis ?: 0L,
                            mimeType = mime,
                            isHidden = name.startsWith("."),
                            isImage = !isDir && FileUtils.isImageFile(name, mime),
                            sourceType = StorageSourceType.FTP,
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
                withFtp(conn) { client ->
                    if (!client.makeDirectory(full)) {
                        throw IllegalStateException("Could not create directory: ${client.replyString.trim()}")
                    }
                }
            }
        }

    suspend fun delete(conn: NetworkConnection, remotePath: String, isDirectory: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                withFtp(conn) { client ->
                    val ok = if (isDirectory) {
                        deleteFtpRecursive(client, remotePath)
                    } else {
                        client.deleteFile(remotePath)
                    }
                    if (!ok) throw IllegalStateException("Delete failed: ${client.replyString.trim()}")
                }
            }
        }

    private fun deleteFtpRecursive(client: FTPClient, dirPath: String): Boolean {
        val children = runCatching { client.listFiles(dirPath) }.getOrNull().orEmpty()
        for (child in children) {
            val name = child.name ?: continue
            if (name == "." || name == "..") continue
            val childPath = "${dirPath.trimEnd('/')}/$name"
            if (child.isDirectory) {
                deleteFtpRecursive(client, childPath)
            } else {
                client.deleteFile(childPath)
            }
        }
        return client.removeDirectory(dirPath)
    }

    suspend fun rename(conn: NetworkConnection, oldPath: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = FileUtils.sanitizeSingleName(newName) ?: throw IllegalArgumentException("Invalid name.")
                val parent = oldPath.trimEnd('/').substringBeforeLast('/', "")
                val newPath = if (parent.isEmpty()) "/$safe" else "$parent/$safe"
                withFtp(conn) { client ->
                    if (!client.rename(oldPath, newPath)) {
                        throw IllegalStateException("Rename failed: ${client.replyString.trim()}")
                    }
                }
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
                    withFtp(conn, control) { client ->
                        destFile.outputStream().use { rawOut ->
                            val out = CountingProgressOutputStream(rawOut, control, onBytesDelta)
                            if (!client.retrieveFile(remotePath, out)) {
                                throw IllegalStateException("Download failed: ${client.replyString.trim()}")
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
            withFtp(conn, control) { client ->
                val trackedInput = CountingProgressInputStream(inputStream, control, onBytesDelta)
                if (!client.storeFile(full, trackedInput)) {
                    throw IllegalStateException("Upload failed: ${client.replyString.trim()}")
                }
            }
        }
    }
}
