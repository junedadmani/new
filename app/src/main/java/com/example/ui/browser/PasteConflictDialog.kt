package com.example.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FileUtils
import com.example.model.ConflictResolution
import com.example.model.PasteConflictPrompt
import com.example.ui.components.glassSpecularBorder

@Composable
fun PasteConflictDialog(
    conflict: PasteConflictPrompt,
    onResolve: (ConflictResolution, applyToAll: Boolean) -> Unit,
    onCancelTransfer: () -> Unit
) {
    var applyToAll by remember(conflict.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancelTransfer,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = if (conflict.isDirectory) "Folder Already Exists" else "File Already Exists",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("paste_conflict_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (conflict.isSameFile) {
                        "\"${conflict.sourceName}\" is already in this folder. Choose Keep Both to create a duplicate copy or Skip."
                    } else {
                        "\"${conflict.sourceName}\" already exists in this destination."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSpecularBorder(RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConflictMetadataRow(
                            label = if (conflict.isDirectory) "Source folder" else "New file",
                            sizeBytes = if (conflict.isDirectory) null else conflict.sourceSizeBytes,
                            modifiedMs = conflict.sourceLastModifiedMs,
                            isDirectory = conflict.isDirectory
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        ConflictMetadataRow(
                            label = if (conflict.isDirectory) "Existing folder" else "Existing file",
                            sizeBytes = conflict.existingSizeBytes,
                            modifiedMs = conflict.existingLastModifiedMs ?: 0L,
                            isDirectory = conflict.isDirectory
                        )
                    }
                }

                if (conflict.remainingItems > 0 || conflict.isDirectory) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { applyToAll = !applyToAll }
                            .padding(vertical = 4.dp)
                            .testTag("conflict_apply_all_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = applyToAll,
                            onCheckedChange = { applyToAll = it }
                        )
                        Text(
                            text = "Apply choice to all remaining conflicts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!conflict.isSameFile) {
                        Button(
                            onClick = { onResolve(ConflictResolution.REPLACE, applyToAll) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("conflict_replace_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(if (conflict.isDirectory) "Merge Folders" else "Replace Existing")
                        }
                    }

                    FilledTonalButton(
                        onClick = { onResolve(ConflictResolution.KEEP_BOTH, applyToAll) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("conflict_keep_both_btn")
                    ) {
                        Icon(
                            imageVector = if (conflict.isDirectory) Icons.Rounded.FolderCopy else Icons.Rounded.FileCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Keep Both (Rename)")
                    }

                    OutlinedButton(
                        onClick = { onResolve(ConflictResolution.SKIP, applyToAll) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("conflict_skip_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Skip")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancelTransfer,
                modifier = Modifier.testTag("conflict_cancel_btn")
            ) {
                Text("Cancel Paste")
            }
        }
    )
}

@Composable
private fun ConflictMetadataRow(
    label: String,
    sizeBytes: Long?,
    modifiedMs: Long,
    isDirectory: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary
        )
        val details = buildString {
            if (!isDirectory && sizeBytes != null) {
                append(FileUtils.formatBytes(sizeBytes))
                if (modifiedMs > 0L) append(" • ")
            }
            if (modifiedMs > 0L) {
                append(FileUtils.formatDate(modifiedMs))
            } else if (isDirectory) {
                append("Folder")
            }
        }
        Text(
            text = details.ifEmpty { "Unknown details" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
