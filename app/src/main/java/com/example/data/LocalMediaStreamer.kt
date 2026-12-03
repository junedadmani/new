package com.example.data

import android.util.Log
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

interface StreamDataSource : Closeable {
    val totalLength: Long
    val mimeType: String
    fun read(buffer: ByteArray, offset: Long, len: Int): Int
}

class LocalFileStreamDataSource(
    private val file: File,
    override val mimeType: String
) : StreamDataSource {
    private val raf = RandomAccessFile(file, "r")
    override val totalLength: Long = file.length()

    override fun read(buffer: ByteArray, offset: Long, len: Int): Int {
        if (offset >= totalLength) return -1
        synchronized(raf) {
            raf.seek(offset)
            return raf.read(buffer, 0, len)
        }
    }

    override fun close() {
        runCatching { raf.close() }
    }
}

object LocalMediaStreamer {
    private const val TAG = "LocalMediaStreamer"
    private var serverSocket: ServerSocket? = null
    @Volatile
    var serverPort: Int = 0
        private set

    private val activeStreams = ConcurrentHashMap<String, StreamDataSource>()
    private val streamOrder = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val executor = Executors.newCachedThreadPool()
    private val isRunning = AtomicBoolean(false)

    fun registerStream(source: StreamDataSource): String {
        ensureStarted()
        val token = UUID.randomUUID().toString().replace("-", "")
        activeStreams[token] = source
        synchronized(streamOrder) {
            streamOrder.add(token)
            while (streamOrder.size > 8) {
                val oldest = streamOrder.removeAt(0)
                activeStreams.remove(oldest)?.let { old -> runCatching { old.close() } }
            }
        }
        return "http://127.0.0.1:$serverPort/stream/$token"
    }

    fun unregisterStream(streamUrlOrToken: String) {
        val token = streamUrlOrToken.substringAfterLast('/')
        synchronized(streamOrder) {
            streamOrder.remove(token)
        }
        activeStreams.remove(token)?.let { source ->
            runCatching { source.close() }
        }
    }

    @Synchronized
    fun ensureStarted() {
        if (isRunning.get() && serverSocket != null && !serverSocket!!.isClosed) return
        runCatching {
            val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            serverPort = ss.localPort
            isRunning.set(true)
            executor.execute {
                while (isRunning.get() && !ss.isClosed) {
                    try {
                        val client = ss.accept()
                        executor.execute { handleClient(client) }
                    } catch (_: Exception) {
                        if (!isRunning.get()) break
                    }
                }
            }
        }.onFailure {
            Log.e(TAG, "Failed to start local streaming server", it)
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 30000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val firstLine = reader.readLine() ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')

            var rangeHeader: String? = null
            var line: String? = reader.readLine()
            while (!line.isNullOrBlank()) {
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(':').trim()
                }
                line = reader.readLine()
            }

            val token = path.substringAfterLast('/')
            val source = activeStreams[token]
            val output = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)

            if (source == null) {
                val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                output.write(notFound.toByteArray())
                output.flush()
                return
            }

            val totalLength = source.totalLength
            val mime = source.mimeType.ifBlank { "video/mp4" }

            var startOffset = 0L
            var endOffset = if (totalLength > 0L) totalLength - 1L else Long.MAX_VALUE
            var isRange = false

            if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                val rangeSpec = rangeHeader.substring(6).trim().substringBefore(',')
                val hyphen = rangeSpec.indexOf('-')
                if (hyphen != -1) {
                    val sStr = rangeSpec.substring(0, hyphen).trim()
                    val eStr = rangeSpec.substring(hyphen + 1).trim()
                    if (sStr.isEmpty() && eStr.isNotEmpty() && totalLength > 0L) {
                        val suffixLen = eStr.toLongOrNull() ?: 0L
                        startOffset = (totalLength - suffixLen).coerceAtLeast(0L)
                        endOffset = totalLength - 1L
                        isRange = true
                    } else if (sStr.isNotEmpty()) {
                        startOffset = sStr.toLongOrNull() ?: 0L
                        if (eStr.isNotEmpty()) {
                            endOffset = eStr.toLongOrNull() ?: endOffset
                        }
                        if (totalLength > 0L) {
                            endOffset = endOffset.coerceAtMost(totalLength - 1L)
                        }
                        isRange = true
                    }
                }
            }

            if (totalLength > 0L && startOffset >= totalLength) {
                val invalidRange = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalLength\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                output.write(invalidRange.toByteArray())
                output.flush()
                return
            }

            val contentLengthToSend = if (totalLength > 0L) (endOffset - startOffset + 1L).coerceAtLeast(0L) else 0L

            val responseHeaders = StringBuilder()
            if (isRange) {
                responseHeaders.append("HTTP/1.1 206 Partial Content\r\n")
                if (totalLength > 0L) {
                    responseHeaders.append("Content-Range: bytes $startOffset-$endOffset/$totalLength\r\n")
                    responseHeaders.append("Content-Length: $contentLengthToSend\r\n")
                }
            } else {
                responseHeaders.append("HTTP/1.1 200 OK\r\n")
                if (totalLength > 0L) {
                    responseHeaders.append("Content-Length: $totalLength\r\n")
                }
            }
            responseHeaders.append("Content-Type: $mime\r\n")
            responseHeaders.append("Accept-Ranges: bytes\r\n")
            responseHeaders.append("Connection: close\r\n\r\n")

            output.write(responseHeaders.toString().toByteArray())
            output.flush()

            if (method.equals("HEAD", ignoreCase = true)) {
                return
            }

            val buffer = ByteArray(64 * 1024)
            var currentOffset = startOffset
            val maxBytes = if (totalLength > 0L) endOffset + 1L else Long.MAX_VALUE

            while (currentOffset < maxBytes) {
                val toRead = if (totalLength > 0L) {
                    minOf(buffer.size.toLong(), maxBytes - currentOffset).toInt()
                } else {
                    buffer.size
                }
                if (toRead <= 0) break
                val read = source.read(buffer, currentOffset, toRead)
                if (read <= 0) break
                output.write(buffer, 0, read)
                currentOffset += read
            }
            output.flush()
        } catch (_: Exception) {
            // Socket closed by client or player seek - normal during streaming
        } finally {
            runCatching { socket.close() }
        }
    }
}
