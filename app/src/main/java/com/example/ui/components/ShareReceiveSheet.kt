package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FileUtils
import com.example.data.IncomingShareBatch
import com.example.model.BookmarkShortcut
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.example.model.StorageSourceType
import kotlinx.coroutines.launch

private data class ShareFolderTarget(
    val title: String,
    val parentPath: String,
    val sourceType: StorageSourceType,
    val connectionId: Long?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareReceiveSheet(
    batch: IncomingShareBatch,
    localVolumes: List<LocalStorageVolume>,
    cloudSafVolumes: List<LocalStorageVolume>,
    networkConnections: List<NetworkConnection>,
    bookmarks: List<BookmarkShortcut>,
    onQuickSaveTo: (title: String, path: String, sourceType: StorageSourceType, connectionId: Long?) -> Unit,
    onBrowseDestination: (title: String, path: String, sourceType: StorageSourceType, connectionId: Long?) -> Unit,
    onCreateNewFolder: suspend (
        sourceType: StorageSourceType,
        parentPath: String,
        folderName: String,
        connectionId: Long?
    ) -> Result<String>,
    onDismissKeepPending: () -> Unit,
    onCancelShare: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val count = batch.items.size
    val totalSize = batch.totalBytes
    val scope = rememberCoroutineScope()

    var pendingFolderTarget by remember { mutableStateOf<ShareFolderTarget?>(null) }
    var newFolderName by remember { mutableStateOf("") }
    var newFolderError by remember { mutableStateOf<String?>(null) }
    var isCreatingFolder by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismissKeepPending,
        sheetState = sheetState,
        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("share_receive_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Save to SkyFiles",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        val sizeText = if (totalSize > 0L) " • ${FileUtils.formatBytes(totalSize)}" else ""
                        Text(
                            text = "$count shared item${if (count == 1) "" else "s"}$sizeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                TextButton(
                    onClick = onCancelShare,
                    modifier = Modifier.testTag("share_receive_cancel_btn")
                ) {
                    Text("Cancel")
                }
            }

            // Shared items preview pill
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSpecularBorder(RoundedCornerShape(14.dp))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    batch.items.take(3).forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (item.sizeBytes > 0L) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = FileUtils.formatBytes(item.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (batch.items.size > 3) {
                        Text(
                            text = "+${batch.items.size - 3} more file(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .testTag("share_destinations_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (localVolumes.isNotEmpty() || networkConnections.isNotEmpty() || cloudSafVolumes.isNotEmpty()) {
                    item(key = "header_storages") {
                        Text(
                            text = "STORAGES",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                        )
                    }

                    items(localVolumes, key = { "vol_${it.id}" }) { vol ->
                        ShareTargetRow(
                            title = vol.title,
                            subtitle = if (vol.freeBytes > 0L) "${FileUtils.formatBytes(vol.freeBytes)} free" else vol.subtitle,
                            icon = if (vol.isRemovable) Icons.Rounded.SdStorage else Icons.Rounded.PhoneAndroid,
                            canQuickSave = true,
                            testTagPrefix = "share_vol_${vol.id}",
                            onQuickSave = {
                                onQuickSaveTo(vol.title, vol.path, vol.sourceType, null)
                            },
                            onNewFolder = {
                                pendingFolderTarget = ShareFolderTarget(vol.title, vol.path, vol.sourceType, null)
                                newFolderName = ""
                                newFolderError = null
                            },
                            onBrowse = {
                                onBrowseDestination(vol.title, vol.path, vol.sourceType, null)
                            }
                        )
                    }

                    items(networkConnections, key = { "net_${it.id}" }) { conn ->
                        val src = when (conn.protocol) {
                            NetworkProtocol.SMB -> StorageSourceType.SMB
                            NetworkProtocol.WEBDAV -> StorageSourceType.WEBDAV
                            NetworkProtocol.FTP -> StorageSourceType.FTP
                            NetworkProtocol.SFTP -> StorageSourceType.SFTP
                            NetworkProtocol.CLOUD_WEBDAV -> StorageSourceType.CLOUD_WEBDAV
                        }
                        val hasConcretePath = conn.protocol != NetworkProtocol.SMB || conn.shareOrPath.isNotBlank()
                        ShareTargetRow(
                            title = conn.name,
                            subtitle = "${conn.protocol.badge} • ${conn.host}",
                            icon = if (conn.protocol == NetworkProtocol.CLOUD_WEBDAV) Icons.Rounded.CloudQueue else Icons.Rounded.FolderShared,
                            canQuickSave = hasConcretePath,
                            testTagPrefix = "share_net_${conn.id}",
                            onQuickSave = {
                                onQuickSaveTo(conn.name, conn.shareOrPath, src, conn.id)
                            },
                            onNewFolder = {
                                pendingFolderTarget = ShareFolderTarget(conn.name, conn.shareOrPath, src, conn.id)
                                newFolderName = ""
                                newFolderError = null
                            },
                            onBrowse = {
                                onBrowseDestination(conn.name, conn.shareOrPath, src, conn.id)
                            }
                        )
                    }

                    items(cloudSafVolumes, key = { "cloud_${it.id}" }) { cloudVol ->
                        ShareTargetRow(
                            title = cloudVol.title,
                            subtitle = cloudVol.subtitle,
                            icon = Icons.Rounded.CloudQueue,
                            canQuickSave = true,
                            testTagPrefix = "share_cloud_${cloudVol.id}",
                            onQuickSave = {
                                onQuickSaveTo(cloudVol.title, cloudVol.path, cloudVol.sourceType, null)
                            },
                            onNewFolder = {
                                pendingFolderTarget = ShareFolderTarget(cloudVol.title, cloudVol.path, cloudVol.sourceType, null)
                                newFolderName = ""
                                newFolderError = null
                            },
                            onBrowse = {
                                onBrowseDestination(cloudVol.title, cloudVol.path, cloudVol.sourceType, null)
                            }
                        )
                    }
                }

                if (bookmarks.isNotEmpty()) {
                    item(key = "header_favorites") {
                        Text(
                            text = "FAVORITES",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    items(bookmarks, key = { "bm_${it.id}" }) { bm ->
                        ShareTargetRow(
                            title = bm.title,
                            subtitle = bm.subtitle,
                            icon = Icons.Rounded.Star,
                            canQuickSave = true,
                            testTagPrefix = "share_bm_${bm.id}",
                            onQuickSave = {
                                onQuickSaveTo(bm.title, bm.targetPath, bm.sourceType, bm.connectionId)
                            },
                            onNewFolder = {
                                pendingFolderTarget = ShareFolderTarget(bm.title, bm.targetPath, bm.sourceType, bm.connectionId)
                                newFolderName = ""
                                newFolderError = null
                            },
                            onBrowse = {
                                onBrowseDestination(bm.title, bm.targetPath, bm.sourceType, bm.connectionId)
                            }
                        )
                    }
                }
            }
        }
    }

    pendingFolderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!isCreatingFolder) pendingFolderTarget = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CreateNewFolder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "New Folder in ${target.title}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = {
                            newFolderName = it
                            newFolderError = null
                        },
                        label = { Text("Folder name") },
                        singleLine = true,
                        isError = newFolderError != null,
                        supportingText = newFolderError?.let { err ->
                            { Text(err, color = MaterialTheme.colorScheme.error) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("share_new_folder_input")
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = newFolderName.isNotBlank() && !isCreatingFolder,
                        onClick = {
                            val cleanName = newFolderName.trim()
                            isCreatingFolder = true
                            newFolderError = null
                            scope.launch {
                                val res = onCreateNewFolder(
                                    target.sourceType,
                                    target.parentPath,
                                    cleanName,
                                    target.connectionId
                                )
                                isCreatingFolder = false
                                res.onSuccess { createdPath ->
                                    pendingFolderTarget = null
                                    onBrowseDestination(cleanName, createdPath, target.sourceType, target.connectionId)
                                }.onFailure { err ->
                                    newFolderError = err.message ?: "Could not create folder"
                                }
                            }
                        },
                        modifier = Modifier.testTag("share_new_folder_browse_btn")
                    ) {
                        Text("Create & Open")
                    }
                    Button(
                        enabled = newFolderName.isNotBlank() && !isCreatingFolder,
                        onClick = {
                            val cleanName = newFolderName.trim()
                            isCreatingFolder = true
                            newFolderError = null
                            scope.launch {
                                val res = onCreateNewFolder(
                                    target.sourceType,
                                    target.parentPath,
                                    cleanName,
                                    target.connectionId
                                )
                                isCreatingFolder = false
                                res.onSuccess { createdPath ->
                                    pendingFolderTarget = null
                                    onQuickSaveTo(cleanName, createdPath, target.sourceType, target.connectionId)
                                }.onFailure { err ->
                                    newFolderError = err.message ?: "Could not create folder"
                                }
                            }
                        },
                        modifier = Modifier.testTag("share_new_folder_save_btn")
                    ) {
                        Text(if (isCreatingFolder) "Creating..." else "Create & Save")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isCreatingFolder,
                    onClick = { pendingFolderTarget = null }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ShareTargetRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    canQuickSave: Boolean,
    testTagPrefix: String,
    onQuickSave: () -> Unit,
    onNewFolder: () -> Unit,
    onBrowse: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .glassSpecularBorder(shape)
            .clickable(onClick = if (canQuickSave) onQuickSave else onBrowse)
            .testTag(testTagPrefix)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (canQuickSave) {
                IconButton(
                    onClick = onNewFolder,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("${testTagPrefix}_new_folder")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = "New folder in $title",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            FilledTonalButton(
                onClick = onBrowse,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag("${testTagPrefix}_browse")
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Browse", style = MaterialTheme.typography.labelMedium)
            }

            if (canQuickSave) {
                FilledTonalButton(
                    onClick = onQuickSave,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("${testTagPrefix}_save")
                ) {
                    Text("Save", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
