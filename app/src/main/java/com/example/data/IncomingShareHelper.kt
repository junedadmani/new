package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import androidx.documentfile.provider.DocumentFile
import java.util.Locale

data class SharedIncomingItem(
    val uri: Uri?,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val textFallback: String? = null
)

data class IncomingShareBatch(
    val id: Long = System.currentTimeMillis(),
    val items: List<SharedIncomingItem>
) {
    val totalBytes: Long
        get() = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

object IncomingShareHelper {

    fun extractSharedBatch(context: Context, intent: Intent?): IncomingShareBatch? {
        if (intent == null) return null
        val action = intent.action ?: return null
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null

        val uris = LinkedHashSet<Uri>()
        when (action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                    uris.add(it)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { list ->
                    uris.addAll(list)
                }
            }
        }

        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        val items = mutableListOf<SharedIncomingItem>()
        if (uris.isNotEmpty()) {
            uris.forEachIndexed { idx, uri ->
                items.add(resolveUriMeta(context, uri, intent.type, idx))
            }
        } else {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            if (!sharedText.isNullOrBlank()) {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    ?.let { FileUtils.sanitizeSingleName(it) }
                    ?.take(48)
                val baseName = if (!subject.isNullOrBlank()) subject else "Shared_Note_${System.currentTimeMillis() % 100000}"
                val fileName = if (baseName.endsWith(".txt", ignoreCase = true)) baseName else "$baseName.txt"
                val bytes = sharedText.toByteArray(Charsets.UTF_8)
                items.add(
                    SharedIncomingItem(
                        uri = null,
                        displayName = fileName,
                        sizeBytes = bytes.size.toLong(),
                        mimeType = "text/plain",
                        textFallback = sharedText
                    )
                )
            }
        }

        if (items.isEmpty()) return null
        return IncomingShareBatch(
            id = System.currentTimeMillis(),
            items = items
        )
    }

    fun resolveUriMeta(
        context: Context,
        uri: Uri,
        intentMimeType: String? = null,
        index: Int = 0
    ): SharedIncomingItem {
        var name: String? = null
        var size = -1L

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (name.isNullOrBlank()) {
            name = runCatching { DocumentFile.fromSingleUri(context, uri)?.name }.getOrNull()
        }
        if (name.isNullOrBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        }

        val resolvedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            ?: intentMimeType?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: FileUtils.inferMimeType(name.orEmpty(), false)

        val safeName = FileUtils.sanitizeSingleName(name.orEmpty()) ?: run {
            val ext = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(resolvedMime.lowercase(Locale.US))
                ?.let { ".$it" }
                .orEmpty()
            "shared_file_${index + 1}_${System.currentTimeMillis() % 10000}$ext"
        }

        val resolvedSize = if (size >= 0L) {
            size
        } else {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            }.getOrDefault(0L).coerceAtLeast(0L)
        }

        return SharedIncomingItem(
            uri = uri,
            displayName = safeName,
            sizeBytes = resolvedSize,
            mimeType = resolvedMime
        )
    }
}
