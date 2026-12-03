package com.example.data

import android.webkit.MimeTypeMap
import com.example.model.AppSettings
import com.example.model.FileEntry
import com.example.model.SortBy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FileUtils {

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "avif"
    )

    private val textExtensions = setOf(
        "txt", "md", "json", "xml", "csv", "log", "kt", "java", "py", "js", "ts",
        "html", "css", "yaml", "yml", "ini", "conf", "sh", "properties", "gradle"
    )

    private val videoExtensions = setOf(
        "mp4", "mkv", "mov", "avi", "webm", "flv", "wmv", "m4v", "3gp", "ts", "m2ts", "mpg", "mpeg", "ogv"
    )
    private val audioExtensions = setOf(
        "mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma", "amr", "aiff", "alac"
    )
    private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

    fun inferMimeType(fileName: String, isDirectory: Boolean): String {
        if (isDirectory) return "inode/directory"
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isEmpty()) return "application/octet-stream"
        val systemMime = runCatching {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }.getOrNull()
        return systemMime
            ?: when (ext) {
                in imageExtensions -> "image/$ext"
                in videoExtensions -> "video/$ext"
                in audioExtensions -> "audio/$ext"
                in textExtensions -> "text/plain"
                "pdf" -> "application/pdf"
                "apk" -> "application/vnd.android.package-archive"
                in archiveExtensions -> "application/zip"
                else -> "application/octet-stream"
            }
    }

    fun isImageFile(fileName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("image/", ignoreCase = true)) return true
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in imageExtensions
    }

    fun isTextPreviewable(fileName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("text/", ignoreCase = true)) return true
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in textExtensions
    }

    fun isVideoFile(fileName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("video/", ignoreCase = true)) return true
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) in videoExtensions
    }

    fun isAudioFile(fileName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("audio/", ignoreCase = true)) return true
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) in audioExtensions
    }

    fun isPdfFile(fileName: String, mimeType: String): Boolean {
        if (mimeType.equals("application/pdf", ignoreCase = true)) return true
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) == "pdf"
    }

    fun isAppInstallerFile(fileName: String, mimeType: String): Boolean {
        if (mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)) return true
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) == "apk"
    }

    fun isMediaFile(fileName: String, mimeType: String): Boolean {
        return isVideoFile(fileName, mimeType) ||
            isAudioFile(fileName, mimeType) ||
            isImageFile(fileName, mimeType)
    }

    fun fileExtensionLabel(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "")
        if (ext.isBlank() || ext == fileName) return "FILE"
        return ext.uppercase(Locale.US).take(5)
    }

    fun isArchiveFile(fileName: String): Boolean {
        return fileName.substringAfterLast('.', "").lowercase(Locale.US) in archiveExtensions
    }

    fun displayName(entry: FileEntry, showExtensions: Boolean): String {
        if (entry.isDirectory || showExtensions) return entry.name
        val dotIndex = entry.name.lastIndexOf('.')
        return if (dotIndex > 0) entry.name.substring(0, dotIndex) else entry.name
    }

    fun sanitizeSingleName(rawName: String): String? {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains('\u0000')) return null
        return trimmed
    }

    fun nextAvailableName(rawName: String, exists: (String) -> Boolean): String {
        val safeName = sanitizeSingleName(rawName) ?: "file_${System.currentTimeMillis()}"
        if (!exists(safeName)) return safeName
        val dotIdx = safeName.lastIndexOf('.')
        val base = if (dotIdx > 0) safeName.substring(0, dotIdx) else safeName
        val ext = if (dotIdx > 0) safeName.substring(dotIdx) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = "$base ($index)$ext"
            if (!exists(candidate)) return candidate
            index++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatDate(timestampMs: Long): String {
        if (timestampMs <= 0L) return "—"
        val formatter = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
        return formatter.format(Date(timestampMs))
    }

    fun filterAndSort(
        entries: List<FileEntry>,
        settings: AppSettings,
        searchQuery: String,
        sortByOverride: SortBy?,
        sortAscendingOverride: Boolean?
    ): List<FileEntry> {
        val sortBy = sortByOverride ?: settings.defaultSortBy
        val ascending = sortAscendingOverride ?: settings.sortAscending
        val query = searchQuery.trim().lowercase(Locale.US)

        val filtered = entries.filter { entry ->
            val hiddenPass = when {
                !entry.isHidden && !entry.isInsideHiddenMediaDir -> true
                entry.isImage && settings.showHiddenImages -> true
                entry.isHidden && settings.showHiddenFiles -> true
                entry.isInsideHiddenMediaDir && entry.isImage -> settings.showHiddenImages
                else -> settings.showHiddenFiles
            }
            val searchPass = query.isEmpty() || entry.name.lowercase(Locale.US).contains(query)
            hiddenPass && searchPass
        }

        val comparator = Comparator<FileEntry> { a, b ->
            if (settings.foldersFirst && a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val base = when (sortBy) {
                SortBy.NAME -> a.name.compareTo(b.name, ignoreCase = true)
                SortBy.SIZE -> a.sizeBytes.compareTo(b.sizeBytes)
                SortBy.DATE -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                SortBy.TYPE -> {
                    val extA = a.name.substringAfterLast('.', "")
                    val extB = b.name.substringAfterLast('.', "")
                    extA.compareTo(extB, ignoreCase = true).takeIf { it != 0 }
                        ?: a.name.compareTo(b.name, ignoreCase = true)
                }
            }
            if (ascending) base else -base
        }
        return filtered.sortedWith(comparator)
    }
}
