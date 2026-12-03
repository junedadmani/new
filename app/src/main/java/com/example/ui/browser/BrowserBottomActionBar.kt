package com.example.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.IncomingShareBatch
import com.example.model.ClipboardBatch
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

@Composable
internal fun BrowserBottomActionBar(
    isSelectionMode: Boolean,
    isTransferring: Boolean = false,
    clipboard: ClipboardBatch?,
    pendingShare: IncomingShareBatch? = null,
    canShareSelected: Boolean = false,
    canRenameSingle: Boolean,
    canHideInVault: Boolean,
    canPinSingleFolder: Boolean,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onShare: () -> Unit = {},
    onCancelClipboard: () -> Unit,
    onSavePendingShare: () -> Unit = {},
    onNewFolderPendingShare: () -> Unit = {},
    onCancelPendingShare: () -> Unit = {},
    onDelete: () -> Unit,
    onCompress: () -> Unit = {},
    onRenameSingle: () -> Unit,
    onDetailsSingle: () -> Unit,
    onPinSingleFolder: () -> Unit,
    onHideInVault: () -> Unit
) {
    val barShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Surface(
        shape = barShape,
        color = glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .glassSpecularBorder(barShape)
            .testTag("browser_bottom_action_bar")
    ) {
        if (isSelectionMode) {
            var moreMenuOpen by remember { mutableStateOf(false) }
            val canPasteNow = clipboard != null && !isTransferring
            val hasMoreOptions = canPasteNow || canRenameSingle || canPinSingleFolder || canHideInVault || true

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomBarActionItem(
                    icon = Icons.Rounded.ContentCut,
                    label = "Cut",
                    onClick = onCut,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bottom_action_cut")
                )
                BottomBarActionItem(
                    icon = Icons.Rounded.ContentCopy,
                    label = "Copy",
                    onClick = onCopy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bottom_action_copy")
                )
                BottomBarActionItem(
                    icon = Icons.Rounded.Share,
                    label = "Share",
                    enabled = canShareSelected && !isTransferring,
                    tint = if (canShareSelected && !isTransferring) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bottom_action_share")
                )
                BottomBarActionItem(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDelete,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bottom_action_delete")
                )
                if (hasMoreOptions) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        BottomBarActionItem(
                            icon = Icons.Rounded.MoreVert,
                            label = "More",
                            onClick = { moreMenuOpen = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bottom_action_more")
                        )
                        if (moreMenuOpen) {
                            MoreActionsBottomSheet(
                                canPasteNow = canPasteNow,
                                canRenameSingle = canRenameSingle,
                                canPinSingleFolder = canPinSingleFolder,
                                canHideInVault = canHideInVault,
                                hasSelectedItems = true,
                                otherPaneTitle = otherPaneTitle,
                                onCopyToOtherPane = onCopyToOtherPane,
                                onMoveToOtherPane = onMoveToOtherPane,
                                onPaste = onPaste,
                                onCompress = onCompress,
                                onRenameSingle = onRenameSingle,
                                onDetails = onDetailsSingle,
                                onPinSingleFolder = onPinSingleFolder,
                                onHideInVault = onHideInVault,
                                onDismiss = { moreMenuOpen = false }
                            )
                        }
                    }
                }
            }
        } else if (clipboard != null && !isTransferring) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (clipboard.isCut) Icons.Rounded.ContentCut else Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val count = clipboard.entries.size
                    Text(
                        text = "$count item${if (count == 1) "" else "s"} ready to ${if (clipboard.isCut) "move" else "copy"}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Open target folder and tap Paste",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TextButton(
                    onClick = onCancelClipboard,
                    modifier = Modifier.testTag("bottom_clipboard_cancel")
                ) {
                    Text("Cancel")
                }

                Button(
                    onClick = onPaste,
                    modifier = Modifier.testTag("bottom_clipboard_paste")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Paste")
                }
            }
        } else if (pendingShare != null && !isTransferring) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        val count = pendingShare.items.size
                        Text(
                            text = "$count shared file${if (count == 1) "" else "s"} ready",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Open target folder and tap Save Here",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TextButton(
                        onClick = onCancelPendingShare,
                        modifier = Modifier.testTag("bottom_share_cancel")
                    ) {
                        Text("Cancel")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = onNewFolderPendingShare,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("bottom_share_new_folder")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("New Folder")
                    }

                    Button(
                        onClick = onSavePendingShare,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("bottom_share_save_here")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Save Here")
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBarActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val itemShape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
            .clip(itemShape)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
