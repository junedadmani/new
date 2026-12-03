package com.example.model

enum class StorageSourceType {
    LOCAL_PATH,
    SAF_TREE,
    SMB,
    WEBDAV,
    FTP,
    SFTP,
    CLOUD_WEBDAV,
    CLOUD_SAF;

    val isRemoteNetwork: Boolean
        get() = this == SMB || this == WEBDAV || this == FTP || this == SFTP || this == CLOUD_WEBDAV
}

enum class NetworkProtocol(
    val displayName: String,
    val defaultPort: Int,
    val badge: String,
    val supportsTls: Boolean
) {
    SMB("SMB / Samba", 445, "SMB", false),
    WEBDAV("WebDAV", 443, "WebDAV", true),
    FTP("FTP / FTPS", 21, "FTP", true),
    SFTP("SFTP (SSH)", 22, "SFTP", false),
    CLOUD_WEBDAV("Cloud WebDAV", 443, "Cloud", true)
}

data class FileEntry(
    val id: String,
    val name: String,
    val path: String,
    val uriString: String? = null,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val isHidden: Boolean,
    val isImage: Boolean,
    val isInsideHiddenMediaDir: Boolean = false,
    val childCount: Int? = null,
    val sourceType: StorageSourceType,
    val connectionId: Long? = null
)

data class ClipboardBatch(
    val entries: List<FileEntry>,
    val isCut: Boolean
)

data class TransferProgress(
    val title: String,
    val detail: String,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val isIndeterminate: Boolean = false
) {
    val fraction: Float
        get() = when {
            totalBytes > 0L -> (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalItems > 0 -> (completedItems.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val percent: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

enum class ConflictResolution {
    REPLACE,
    KEEP_BOTH,
    SKIP
}

data class ConflictDecision(
    val resolution: ConflictResolution,
    val applyToAll: Boolean = false
)

data class PasteConflictPrompt(
    val id: String,
    val sourceName: String,
    val sourceSizeBytes: Long,
    val sourceLastModifiedMs: Long,
    val existingSizeBytes: Long?,
    val existingLastModifiedMs: Long?,
    val isDirectory: Boolean,
    val isSameFile: Boolean,
    val remainingItems: Int
)

data class LocalStorageVolume(
    val id: String,
    val title: String,
    val subtitle: String,
    val path: String,
    val uriString: String? = null,
    val sourceType: StorageSourceType,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val isRemovable: Boolean = false,
    val isCloudProvider: Boolean = false,
    val mountedId: Long? = null
) {
    val usageFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class DiscoveredHost(
    val ipAddress: String,
    val hostName: String,
    val detectedProtocols: Set<NetworkProtocol>,
    val primaryPort: Int,
    val discoverySource: String,
    val protocolPorts: Map<NetworkProtocol, Int> = emptyMap()
)

data class NetworkConnection(
    val id: Long = 0,
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int,
    val shareOrPath: String = "/",
    val username: String = "",
    val password: String = "",
    val useTls: Boolean = true,
    val isAnonymous: Boolean = false,
    val cloudProviderName: String? = null
)

data class BookmarkShortcut(
    val id: Long = 0,
    val title: String,
    val subtitle: String,
    val targetPath: String,
    val uriString: String? = null,
    val sourceType: StorageSourceType,
    val connectionId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class VaultFolder(
    val id: Long = 0,
    val title: String,
    val targetPath: String,
    val uriString: String? = null,
    val sourceType: StorageSourceType,
    val connectionId: Long? = null,
    val hiddenAt: Long = System.currentTimeMillis()
)

data class TrashItem(
    val id: Long = 0,
    val name: String,
    val originalPath: String,
    val originalParentPath: String,
    val originalUriString: String? = null,
    val sourceType: StorageSourceType,
    val connectionId: Long? = null,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val trashLocalPath: String,
    val deletedAtMs: Long = System.currentTimeMillis()
)

data class CloudProviderPreset(
    val id: String,
    val name: String,
    val tagline: String,
    val defaultHost: String,
    val defaultPath: String,
    val defaultPort: Int = 443,
    val useSafPicker: Boolean = false
)

object CloudPresets {
    val all = listOf(
        CloudProviderPreset(
            id = "android_cloud_picker",
            name = "Google Drive / OneDrive / Dropbox",
            tagline = "Mount directly via Android Cloud Storage Picker",
            defaultHost = "",
            defaultPath = "",
            useSafPicker = true
        ),
        CloudProviderPreset(
            id = "nextcloud",
            name = "Nextcloud",
            tagline = "Self-hosted or hosted WebDAV cloud",
            defaultHost = "cloud.example.com",
            defaultPath = "/remote.php/dav/files/username/"
        ),
        CloudProviderPreset(
            id = "owncloud",
            name = "ownCloud",
            tagline = "WebDAV enterprise & personal cloud",
            defaultHost = "owncloud.example.com",
            defaultPath = "/remote.php/webdav/"
        ),
        CloudProviderPreset(
            id = "koofr",
            name = "Koofr Cloud",
            tagline = "EU privacy cloud over WebDAV",
            defaultHost = "app.koofr.net",
            defaultPath = "/dav/Koofr/"
        ),
        CloudProviderPreset(
            id = "pcloud",
            name = "pCloud",
            tagline = "Encrypted cloud drive via WebDAV",
            defaultHost = "webdav.pcloud.com",
            defaultPath = "/"
        ),
        CloudProviderPreset(
            id = "box",
            name = "Box",
            tagline = "Cloud content management via WebDAV",
            defaultHost = "dav.box.com",
            defaultPath = "/dav/"
        )
    )
}
