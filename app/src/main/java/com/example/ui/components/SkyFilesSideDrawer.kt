package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.FileUtils
import com.example.model.AppSettings
import com.example.model.BookmarkShortcut
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.example.model.StorageSourceType

@Composable
fun SkyFilesSideDrawer(
    settings: AppSettings,
    localVolumes: List<LocalStorageVolume>,
    cloudSafVolumes: List<LocalStorageVolume>,
    networkConnections: List<NetworkConnection>,
    bookmarks: List<BookmarkShortcut>,
    isHomeActive: Boolean,
    activeSourceType: StorageSourceType?,
    activePath: String?,
    activeConnectionId: Long?,
    trashCount: Int = 0,
    isTrashActive: Boolean = false,
    canSwitchPanel: Boolean = false,
    isSettingsActive: Boolean,
    onGoHome: () -> Unit,
    onSwitchPanel: () -> Unit = {},
    onOpenLocalVolume: (LocalStorageVolume) -> Unit,
    onOpenNetworkConnection: (NetworkConnection) -> Unit,
    onOpenBookmark: (BookmarkShortcut) -> Unit,
    onOpenTrash: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onUnlockVault: () -> Unit,
    onShowHint: (String) -> Unit
) {
    var logoTapCount by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }

    val primaryVolume = localVolumes.firstOrNull()

    ModalDrawerSheet(
        drawerContainerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .width(310.dp)
            .fillMaxHeight()
            .testTag("skyfiles_sidebar_drawer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Single-circle SkyFiles Logo Header — Tap 7 times to unlock Hidden Vault
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SkyFilesAppLogo(
                    iconColor = settings.appIconColor,
                    size = 54.dp,
                    modifier = Modifier
                        .clickable {
                            val now = System.currentTimeMillis()
                            if (now - lastTapMs > 2500L) {
                                logoTapCount = 1
                            } else {
                                logoTapCount += 1
                            }
                            lastTapMs = now
                            when {
                                logoTapCount >= 7 -> {
                                    logoTapCount = 0
                                    onUnlockVault()
                                }
                                logoTapCount in 5..6 -> {
                                    val remaining = 7 - logoTapCount
                                    onShowHint("$remaining more tap${if (remaining == 1) "" else "s"} to open Vault")
                                }
                            }
                        }
                        .testTag("sidebar_skyfiles_logo")
                )

                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.app_version_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Overview Card
            if (primaryVolume != null && primaryVolume.totalBytes > 0L) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSpecularBorder(MaterialTheme.shapes.medium)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Internal Storage", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = "${FileUtils.formatBytes(primaryVolume.freeBytes)} free",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { primaryVolume.usageFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            strokeCap = StrokeCap.Round
                        )
                    }
                }
            }



            HorizontalDivider()

            // Internal & Local Storage quick access
            DrawerSectionLabel(
                icon = Icons.Rounded.Storage,
                label = "Storage Devices"
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                localVolumes.forEach { vol ->
                    val selected = activeSourceType == vol.sourceType && activePath == vol.path
                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = vol.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        badge = if (vol.freeBytes > 0L) {
                            {
                                Text(
                                    text = FileUtils.formatBytes(vol.freeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else null,
                        icon = {
                            Icon(
                                imageVector = if (vol.isRemovable) Icons.Rounded.SdStorage else Icons.Rounded.PhoneAndroid,
                                contentDescription = null
                            )
                        },
                        selected = selected,
                        onClick = { onOpenLocalVolume(vol) },
                        modifier = Modifier.testTag("sidebar_local_${vol.id}")
                    )
                }
            }

            HorizontalDivider()

            // Network & Cloud Locations quick access
            DrawerSectionLabel(
                icon = Icons.Rounded.FolderShared,
                label = "Network Locations"
            )
            if (networkConnections.isEmpty() && cloudSafVolumes.isEmpty()) {
                Text(
                    text = "No saved servers yet. Add one from the Network tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    networkConnections.forEach { conn ->
                        val selected = activeConnectionId != null && activeConnectionId == conn.id
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    text = conn.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            badge = {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = conn.protocol.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (conn.protocol == NetworkProtocol.CLOUD_WEBDAV) {
                                        Icons.Rounded.CloudQueue
                                    } else {
                                        Icons.Rounded.FolderShared
                                    },
                                    contentDescription = null
                                )
                            },
                            selected = selected,
                            onClick = { onOpenNetworkConnection(conn) },
                            modifier = Modifier.testTag("sidebar_network_${conn.id}")
                        )
                    }
                    cloudSafVolumes.forEach { cloudVol ->
                        val selected = activeSourceType == cloudVol.sourceType && activePath == cloudVol.path
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    text = cloudVol.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = { Icon(Icons.Rounded.CloudQueue, contentDescription = null) },
                            selected = selected,
                            onClick = { onOpenLocalVolume(cloudVol) },
                            modifier = Modifier.testTag("sidebar_cloud_${cloudVol.id}")
                        )
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                HorizontalDivider()
                DrawerSectionLabel(
                    icon = Icons.Rounded.Star,
                    label = "Pinned Bookmarks"
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    bookmarks.forEach { shortcut ->
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    text = shortcut.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            icon = { SkyFolderIcon(size = 22.dp) },
                            selected = activePath == shortcut.targetPath && activeSourceType == shortcut.sourceType,
                            onClick = { onOpenBookmark(shortcut) },
                            modifier = Modifier.testTag("sidebar_bookmark_${shortcut.id}")
                        )
                    }
                }
            }

            HorizontalDivider()

            NavigationDrawerItem(
                label = { Text(stringResource(R.string.trash_title)) },
                icon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                badge = if (trashCount > 0) {
                    {
                        Text(
                            text = trashCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else null,
                selected = isTrashActive,
                onClick = onOpenTrash,
                modifier = Modifier.testTag("sidebar_trash_item")
            )

            NavigationDrawerItem(
                label = { Text(stringResource(R.string.action_settings)) },
                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                selected = isSettingsActive,
                onClick = onOpenSettings,
                modifier = Modifier.testTag("sidebar_settings_item")
            )

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun DrawerSectionLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String
) {
    Row(
        modifier = Modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
