package com.example.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ArchiveEngine
import com.example.data.FileUtils
import com.example.model.FileEntry
import com.example.ui.components.FileEntryLeadingVisual
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileActionsBottomSheet(
    entry: FileEntry,
    isVaultMode: Boolean,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    onOpenWith: () -> Unit,
    onOpenArchive: () -> Unit = {},
    onExtractHere: () -> Unit = {},
    onCompress: () -> Unit = {},
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    onBookmark: () -> Unit,
    onHideInVault: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val isApk = FileUtils.isAppInstallerFile(entry.name, entry.mimeType)
    val isSupportedArchive = !entry.isDirectory && ArchiveEngine.isSupportedArchive(entry.name)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .testTag("file_actions_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSpecularBorder(RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    FileEntryLeadingVisual(entry = entry, size = 48.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subText = if (entry.isDirectory) {
                            "${entry.childCount?.let { "$it items • " } ?: ""}${FileUtils.formatDate(entry.lastModifiedMs)}"
                        } else {
                            "${FileUtils.formatBytes(entry.sizeBytes)} • ${FileUtils.formatDate(entry.lastModifiedMs)}"
                        }
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

            if (isSupportedArchive) {
                ActionRow(
                    icon = Icons.Rounded.FolderZip,
                    label = "Browse Archive",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onDismiss()
                        onOpenArchive()
                    },
                    testTag = "action_sheet_browse_archive"
                )
                ActionRow(
                    icon = Icons.Rounded.Unarchive,
                    label = "Extract Here",
                    onClick = {
                        onDismiss()
                        onExtractHere()
                    },
                    testTag = "action_sheet_extract_here"
                )
            }

            if (!entry.isDirectory) {
                ActionRow(
                    icon = if (isApk) Icons.Rounded.InstallMobile else Icons.AutoMirrored.Rounded.OpenInNew,
                    label = if (isApk) "Install Application" else "Open With App",
                    onClick = {
                        onDismiss()
                        onOpenWith()
                    },
                    testTag = "action_sheet_open_with"
                )
            }

            if (entry.isDirectory && !isVaultMode) {
                ActionRow(
                    icon = Icons.Rounded.Star,
                    label = "Pin to Shortcuts",
                    onClick = {
                        onDismiss()
                        onBookmark()
                    },
                    testTag = "action_sheet_bookmark"
                )
                ActionRow(
                    icon = Icons.Rounded.VisibilityOff,
                    label = "Hide in Vault",
                    onClick = {
                        onDismiss()
                        onHideInVault()
                    },
                    testTag = "action_sheet_vault"
                )
            }

            if (!isVaultMode && otherPaneTitle != null && onCopyToOtherPane != null && onMoveToOtherPane != null) {
                ActionRow(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy to $otherPaneTitle",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onDismiss()
                        onCopyToOtherPane()
                    },
                    testTag = "action_sheet_copy_other"
                )
                ActionRow(
                    icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                    label = "Move to $otherPaneTitle",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onDismiss()
                        onMoveToOtherPane()
                    },
                    testTag = "action_sheet_move_other"
                )
            }

            ActionRow(
                icon = Icons.Rounded.ContentCopy,
                label = "Copy",
                onClick = {
                    onDismiss()
                    onCopy()
                },
                testTag = "action_sheet_copy"
            )

            ActionRow(
                icon = Icons.Rounded.ContentCut,
                label = "Move",
                onClick = {
                    onDismiss()
                    onMove()
                },
                testTag = "action_sheet_move"
            )

            if (!entry.isDirectory) {
                ActionRow(
                    icon = Icons.Rounded.Share,
                    label = "Share",
                    onClick = {
                        onDismiss()
                        onShare()
                    },
                    testTag = "action_sheet_share"
                )
            }

            ActionRow(
                icon = Icons.Rounded.Archive,
                label = "Compress (ZIP / 7Z)",
                onClick = {
                    onDismiss()
                    onCompress()
                },
                testTag = "action_sheet_compress"
            )

            ActionRow(
                icon = Icons.Rounded.DriveFileRenameOutline,
                label = "Rename",
                onClick = {
                    onDismiss()
                    onRename()
                },
                testTag = "action_sheet_rename"
            )

            ActionRow(
                icon = Icons.Rounded.Info,
                label = "Details & Properties",
                onClick = {
                    onDismiss()
                    onDetails()
                },
                testTag = "action_sheet_details"
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

            ActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = if (entry.sourceType.isRemoteNetwork) "Delete Permanently" else "Move to Trash",
                tint = MaterialTheme.colorScheme.error,
                onClick = {
                    onDismiss()
                    onDelete()
                },
                testTag = "action_sheet_delete"
            )
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
    testTag: String
) {
    val rowShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = tint
        )
    }
}
