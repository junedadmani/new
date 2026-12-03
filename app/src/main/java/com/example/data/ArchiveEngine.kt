package com.example.data

import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class ArchiveFormat(val extension: String, val label: String) {
    ZIP("zip", "ZIP"),
    SEVEN_Z("7z", "7Z")
}

data class ArchiveEntryInfo(
    val fullPath: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedSizeBytes: Long,
    val lastModifiedMs: Long
)

data class ArchiveInspection(
    val format: ArchiveFormat,
    val entries: List<ArchiveEntryInfo>,
    val totalUncompressedBytes: Long,
    val requiresPassword: Boolean = false
)

class ArchivePasswordRequiredException(message: String = "Archive is password protected.") : Exception(message)

object ArchiveEngine {

    private val supportedInspectExtensions = setOf("zip", "7z")

    fun detectFormat(fileName: String): ArchiveFormat? {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "zip" -> ArchiveFormat.ZIP
            "7z" -> ArchiveFormat.SEVEN_Z
            else -> null
        }
    }

    fun isSupportedArchive(fileName: String): Boolean {
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) in supportedInspectExtensions
    }

    fun inspectArchive(archiveFile: File, password: String? = null): Result<ArchiveInspection> = runCatching {
        val format = detectFormat(archiveFile.name)
            ?: throw IllegalArgumentException("Unsupported archive format: ${archiveFile.name}")
        if (!archiveFile.exists() || !archiveFile.canRead()) {
            throw IllegalStateException("Cannot read archive '${archiveFile.name}'.")
        }

        val rawItems = when (format) {
            ArchiveFormat.ZIP -> inspectZip(archiveFile)
            ArchiveFormat.SEVEN_Z -> inspectSevenZ(archiveFile, password)
        }

        val normalized = normalizeArchiveHierarchy(rawItems)
        val totalSize = normalized.filterNot { it.isDirectory }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        ArchiveInspection(
            format = format,
            entries = normalized,
            totalUncompressedBytes = totalSize,
            requiresPassword = false
        )
    }

    fun extractAll(
        archiveFile: File,
        destDir: File,
        password: String? = null,
        control: TransferControl? = null,
        onEntryStart: ((String) -> Unit)? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        onEntryFinished: (() -> Unit)? = null
    ): Result<Int> = runCatching {
        val format = detectFormat(archiveFile.name)
            ?: throw IllegalArgumentException("Unsupported archive format: ${archiveFile.name}")
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw SecurityException("Cannot create extraction folder '${destDir.name}'.")
        }
        val canonicalRoot = destDir.canonicalFile

        when (format) {
            ArchiveFormat.ZIP -> extractZip(
                archiveFile = archiveFile,
                canonicalRoot = canonicalRoot,
                control = control,
                onEntryStart = onEntryStart,
                onBytesDelta = onBytesDelta,
                onEntryFinished = onEntryFinished
            )
            ArchiveFormat.SEVEN_Z -> extractSevenZ(
                archiveFile = archiveFile,
                canonicalRoot = canonicalRoot,
                password = password,
                control = control,
                onEntryStart = onEntryStart,
                onBytesDelta = onBytesDelta,
                onEntryFinished = onEntryFinished
            )
        }
    }

    fun extractSingleEntryToFile(
        archiveFile: File,
        entryFullPath: String,
        destFile: File,
        password: String? = null
    ): Result<File> = runCatching {
        val format = detectFormat(archiveFile.name)
            ?: throw IllegalArgumentException("Unsupported archive format: ${archiveFile.name}")
        val normalizedTarget = normalizeEntryPath(entryFullPath)
        destFile.parentFile?.mkdirs()

        when (format) {
            ArchiveFormat.ZIP -> {
                ZipFile(archiveFile).use { zip ->
                    val entry = zip.entries().asSequence().firstOrNull {
                        normalizeEntryPath(it.name) == normalizedTarget && !it.isDirectory
                    } ?: throw IllegalArgumentException("Entry '$entryFullPath' not found in archive.")
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(destFile).use { out ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                    }
                }
            }
            ArchiveFormat.SEVEN_Z -> {
                try {
                    RandomAccessFile(archiveFile, "r").channel.use { channel ->
                        val builder = SevenZFile.builder().setSeekableByteChannel(channel)
                        if (!password.isNullOrEmpty()) {
                            builder.setPassword(password.toCharArray())
                        }
                        builder.get().use { sevenZ ->
                            var found = false
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val entry = sevenZ.nextEntry ?: break
                                val path = normalizeEntryPath(entry.name.orEmpty())
                                if (!entry.isDirectory && path == normalizedTarget) {
                                    FileOutputStream(destFile).use { out ->
                                        while (true) {
                                            val read = sevenZ.read(buffer)
                                            if (read <= 0) break
                                            out.write(buffer, 0, read)
                                        }
                                    }
                                    found = true
                                    break
                                }
                            }
                            if (!found) {
                                throw IllegalArgumentException("Entry '$entryFullPath' not found in 7z archive.")
                            }
                        }
                    }
                } catch (e: PasswordRequiredException) {
                    throw ArchivePasswordRequiredException(e.message ?: "Password required for 7z archive.")
                }
            }
        }
        destFile
    }

    fun compressSources(
        sources: List<Pair<String, File>>,
        destArchiveFile: File,
        format: ArchiveFormat,
        control: TransferControl? = null,
        onEntryStart: ((String) -> Unit)? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        onEntryFinished: (() -> Unit)? = null
    ): Result<File> = runCatching {
        control?.checkCancelled()
        destArchiveFile.parentFile?.mkdirs()
        if (destArchiveFile.exists()) {
            destArchiveFile.delete()
        }

        val workItems = collectCompressionItems(sources)
        var succeeded = false
        try {
            when (format) {
                ArchiveFormat.ZIP -> writeZipArchive(
                    items = workItems,
                    destFile = destArchiveFile,
                    control = control,
                    onEntryStart = onEntryStart,
                    onBytesDelta = onBytesDelta,
                    onEntryFinished = onEntryFinished
                )
                ArchiveFormat.SEVEN_Z -> writeSevenZArchive(
                    items = workItems,
                    destFile = destArchiveFile,
                    control = control,
                    onEntryStart = onEntryStart,
                    onBytesDelta = onBytesDelta,
                    onEntryFinished = onEntryFinished
                )
            }
            succeeded = true
            destArchiveFile
        } finally {
            if (!succeeded) {
                runCatching { destArchiveFile.delete() }
            }
        }
    }

    private fun inspectZip(archiveFile: File): List<ArchiveEntryInfo> {
        val list = ArrayList<ArchiveEntryInfo>()
        ZipFile(archiveFile).use { zip ->
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                val entry = enum.nextElement()
                val normalized = normalizeEntryPath(entry.name)
                if (normalized.isEmpty()) continue
                val isDir = entry.isDirectory || entry.name.endsWith("/")
                val name = normalized.substringAfterLast('/')
                val parent = normalized.substringBeforeLast('/', "")
                list += ArchiveEntryInfo(
                    fullPath = normalized,
                    name = name,
                    parentPath = parent,
                    isDirectory = isDir,
                    sizeBytes = entry.size.coerceAtLeast(0L),
                    compressedSizeBytes = entry.compressedSize.coerceAtLeast(0L),
                    lastModifiedMs = entry.time.coerceAtLeast(0L)
                )
            }
        }
        return list
    }

    private fun inspectSevenZ(archiveFile: File, password: String?): List<ArchiveEntryInfo> {
        val list = ArrayList<ArchiveEntryInfo>()
        try {
            RandomAccessFile(archiveFile, "r").channel.use { channel ->
                val builder = SevenZFile.builder().setSeekableByteChannel(channel)
                if (!password.isNullOrEmpty()) {
                    builder.setPassword(password.toCharArray())
                }
                builder.get().use { sevenZ ->
                    for (entry in sevenZ.entries) {
                        val rawName = entry.name.orEmpty()
                        val normalized = normalizeEntryPath(rawName)
                        if (normalized.isEmpty()) continue
                        val name = normalized.substringAfterLast('/')
                        val parent = normalized.substringBeforeLast('/', "")
                        val modified = runCatching {
                            if (entry.hasLastModifiedDate) entry.lastModifiedDate.time else 0L
                        }.getOrDefault(0L)
                        list += ArchiveEntryInfo(
                            fullPath = normalized,
                            name = name,
                            parentPath = parent,
                            isDirectory = entry.isDirectory,
                            sizeBytes = entry.size.coerceAtLeast(0L),
                            compressedSizeBytes = 0L,
                            lastModifiedMs = modified
                        )
                    }
                }
            }
        } catch (e: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(e.message ?: "Password required for 7z archive.")
        }
        return list
    }

    private fun normalizeArchiveHierarchy(items: List<ArchiveEntryInfo>): List<ArchiveEntryInfo> {
        val byPath = LinkedHashMap<String, ArchiveEntryInfo>()
        for (item in items) {
            byPath[item.fullPath] = item
        }
        // Ensure implicit parent folders exist so hierarchical browsing inside archive always works
        val existingKeys = byPath.keys.toList()
        for (path in existingKeys) {
            var current = path.substringBeforeLast('/', "")
            while (current.isNotEmpty()) {
                if (current !in byPath) {
                    byPath[current] = ArchiveEntryInfo(
                        fullPath = current,
                        name = current.substringAfterLast('/'),
                        parentPath = current.substringBeforeLast('/', ""),
                        isDirectory = true,
                        sizeBytes = 0L,
                        compressedSizeBytes = 0L,
                        lastModifiedMs = 0L
                    )
                }
                current = current.substringBeforeLast('/', "")
            }
        }
        return byPath.values.toList()
    }

    private fun extractZip(
        archiveFile: File,
        canonicalRoot: File,
        control: TransferControl?,
        onEntryStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?,
        onEntryFinished: (() -> Unit)?
    ): Int {
        var count = 0
        ZipFile(archiveFile).use { zip ->
            val enum = zip.entries()
            while (enum.hasMoreElements()) {
                control?.checkCancelled()
                val entry: ZipEntry = enum.nextElement()
                val relPath = normalizeEntryPath(entry.name)
                if (relPath.isEmpty()) continue
                val outFile = resolveSafeChild(canonicalRoot, relPath)
                if (entry.isDirectory || entry.name.endsWith("/")) {
                    outFile.mkdirs()
                    continue
                }
                outFile.parentFile?.mkdirs()
                onEntryStart?.invoke(outFile.name)
                var succeeded = false
                try {
                    zip.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { output ->
                            TransferStreamHelper.copyWithProgress(
                                input = input,
                                output = output,
                                control = control,
                                onBytesDelta = onBytesDelta
                            )
                        }
                    }
                    succeeded = true
                    count++
                    onEntryFinished?.invoke()
                } finally {
                    if (!succeeded) runCatching { outFile.delete() }
                }
            }
        }
        return count
    }

    private fun extractSevenZ(
        archiveFile: File,
        canonicalRoot: File,
        password: String?,
        control: TransferControl?,
        onEntryStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?,
        onEntryFinished: (() -> Unit)?
    ): Int {
        var count = 0
        try {
            RandomAccessFile(archiveFile, "r").channel.use { channel ->
                val builder = SevenZFile.builder().setSeekableByteChannel(channel)
                if (!password.isNullOrEmpty()) {
                    builder.setPassword(password.toCharArray())
                }
                builder.get().use { sevenZ ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        control?.checkCancelled()
                        val entry = sevenZ.nextEntry ?: break
                        val relPath = normalizeEntryPath(entry.name.orEmpty())
                        if (relPath.isEmpty()) continue
                        val outFile = resolveSafeChild(canonicalRoot, relPath)
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                            continue
                        }
                        outFile.parentFile?.mkdirs()
                        onEntryStart?.invoke(outFile.name)
                        var succeeded = false
                        try {
                            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { output ->
                                while (true) {
                                    control?.checkCancelled()
                                    val read = sevenZ.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    onBytesDelta?.invoke(read.toLong())
                                }
                            }
                            succeeded = true
                            count++
                            onEntryFinished?.invoke()
                        } finally {
                            if (!succeeded) runCatching { outFile.delete() }
                        }
                    }
                }
            }
        } catch (e: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(e.message ?: "Password required for 7z archive.")
        }
        return count
    }

    private data class CompressItem(
        val archivePath: String,
        val file: File,
        val isDirectory: Boolean
    )

    private fun collectCompressionItems(sources: List<Pair<String, File>>): List<CompressItem> {
        val result = ArrayList<CompressItem>()
        for ((topName, rootFile) in sources) {
            val cleanTop = normalizeEntryPath(topName)
            if (cleanTop.isEmpty() || !rootFile.exists()) continue
            if (!rootFile.isDirectory) {
                result += CompressItem(archivePath = cleanTop, file = rootFile, isDirectory = false)
            } else {
                result += CompressItem(archivePath = cleanTop, file = rootFile, isDirectory = true)
                val rootPrefix = rootFile.canonicalPath
                rootFile.walkTopDown().forEach { f ->
                    if (f.canonicalPath == rootPrefix) return@forEach
                    val rel = f.canonicalPath.removePrefix(rootPrefix).trimStart(File.separatorChar)
                        .replace(File.separatorChar, '/')
                    if (rel.isNotEmpty()) {
                        result += CompressItem(
                            archivePath = "$cleanTop/$rel",
                            file = f,
                            isDirectory = f.isDirectory
                        )
                    }
                }
            }
        }
        return result
    }

    private fun writeZipArchive(
        items: List<CompressItem>,
        destFile: File,
        control: TransferControl?,
        onEntryStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?,
        onEntryFinished: (() -> Unit)?
    ) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destFile), 64 * 1024)).use { zos ->
            val buffer = ByteArray(64 * 1024)
            for (item in items) {
                control?.checkCancelled()
                if (item.isDirectory) {
                    val dirPath = if (item.archivePath.endsWith("/")) item.archivePath else "${item.archivePath}/"
                    zos.putNextEntry(ZipEntry(dirPath))
                    zos.closeEntry()
                } else {
                    onEntryStart?.invoke(item.file.name)
                    val entry = ZipEntry(item.archivePath).apply {
                        time = item.file.lastModified()
                    }
                    zos.putNextEntry(entry)
                    BufferedInputStream(FileInputStream(item.file), 64 * 1024).use { input ->
                        while (true) {
                            control?.checkCancelled()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                            onBytesDelta?.invoke(read.toLong())
                        }
                    }
                    zos.closeEntry()
                    onEntryFinished?.invoke()
                }
            }
        }
    }

    private fun writeSevenZArchive(
        items: List<CompressItem>,
        destFile: File,
        control: TransferControl?,
        onEntryStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?,
        onEntryFinished: (() -> Unit)?
    ) {
        RandomAccessFile(destFile, "rw").channel.use { channel ->
            SevenZOutputFile(channel).use { sevenZ ->
                sevenZ.setContentCompression(SevenZMethod.LZMA2)
                val buffer = ByteArray(64 * 1024)
                for (item in items) {
                    control?.checkCancelled()
                    val entry = SevenZArchiveEntry().apply {
                        name = item.archivePath
                        isDirectory = item.isDirectory
                        if (!item.isDirectory) {
                            size = item.file.length()
                        }
                        setLastModifiedDate(Date(item.file.lastModified().coerceAtLeast(0L)))
                    }
                    sevenZ.putArchiveEntry(entry)
                    if (!item.isDirectory) {
                        onEntryStart?.invoke(item.file.name)
                        BufferedInputStream(FileInputStream(item.file), 64 * 1024).use { input ->
                            while (true) {
                                control?.checkCancelled()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                sevenZ.write(buffer, 0, read)
                                onBytesDelta?.invoke(read.toLong())
                            }
                        }
                        onEntryFinished?.invoke()
                    }
                    sevenZ.closeArchiveEntry()
                }
                sevenZ.finish()
            }
        }
    }

    private fun normalizeEntryPath(rawPath: String): String {
        val parts = rawPath.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
        return parts.joinToString("/")
    }

    private fun resolveSafeChild(canonicalRoot: File, relPath: String): File {
        val candidate = File(canonicalRoot, relPath).canonicalFile
        val rootPrefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separatorChar
        if (!candidate.path.startsWith(rootPrefix) && candidate.path != canonicalRoot.path) {
            throw SecurityException("Blocked unsafe archive path: $relPath")
        }
        return candidate
    }
}
