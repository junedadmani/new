package com.example.ui.browser

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.data.ExternalAppLauncher
import com.example.data.FileUtils
import com.example.data.InstalledAppTarget
import com.example.model.FileEntry
import com.example.model.StorageSourceType
import com.example.ui.components.FileEntryLeadingVisual
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenWithMediaPdfPopup(
    entry: FileEntry,
    installedApps: List<InstalledAppTarget>,
    isPreparingFile: Boolean,
    errorMessage: String? = null,
    onOpenWithApp: (InstalledAppTarget?) -> Unit,
    onPlayInAppPlayer: () -> Unit = {},
    onSetAsDefault: (String) -> Unit = {},
    onShare: () -> Unit,
    onShowDetails: () -> Unit,
    onCancelPrepare: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var setAsDefault by rememberSaveable { mutableStateOf(false) }
    val isVideo = FileUtils.isVideoFile(entry.name, entry.mimeType)
    val isAudio = FileUtils.isAudioFile(entry.name, entry.mimeType)
    val isPdf = FileUtils.isPdfFile(entry.name, entry.mimeType)
    val isApk = FileUtils.isAppInstallerFile(entry.name, entry.mimeType)
    val isMedia = isVideo || isAudio || entry.isImage

    val categoryTitle = when {
        isApk -> "Install App Package"
        isVideo -> "Play Video With"
        isAudio -> "Play Audio With"
        isPdf -> "Open PDF With"
        entry.isImage -> "Open Image With"
        else -> "Open File With"
    }
    val actionVerb = when {
        isApk -> "Install APK"
        isVideo || isAudio -> "Choose Player App"
        isPdf -> "Choose PDF Viewer"
        else -> "Choose Installed App"
    }
    val isRemote = entry.sourceType != StorageSourceType.LOCAL_PATH &&
        entry.sourceType != StorageSourceType.SAF_TREE &&
        entry.sourceType != StorageSourceType.CLOUD_SAF

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("open_with_media_pdf_popup"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // File Header Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSpecularBorder(RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    FileEntryLeadingVisual(entry = entry, size = 54.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = categoryTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val mime = ExternalAppLauncher.effectiveMimeType(entry)
                        Text(
                            text = "${FileUtils.formatBytes(entry.sizeBytes)} • ${FileUtils.fileExtensionLabel(entry.name)} ($mime)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (isPreparingFile) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isRemote) "Preparing file from server..." else "Preparing file...",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onCancelPrepare,
                                modifier = Modifier.testTag("cancel_prepare_file_btn")
                            ) {
                                Text("Cancel")
                            }
                        }
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Installed Apps Discovery Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (installedApps.isNotEmpty()) {
                        "INSTALLED APPS ON YOUR PHONE (${installedApps.size})"
                    } else {
                        "OPEN WITH SYSTEM APP"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                if (installedApps.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("installed_apps_row")
                    ) {
                        items(installedApps, key = { "${it.packageName}/${it.activityName}" }) { app ->
                            InstalledAppTile(
                                app = app,
                                enabled = !isPreparingFile,
                                onClick = {
                                    if (setAsDefault) {
                                        onSetAsDefault(app.packageName)
                                    }
                                    onOpenWithApp(app)
                                }
                            )
                        }
                    }
                } else {
                    Text(
                        text = if (isRemote) {
                            "Tap below to download and pick any installed player or viewer on your phone."
                        } else {
                            "Tap below to open with any compatible player or viewer installed on your phone."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isVideo || isAudio || isPdf) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isPreparingFile) { setAsDefault = !setAsDefault }
                        .testTag("set_as_default_app_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Switch(
                            checked = setAsDefault,
                            onCheckedChange = { setAsDefault = it },
                            enabled = !isPreparingFile,
                            modifier = Modifier.testTag("set_as_default_switch")
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isPdf) "Always open PDFs with selected app" else "Always play videos with selected app",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Set as default (clear anytime in Settings)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isVideo || isAudio) {
                Button(
                    onClick = {
                        if (setAsDefault) {
                            onSetAsDefault("internal_player")
                        }
                        onPlayInAppPlayer()
                    },
                    enabled = !isPreparingFile,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("play_in_skyfiles_player_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isVideo) "Play Video in SkyFiles Player" else "Play Audio in SkyFiles Player",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Primary Action: Always allow System Chooser (works across all Android versions & apps)
            Button(
                onClick = { onOpenWithApp(null) },
                enabled = !isPreparingFile,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("open_with_system_chooser_btn")
            ) {
                Icon(
                    imageVector = when {
                        isApk -> Icons.Rounded.InstallMobile
                        isMedia -> Icons.Rounded.PlayArrow
                        isPdf -> Icons.AutoMirrored.Rounded.OpenInNew
                        else -> Icons.Rounded.Apps
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (installedApps.isNotEmpty()) "More Installed Apps..." else actionVerb,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            // Secondary Actions Row: Share & Details
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onShare,
                    enabled = !isPreparingFile,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("popup_share_file_btn")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }

                OutlinedButton(
                    onClick = onShowDetails,
                    enabled = !isPreparingFile,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("popup_details_file_btn")
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Details")
                }
            }
        }
    }
}

@Composable
private fun InstalledAppTile(
    app: InstalledAppTarget,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val bitmap = remember(app.packageName, app.activityName) {
        drawableToImageBitmap(app.icon)
    }
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .width(92.dp)
            .clip(shape)
            .glassSpecularBorder(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("installed_app_${app.packageName}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = app.label,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Text(
                text = app.label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.height(34.dp)
            )
        }
    }
}

private fun drawableToImageBitmap(drawable: Drawable?) = runCatching {
    drawable?.toBitmap(width = 128, height = 128)?.asImageBitmap()
}.getOrNull()
