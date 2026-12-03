package com.example.ui.dual

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FileUtils
import com.example.model.BookmarkShortcut
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.example.model.StorageSourceType
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

enum class DualDiskKind {
    LOCAL_INTERNAL,
    LOCAL_REMOVABLE,
    NETWORK_SERVER,
    CLOUD,
    FAVORITE
}

data class DualPanelSource(
    val id: String,
    val title: String,
    val subtitle: String,
    val rootPath: String,
    val sourceType: StorageSourceType,
    val connectionId: Long? = null,
    val kind: DualDiskKind = DualDiskKind.LOCAL_INTERNAL
) {
    fun isSameTargetAs(other: DualPanelSource?): Boolean {
        if (other == null) return false
        return sourceType == other.sourceType &&
            rootPath == other.rootPath &&
            connectionId == other.connectionId
    }
}

fun buildAvailableDualPanelSources(
    localVolumes: List<LocalStorageVolume>,
    cloudSafVolumes: List<LocalStorageVolume>,
    networkConnections: List<NetworkConnection>,
    bookmarks: List<BookmarkShortcut>
): Pair<List<DualPanelSource>, List<DualPanelSource>> {
    val storages = mutableListOf<DualPanelSource>()

    localVolumes.forEach { vol ->
        val freeText = if (vol.freeBytes > 0L) "${FileUtils.formatBytes(vol.freeBytes)} free" else vol.subtitle
        storages += DualPanelSource(
            id = "vol_${vol.id}",
            title = vol.title,
            subtitle = freeText,
            rootPath = vol.path,
            sourceType = vol.sourceType,
            connectionId = null,
            kind = if (vol.isRemovable) DualDiskKind.LOCAL_REMOVABLE else DualDiskKind.LOCAL_INTERNAL
        )
    }

    networkConnections.forEach { conn ->
        val src = when (conn.protocol) {
            NetworkProtocol.SMB -> StorageSourceType.SMB
            NetworkProtocol.WEBDAV -> StorageSourceType.WEBDAV
            NetworkProtocol.FTP -> StorageSourceType.FTP
            NetworkProtocol.SFTP -> StorageSourceType.SFTP
            NetworkProtocol.CLOUD_WEBDAV -> StorageSourceType.CLOUD_WEBDAV
        }
        storages += DualPanelSource(
            id = "net_${conn.id}",
            title = conn.name,
            subtitle = "${conn.protocol.badge} • ${conn.host}",
            rootPath = conn.shareOrPath,
            sourceType = src,
            connectionId = conn.id,
            kind = if (conn.protocol == NetworkProtocol.CLOUD_WEBDAV) {
                DualDiskKind.CLOUD
            } else {
                DualDiskKind.NETWORK_SERVER
            }
        )
    }

    cloudSafVolumes.forEach { cloudVol ->
        storages += DualPanelSource(
            id = "cloud_${cloudVol.id}",
            title = cloudVol.title,
            subtitle = cloudVol.subtitle,
            rootPath = cloudVol.path,
            sourceType = cloudVol.sourceType,
            connectionId = null,
            kind = DualDiskKind.CLOUD
        )
    }

    val favorites = bookmarks.map { bm ->
        DualPanelSource(
            id = "bm_${bm.id}",
            title = bm.title,
            subtitle = bm.subtitle,
            rootPath = bm.targetPath,
            sourceType = bm.sourceType,
            connectionId = bm.connectionId,
            kind = DualDiskKind.FAVORITE
        )
    }

    return storages to favorites
}

fun pickInitialDualPanelSources(
    storages: List<DualPanelSource>,
    favorites: List<DualPanelSource>,
    preferredPrimary: DualPanelSource? = null
): Pair<DualPanelSource?, DualPanelSource?> {
    val pane1 = preferredPrimary ?: storages.firstOrNull() ?: favorites.firstOrNull()
    val allCandidates = storages + favorites
    val pane2 = allCandidates.firstOrNull { !it.isSameTargetAs(pane1) } ?: pane1
    return pane1 to pane2
}

fun pickInitialDualPanelPage(preferredPrimary: DualPanelSource?): Int =
    if (preferredPrimary != null) 1 else 0

fun DualDiskKind.icon(): ImageVector = when (this) {
    DualDiskKind.LOCAL_INTERNAL -> Icons.Rounded.PhoneAndroid
    DualDiskKind.LOCAL_REMOVABLE -> Icons.Rounded.SdStorage
    DualDiskKind.NETWORK_SERVER -> Icons.Rounded.FolderShared
    DualDiskKind.CLOUD -> Icons.Rounded.CloudQueue
    DualDiskKind.FAVORITE -> Icons.Rounded.Star
}

fun StorageSourceType.shortDiskLabel(): String = when (this) {
    StorageSourceType.LOCAL_PATH -> "Local"
    StorageSourceType.SAF_TREE -> "Mounted"
    StorageSourceType.SMB -> "SMB"
    StorageSourceType.WEBDAV -> "WebDAV"
    StorageSourceType.FTP -> "FTP"
    StorageSourceType.SFTP -> "SFTP"
    StorageSourceType.CLOUD_WEBDAV, StorageSourceType.CLOUD_SAF -> "Cloud"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualPanelDiskPickerSheet(
    paneNumber: Int,
    currentSource: DualPanelSource?,
    storages: List<DualPanelSource>,
    favorites: List<DualPanelSource>,
    onSelect: (DualPanelSource) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("dual_disk_picker_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Switch Panel $paneNumber Location",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Choose any storage, network server, cloud, or favorite",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (storages.isNotEmpty()) {
                    item(key = "header_storages") {
                        Text(
                            text = "STORAGES & SERVERS",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(storages, key = { it.id }) { source ->
                        DiskPickerOptionRow(
                            source = source,
                            isSelected = source.isSameTargetAs(currentSource),
                            onClick = {
                                onSelect(source)
                                onDismiss()
                            }
                        )
                    }
                }

                if (favorites.isNotEmpty()) {
                    item(key = "header_favorites") {
                        Text(
                            text = "FAVORITES",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(favorites, key = { it.id }) { source ->
                        DiskPickerOptionRow(
                            source = source,
                            isSelected = source.isSameTargetAs(currentSource),
                            onClick = {
                                onSelect(source)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiskPickerOptionRow(
    source: DualPanelSource,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(shape)
            .glassSpecularBorder(shape)
            .clickable(onClick = onClick)
            .testTag("dual_disk_option_${source.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                },
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = source.kind.icon(),
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${source.sourceType.shortDiskLabel()} • ${source.subtitle}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}


