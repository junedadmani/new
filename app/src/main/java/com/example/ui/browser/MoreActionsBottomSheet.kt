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
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.ui.unit.dp
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoreActionsBottomSheet(
    canPasteNow: Boolean,
    canRenameSingle: Boolean,
    canPinSingleFolder: Boolean,
    canHideInVault: Boolean,
    hasSelectedItems: Boolean,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    onPaste: () -> Unit,
    onCompress: () -> Unit = {},
    onRenameSingle: () -> Unit,
    onDetails: () -> Unit,
    onPinSingleFolder: () -> Unit,
    onHideInVault: () -> Unit,
    onDismiss: () -> Unit
) {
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
                .testTag("more_actions_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "More Actions",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSpecularBorder(RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (canPasteNow) {
                        MoreActionRow(
                            icon = Icons.Rounded.ContentPaste,
                            label = "Paste Here",
                            onClick = {
                                onDismiss()
                                onPaste()
                            },
                            testTag = "more_action_paste"
                        )
                    }
                    if (hasSelectedItems && otherPaneTitle != null && onCopyToOtherPane != null && onMoveToOtherPane != null) {
                        MoreActionRow(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Copy to $otherPaneTitle",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                onDismiss()
                                onCopyToOtherPane()
                            },
                            testTag = "more_action_copy_other"
                        )
                        MoreActionRow(
                            icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                            label = "Move to $otherPaneTitle",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = {
                                onDismiss()
                                onMoveToOtherPane()
                            },
                            testTag = "more_action_move_other"
                        )
                    }
                    if (hasSelectedItems) {
                        MoreActionRow(
                            icon = Icons.Rounded.Archive,
                            label = "Compress (ZIP / 7Z)",
                            onClick = {
                                onDismiss()
                                onCompress()
                            },
                            testTag = "more_action_compress"
                        )
                        MoreActionRow(
                            icon = Icons.Rounded.Info,
                            label = "Details",
                            onClick = {
                                onDismiss()
                                onDetails()
                            },
                            testTag = "more_action_details"
                        )
                    }
                    if (canRenameSingle) {
                        MoreActionRow(
                            icon = Icons.Rounded.DriveFileRenameOutline,
                            label = "Rename",
                            onClick = {
                                onDismiss()
                                onRenameSingle()
                            },
                            testTag = "more_action_rename"
                        )
                    }
                    if (canPinSingleFolder) {
                        MoreActionRow(
                            icon = Icons.Rounded.Star,
                            label = "Pin to Shortcuts",
                            onClick = {
                                onDismiss()
                                onPinSingleFolder()
                            },
                            testTag = "more_action_pin"
                        )
                    }
                    if (canHideInVault) {
                        MoreActionRow(
                            icon = Icons.Rounded.VisibilityOff,
                            label = "Hide in Vault",
                            onClick = {
                                onDismiss()
                                onHideInVault()
                            },
                            testTag = "more_action_vault"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreActionRow(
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
