package com.example.ui.vault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FileUtils
import com.example.data.SkyFilesRepository
import com.example.model.StorageSourceType
import com.example.model.VaultFolder
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.SkyFilesAppLogo
import com.example.ui.components.SkyFolderIcon
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor
import com.example.ui.theme.LocalSkyFilesSettings
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    repository: SkyFilesRepository,
    onOpenMenu: () -> Unit = {},
    onOpenVaultFolder: (title: String, path: String, sourceType: StorageSourceType, connectionId: Long?) -> Unit,
    onBack: () -> Unit
) {
    val vaultedFolders by repository.vaultFoldersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler { onBack() }

    LiquidGlassBackdrop {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("hidden_vault_screen"),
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
                            modifier = Modifier.testTag("vault_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.cd_open_menu)
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text("Hidden Vault", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = "${vaultedFolders.size} hidden folder(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            if (vaultedFolders.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SkyFilesAppLogo(
                            iconColor = LocalSkyFilesSettings.current.appIconColor,
                            size = 76.dp
                        )
                        Text(
                            text = "Your Vault is empty",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Open any folder's three-dot menu while browsing and choose \"Hide in Vault\" to conceal it here.",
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
                        .testTag("vault_folders_list"),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(vaultedFolders, key = { it.id }) { folder ->
                        VaultFolderCard(
                            folder = folder,
                            onOpen = {
                                onOpenVaultFolder(
                                    folder.title,
                                    folder.targetPath,
                                    folder.sourceType,
                                    folder.connectionId
                                )
                            },
                            onUnhide = {
                                scope.launch {
                                    repository.unhideVaultFolder(folder.id)
                                    snackbarHostState.showSnackbar("Restored '${folder.title}' from Vault")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultFolderCard(
    folder: VaultFolder,
    onOpen: () -> Unit,
    onUnhide: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen)
            .testTag("vault_folder_card_${folder.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkyFolderIcon(size = 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Hidden ${FileUtils.formatDate(folder.hiddenAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onUnhide,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("unhide_vault_${folder.id}")
            ) {
                Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Unhide")
            }
        }
    }
}
