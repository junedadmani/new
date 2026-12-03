package com.example.data.network

import android.content.Context
import android.util.Xml
import com.example.data.FileUtils
import com.example.data.TransferControl
import com.example.data.TransferStreamHelper
import com.example.model.FileEntry
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.Credentials
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.xmlpull.v1.XmlPullParser
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class WebDavClient(private val context: Context) {

    private val baseHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .connectionSpecs(
            listOf(
                ConnectionSpec.MODERN_TLS,
                ConnectionSpec.COMPATIBLE_TLS,
                ConnectionSpec.CLEARTEXT
            )
        )
        .build()

    private fun clientFor(conn: NetworkConnection): OkHttpClient {
        val parsedHost = LanSocketHelper.parseHostInput(conn.host).host
        val isLan = LanSocketHelper.isPrivateOrLanHost(parsedHost)
        val lanFactory = if (isLan) LanSocketHelper.getLanSocketFactory(context, parsedHost) else null
        if (!isLan && lanFactory == null && !conn.useTls) return baseHttpClient

        return baseHttpClient.newBuilder().apply {
            if (lanFactory != null) {
                socketFactory(lanFactory)
            }
            if (conn.useTls) {
                if (isLan) {
                    val tm = LanSocketHelper.createLanTrustManager()
                    sslSocketFactory(LanSocketHelper.createLanSslSocketFactory(tm), tm)
                    hostnameVerifier(LanSocketHelper.createLanHostnameVerifier())
                }
            }
        }.build()
    }

    private fun buildUrl(conn: NetworkConnection, remotePath: String): String {
        val parsed = LanSocketHelper.parseHostInput(conn.host)
        val cleanHost = parsed.host.ifBlank { conn.host.trim() }
        val effectivePort = parsed.extractedPort ?: conn.port
        val scheme = if (conn.useTls) "https" else "http"
        val portPart = when {
            conn.useTls && effectivePort == 443 -> ""
            !conn.useTls && effectivePort == 80 -> ""
            else -> ":$effectivePort"
        }
        val effectivePath = remotePath.ifBlank {
            parsed.extractedShareOrPath?.let { "/$it" } ?: "/"
        }
        val normalizedPath = "/" + effectivePath.trim('/').replace(" ", "%20")
        return "$scheme://$cleanHost$portPart$normalizedPath"
    }

    private fun Request.Builder.applyAuth(conn: NetworkConnection): Request.Builder {
        if (!conn.isAnonymous && conn.username.isNotBlank()) {
            header("Authorization", Credentials.basic(conn.username, conn.password))
        }
        return this
    }

    suspend fun testConnection(conn: NetworkConnection): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val client = clientFor(conn)
            val url = buildUrl(conn, conn.shareOrPath)
            val propBody = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .method("PROPFIND", propBody)
                .header("Depth", "0")
                .applyAuth(conn)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code in 200..299 || resp.code == 207) {
                    return@runCatching "Connected (${resp.code} WebDAV OK)"
                }
                if (resp.code == 400 || resp.code == 405 || resp.code == 501) {
                    // Retry with Depth: 1 for servers that disallow Depth: 0
                    val retryReq = Request.Builder()
                        .url(if (url.endsWith("/")) url else "$url/")
                        .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
                        .header("Depth", "1")
                        .applyAuth(conn)
                        .build()
                    client.newCall(retryReq).execute().use { retryResp ->
                        if (retryResp.code in 200..299 || retryResp.code == 207) {
                            return@runCatching "Connected (${retryResp.code} WebDAV OK)"
                        }
                        throw IllegalStateException("Server returned HTTP ${retryResp.code}: ${retryResp.message}")
                    }
                }
                throw IllegalStateException("Server returned HTTP ${resp.code}: ${resp.message}")
            }
        }
    }

    suspend fun listDirectory(
        conn: NetworkConnection,
        remotePath: String
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val targetPath = remotePath.ifBlank { conn.shareOrPath }.ifBlank { "/" }
            val url = buildUrl(conn, targetPath).let { if (it.endsWith("/")) it else "$it/" }
            val propBody = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .method("PROPFIND", propBody)
                .header("Depth", "1")
                .applyAuth(conn)
                .build()

            clientFor(conn).newCall(req).execute().use { resp ->
                if (resp.code != 207 && resp.code !in 200..299) {
                    throw IllegalStateException("WebDAV error HTTP ${resp.code}: ${resp.message}")
                }
                val xmlText = resp.body?.string().orEmpty()
                parseMultiStatusXml(xmlText, targetPath, conn)
            }
        }
    }

    suspend fun createDirectory(conn: NetworkConnection, parentPath: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = FileUtils.sanitizeSingleName(name) ?: throw IllegalArgumentException("Invalid folder name.")
                val fullPath = joinRemotePath(parentPath, safe)
                val req = Request.Builder()
                    .url(buildUrl(conn, fullPath))
                    .method("MKCOL", ByteArray(0).toRequestBody(null))
                    .applyAuth(conn)
                    .build()
                clientFor(conn).newCall(req).execute().use { resp ->
                    if (resp.code !in 200..299) {
                        throw IllegalStateException("MKCOL failed (HTTP ${resp.code})")
                    }
                }
            }
        }

    suspend fun delete(conn: NetworkConnection, remotePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(conn, remotePath))
                .delete()
                .applyAuth(conn)
                .build()
            clientFor(conn).newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw IllegalStateException("DELETE failed (HTTP ${resp.code})")
                }
            }
        }
    }

    suspend fun rename(conn: NetworkConnection, oldPath: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = FileUtils.sanitizeSingleName(newName) ?: throw IllegalArgumentException("Invalid name.")
                val parent = oldPath.trimEnd('/').substringBeforeLast('/', "")
                val newPath = joinRemotePath(parent, safe)
                val req = Request.Builder()
                    .url(buildUrl(conn, oldPath))
                    .method("MOVE", ByteArray(0).toRequestBody(null))
                    .header("Destination", buildUrl(conn, newPath))
                    .header("Overwrite", "F")
                    .applyAuth(conn)
                    .build()
                clientFor(conn).newCall(req).execute().use { resp ->
                    if (resp.code !in 200..299) {
                        throw IllegalStateException("MOVE failed (HTTP ${resp.code})")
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
                control?.checkCancelled()
                val req = Request.Builder()
                    .url(buildUrl(conn, remotePath))
                    .get()
                    .applyAuth(conn)
                    .build()
                val call = clientFor(conn).newCall(req)
                val cancelHandle = Closeable { call.cancel() }
                control?.register(cancelHandle)
                var succeeded = false
                try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("Download failed (HTTP ${resp.code})")
                        val body = resp.body ?: throw IllegalStateException("Empty response body.")
                        body.byteStream().use { input ->
                            destFile.outputStream().use { output ->
                                TransferStreamHelper.copyWithProgress(
                                    input = input,
                                    output = output,
                                    control = control,
                                    onBytesDelta = onBytesDelta
                                )
                            }
                        }
                    }
                    succeeded = true
                    destFile
                } finally {
                    control?.unregister(cancelHandle)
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
        val tempDir = File(context.cacheDir, "skyfiles_webdav_upload").apply { mkdirs() }
        val tempFile = File.createTempFile("upload_", ".tmp", tempDir)
        try {
            runCatching {
                control?.checkCancelled()
                val safe = FileUtils.sanitizeSingleName(fileName) ?: throw IllegalArgumentException("Invalid file name.")
                tempFile.outputStream().use { out ->
                    TransferStreamHelper.copyWithProgress(
                        input = inputStream,
                        output = out,
                        control = control,
                        onBytesDelta = null
                    )
                }
                control?.checkCancelled()
                val mime = FileUtils.inferMimeType(safe, false).toMediaType()
                val body = object : RequestBody() {
                    override fun contentType(): MediaType = mime
                    override fun contentLength(): Long = tempFile.length()
                    override fun writeTo(sink: BufferedSink) {
                        tempFile.source().use { src ->
                            val buf = okio.Buffer()
                            while (true) {
                                control?.checkCancelled()
                                val read = src.read(buf, 64L * 1024L)
                                if (read == -1L) break
                                sink.write(buf, read)
                                sink.flush()
                                onBytesDelta?.invoke(read)
                            }
                        }
                    }
                }
                val req = Request.Builder()
                    .url(buildUrl(conn, joinRemotePath(parentPath, safe)))
                    .put(body)
                    .applyAuth(conn)
                    .build()
                val call = clientFor(conn).newCall(req)
                val cancelHandle = Closeable { call.cancel() }
                control?.register(cancelHandle)
                try {
                    call.execute().use { resp ->
                        if (resp.code !in 200..299) throw IllegalStateException("Upload failed (HTTP ${resp.code})")
                    }
                } finally {
                    control?.unregister(cancelHandle)
                }
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun parseMultiStatusXml(
        xml: String,
        requestedPath: String,
        conn: NetworkConnection
    ): List<FileEntry> {
        val entries = mutableListOf<FileEntry>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))

        var inResponse = false
        var href = ""
        var displayName = ""
        var isCollection = false
        var contentLength = 0L
        var lastModifiedMs = 0L
        var contentType = ""
        var currentTag = ""

        val cleanRequested = "/" + requestedPath.trim('/')

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val localName = parser.name.lowercase(Locale.US)
                    currentTag = localName
                    if (localName == "response") {
                        inResponse = true
                        href = ""
                        displayName = ""
                        isCollection = false
                        contentLength = 0L
                        lastModifiedMs = 0L
                        contentType = ""
                    } else if (inResponse && localName == "collection") {
                        isCollection = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inResponse) {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "href" -> href += text
                                "displayname" -> displayName = text
                                "getcontentlength" -> contentLength = text.toLongOrNull() ?: 0L
                                "getlastmodified" -> lastModifiedMs = parseHttpDate(text)
                                "getcontenttype" -> contentType = text
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val localName = parser.name.lowercase(Locale.US)
                    if (localName == "response" && inResponse) {
                        inResponse = false
                        val decodedPath = runCatching {
                            val raw = if (href.startsWith("http")) {
                                java.net.URI(href).rawPath
                            } else {
                                href
                            }
                            URLDecoder.decode(raw, "UTF-8")
                        }.getOrDefault(href)

                        val normalizedHref = "/" + decodedPath.trim('/')
                        if (normalizedHref != cleanRequested && normalizedHref.isNotBlank()) {
                            val name = displayName.ifBlank {
                                normalizedHref.trimEnd('/').substringAfterLast('/')
                            }
                            if (name.isNotBlank()) {
                                val mime = contentType.ifBlank { FileUtils.inferMimeType(name, isCollection) }
                                val srcType = if (conn.cloudProviderName != null) {
                                    StorageSourceType.CLOUD_WEBDAV
                                } else {
                                    StorageSourceType.WEBDAV
                                }
                                entries.add(
                                    FileEntry(
                                        id = "webdav_${conn.id}_$normalizedHref",
                                        name = name,
                                        path = normalizedHref,
                                        isDirectory = isCollection,
                                        sizeBytes = if (isCollection) 0L else contentLength,
                                        lastModifiedMs = lastModifiedMs,
                                        mimeType = mime,
                                        isHidden = name.startsWith("."),
                                        isImage = !isCollection && FileUtils.isImageFile(name, mime),
                                        sourceType = srcType,
                                        connectionId = conn.id
                                    )
                                )
                            }
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return entries
    }

    private fun parseHttpDate(value: String): Long {
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            runCatching {
                return SimpleDateFormat(pattern, Locale.US).parse(value)?.time ?: 0L
            }
        }
        return 0L
    }

    private fun joinRemotePath(parent: String, child: String): String {
        val p = parent.trimEnd('/')
        return if (p.isEmpty()) "/$child" else "$p/$child"
    }

    companion object {
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:displayname/>
    <D:resourcetype/>
    <D:getcontentlength/>
    <D:getlastmodified/>
    <D:getcontenttype/>
  </D:prop>
</D:propfind>"""
    }
}
