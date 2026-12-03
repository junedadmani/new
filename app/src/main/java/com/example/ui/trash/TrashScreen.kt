package com.example.ui.trash

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FileUtils
import com.example.data.SkyFilesRepository
import com.example.model.StorageSourceType
import com.example.model.TrashItem
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.SkyFolderIcon
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    repository: SkyFilesRepository,
    onOpenMenu: () -> Unit,
    onBack: () -> Unit
) {
    val trashItems by repository.trashItemsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var busyItemId by remember { mutableStateOf<Long?>(null) }
    var isEmptying by remember { mutableStateOf(false) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var confirmDeleteItem by remember { mutableStateOf<TrashItem?>(null) }

    BackHandler { onBack() }

    val totalBytes = remember(trashItems) { trashItems.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    LiquidGlassBackdrop {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("trash_screen"),
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onOpenMenu,
                            modifier = Modifier.testTag("trash_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.cd_open_menu)
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.trash_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = if (trashItems.isEmpty()) {
                                    "Empty"
                                } else {
                                    "${trashItems.size} item(s) • ${FileUtils.formatBytes(totalBytes)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    actions = {
                        if (trashItems.isNotEmpty()) {
                            TextButton(
                                onClick = { confirmEmptyTrash = true },
                                enabled = !isEmptying && busyItemId == null,
                                modifier = Modifier.testTag("empty_trash_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.trash_action_empty),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            if (trashItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(76.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.trash_empty_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.trash_empty_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag("trash_items_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(trashItems, key = { it.id }) { item ->
                        val isItemBusy = busyItemId == item.id || isEmptying
                        TrashItemCard(
                            item = item,
                            isBusy = isItemBusy,
                            onRestore = {
                                scope.launch {
                                    busyItemId = item.id
                                    repository.restoreTrashItem(item.id)
                                        .onSuccess {
                                            snackbarHostState.showSnackbar("Restored '${item.name}'")
                                        }
                                        .onFailure {
                                            snackbarHostState.showSnackbar(it.message ?: "Restore failed")
                                        }
                                    busyItemId = null
                                }
                            },
                            onDeleteForever = { confirmDeleteItem = item }
                        )
                    }
                }
            }
        }
    }

    if (confirmEmptyTrash) {
        AlertDialog(
            onDismissRequest = { confirmEmptyTrash = false },
            title = { Text("Empty Trash?") },
            text = { Text("Permanently delete all ${trashItems.size} item(s) in Trash? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmEmptyTrash = false
                        scope.launch {
                            isEmptying = true
                            repository.emptyTrash()
                                .onSuccess { snackbarHostState.showSnackbar("Trash emptied") }
                                .onFailure { snackbarHostState.showSnackbar(it.message ?: "Failed to empty Trash") }
                            isEmptying = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.trash_action_empty)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmptyTrash = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    confirmDeleteItem?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItem = null },
            title = { Text("Delete Forever?") },
            text = { Text("Permanently delete \"${target.name}\"? This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteItem = null
                        scope.launch {
                            busyItemId = target.id
                            repository.permanentlyDeleteTrashItem(target.id)
                                .onSuccess { snackbarHostState.showSnackbar("Deleted '${target.name}' permanently") }
                                .onFailure { snackbarHostState.showSnackbar(it.message ?: "Delete failed") }
                            busyItemId = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.trash_action_delete_forever)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteItem = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun TrashItemCard(
    item: TrashItem,
    isBusy: Boolean,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trash_item_card_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (item.isDirectory) {
                    SkyFolderIcon(size = 38.dp)
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.InsertDriveFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${sourceLabel(item.sourceType)} • ${FileUtils.formatBytes(item.sizeBytes)} • Deleted ${FileUtils.formatDate(item.deletedAtMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.originalPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDeleteForever,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("delete_trash_forever_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onRestore,
                    enabled = !isBusy,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("restore_trash_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestoreFromTrash,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.trash_action_restore))
                }
            }
        }
    }
}

private fun sourceLabel(sourceType: StorageSourceType): String = when (sourceType) {
    StorageSourceType.LOCAL_PATH -> "Internal"
    StorageSourceType.SAF_TREE -> "Mounted"
    StorageSourceType.CLOUD_SAF -> "Cloud SAF"
    StorageSourceType.SMB -> "SMB"
    StorageSourceType.WEBDAV -> "WebDAV"
    StorageSourceType.CLOUD_WEBDAV -> "Cloud WebDAV"
    StorageSourceType.FTP -> "FTP"
    StorageSourceType.SFTP -> "SFTP"
}
