package com.example.ui.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.FileUtils
import com.example.data.PermissionHelper
import com.example.model.BookmarkShortcut
import com.example.model.DiscoveredHost
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.example.model.StorageSourceType
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.NetworkConnectionDialog
import com.example.ui.components.SkyFolderIcon
import com.example.ui.components.TransferProgressCard
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenMenu: () -> Unit,
    onOpenStorageFullScreen: (
        title: String,
        path: String,
        sourceType: StorageSourceType,
        connectionId: Long?
    ) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCustomization: () -> Unit,
    onOpenDualPanel: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })

    var showConnectionDialog by remember { mutableStateOf(false) }
    var editingConnection by remember { mutableStateOf<NetworkConnection?>(null) }
    var pendingSafIsCloud by remember { mutableStateOf(false) }
    var pendingSafIsBookmark by remember { mutableStateOf(false) }

    var hasFullStorageAccess by remember { mutableStateOf(PermissionHelper.hasFullStorageAccess(context)) }
    var hasNotificationPermission by remember { mutableStateOf(PermissionHelper.hasNotificationPermission(context)) }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
        viewModel.refreshLocalVolumes()
    }

    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
        viewModel.refreshLocalVolumes()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || PermissionHelper.hasNotificationPermission(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
                hasNotificationPermission = PermissionHelper.hasNotificationPermission(context)
                viewModel.refreshLocalVolumes()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.settings.hasPromptedNotifications) {
        if (PermissionHelper.requiresRuntimeNotificationPermission() &&
            !hasNotificationPermission &&
            !state.settings.hasPromptedNotifications
        ) {
            viewModel.markNotificationsPrompted()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.handleSafTreeMounted(
                uri = uri,
                isCloud = pendingSafIsCloud,
                pinAsFavorite = pendingSafIsBookmark
            )
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    LiquidGlassBackdrop {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Top Location Header with Drawer Menu button
                HomeTopBar(
                    currentPage = pagerState.currentPage,
                    onOpenMenu = onOpenMenu,
                    onOpenDualPanel = onOpenDualPanel,
                    onOpenCustomization = onOpenCustomization,
                    onOpenSettings = onOpenSettings
                )

                    AnimatedVisibility(visible = state.transferProgress != null) {
                        state.transferProgress?.let { progress ->
                            TransferProgressCard(
                                progress = progress,
                                onCancel = { viewModel.cancelTransfer() },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .testTag("home_transfer_progress_banner")
                            )
                        }
                    }

                    // =================================================================
                    // SECTION 1 (TOP): SHORTCUTS & FAVORITES ONLY
                    // =================================================================
                    FavoritesSection(
                        bookmarks = state.bookmarks,
                        onBookmarkClick = { shortcut ->
                            onOpenStorageFullScreen(
                                shortcut.title,
                                shortcut.targetPath,
                                shortcut.sourceType,
                                shortcut.connectionId
                            )
                        },
                        onRemoveBookmark = { viewModel.removeBookmark(it.id) },
                        onPinFolderClick = {
                            pendingSafIsCloud = false
                            pendingSafIsBookmark = true
                            safTreeLauncher.launch(null)
                        }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // =================================================================
                    // SECTION 2 (BOTTOM): SLIDING LOCAL STORAGE <-> NETWORK & CLOUD
                    // =================================================================
                    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .glassSpecularBorder(sheetShape),
                        shape = sheetShape,
                        color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                        tonalElevation = if (state.settings.isLiquidGlass) 0.dp else 2.dp,
                        shadowElevation = if (state.settings.isLiquidGlass) 0.dp else 2.dp
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            SlidingTabHeader(
                                selectedPage = pagerState.currentPage,
                                onSelectPage = { page ->
                                    scope.launch { pagerState.animateScrollToPage(page) }
                                }
                            )

                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("home_storage_pager")
                            ) { page ->
                                when (page) {
                                    0 -> LocalStorageTabContent(
                                        volumes = state.localVolumes,
                                        showStorageDetails = state.settings.showStorageDetails,
                                        hasFullStorageAccess = hasFullStorageAccess,
                                        hasNotificationPermission = hasNotificationPermission,
                                        onGrantFullStorageAccess = {
                                            if (PermissionHelper.requiresAllFilesSettingsScreen()) {
                                                allFilesSettingsLauncher.launch(
                                                    PermissionHelper.buildManageAllFilesIntent(context)
                                                )
                                            } else {
                                                legacyStorageLauncher.launch(
                                                    PermissionHelper.legacyStoragePermissions()
                                                )
                                            }
                                        },
                                        onRequestNotifications = {
                                            if (PermissionHelper.requiresRuntimeNotificationPermission()) {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                            } else {
                                                allFilesSettingsLauncher.launch(
                                                    PermissionHelper.buildNotificationSettingsIntent(context)
                                                )
                                            }
                                        },
                                        onVolumeClick = { vol ->
                                            onOpenStorageFullScreen(
                                                vol.title,
                                                vol.path,
                                                vol.sourceType,
                                                null
                                            )
                                        },
                                        onUnmountVolume = { vol ->
                                            vol.mountedId?.let { viewModel.removeMountedVolume(it) }
                                        }
                                    )

                                    1 -> NetworkAndCloudTabContent(
                                        state = state,
                                        onToggleScan = { viewModel.toggleLanScan() },
                                        onAddConnection = {
                                            editingConnection = null
                                            showConnectionDialog = true
                                        },
                                        onConnectDiscoveredHost = { host, chosenProto ->
                                            val preferredProtocol = chosenProto ?: when {
                                                NetworkProtocol.SMB in host.detectedProtocols -> NetworkProtocol.SMB
                                                NetworkProtocol.SFTP in host.detectedProtocols -> NetworkProtocol.SFTP
                                                NetworkProtocol.WEBDAV in host.detectedProtocols -> NetworkProtocol.WEBDAV
                                                else -> NetworkProtocol.FTP
                                            }
                                            val chosenPort = host.protocolPorts[preferredProtocol]
                                                ?: preferredProtocol.defaultPort
                                            editingConnection = NetworkConnection(
                                                name = host.hostName.ifBlank { host.ipAddress },
                                                protocol = preferredProtocol,
                                                host = host.ipAddress,
                                                port = chosenPort,
                                                shareOrPath = if (preferredProtocol == NetworkProtocol.SMB) "" else "/",
                                                useTls = preferredProtocol == NetworkProtocol.WEBDAV && (chosenPort == 443 || chosenPort == 5006)
                                            )
                                            showConnectionDialog = true
                                        },
                                        onOpenConnection = { conn ->
                                            val src = when (conn.protocol) {
                                                NetworkProtocol.SMB -> StorageSourceType.SMB
                                                NetworkProtocol.WEBDAV -> StorageSourceType.WEBDAV
                                                NetworkProtocol.FTP -> StorageSourceType.FTP
                                                NetworkProtocol.SFTP -> StorageSourceType.SFTP
                                                NetworkProtocol.CLOUD_WEBDAV -> StorageSourceType.CLOUD_WEBDAV
                                            }
                                            onOpenStorageFullScreen(
                                                conn.name,
                                                conn.shareOrPath,
                                                src,
                                                conn.id
                                            )
                                        },
                                        onEditConnection = { conn ->
                                            editingConnection = conn
                                            showConnectionDialog = true
                                        },
                                        onDeleteConnection = { conn ->
                                            viewModel.deleteNetworkConnection(conn.id)
                                        },
                                        onOpenCloudSafVolume = { vol ->
                                            onOpenStorageFullScreen(
                                                vol.title,
                                                vol.path,
                                                vol.sourceType,
                                                null
                                            )
                                        },
                                        onUnmountCloudSaf = { vol ->
                                            vol.mountedId?.let { viewModel.removeMountedVolume(it) }
                                        }
                                    )
                                }
                            }
                        }
                    }
            }
        }
    }

    if (showConnectionDialog) {
        NetworkConnectionDialog(
            initial = editingConnection,
            onDismiss = { showConnectionDialog = false },
            onTest = { conn -> viewModel.testNetworkConnection(conn) },
            onSave = { conn, openImmediately ->
                showConnectionDialog = false
                if (openImmediately) {
                    viewModel.saveNetworkConnectionAndGetId(conn) { savedId ->
                        val src = when (conn.protocol) {
                            NetworkProtocol.SMB -> StorageSourceType.SMB
                            NetworkProtocol.WEBDAV -> StorageSourceType.WEBDAV
                            NetworkProtocol.FTP -> StorageSourceType.FTP
                            NetworkProtocol.SFTP -> StorageSourceType.SFTP
                            NetworkProtocol.CLOUD_WEBDAV -> StorageSourceType.CLOUD_WEBDAV
                        }
                        onOpenStorageFullScreen(conn.name, conn.shareOrPath, src, savedId)
                    }
                } else {
                    viewModel.saveNetworkConnection(conn)
                }
            },
            onConnectAndroidCloudPicker = {
                pendingSafIsCloud = true
                pendingSafIsBookmark = false
                safTreeLauncher.launch(null)
            }
        )
    }
}

@Composable
private fun HomeTopBar(
    currentPage: Int,
    onOpenMenu: () -> Unit,
    onOpenDualPanel: () -> Unit,
    onOpenCustomization: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val locationTitle = if (currentPage == 0) {
        stringResource(R.string.tab_local_storage)
    } else {
        stringResource(R.string.tab_network)
    }
    val locationIcon = if (currentPage == 0) {
        Icons.Rounded.PhoneAndroid
    } else {
        Icons.Rounded.Cloud
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            FilledTonalIconButton(
                onClick = onOpenMenu,
                modifier = Modifier
                    .size(46.dp)
                    .testTag("home_menu_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Open side menu"
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = locationIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = locationTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "All Storage Devices",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalIconButton(
                onClick = onOpenDualPanel,
                modifier = Modifier
                    .size(46.dp)
                    .testTag("home_dual_panel_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ViewWeek,
                    contentDescription = "Open dual panel"
                )
            }
            FilledTonalIconButton(
                onClick = onOpenCustomization,
                modifier = Modifier
                    .size(46.dp)
                    .testTag("home_customize_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = stringResource(R.string.cd_customize)
                )
            }
            FilledTonalIconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(46.dp)
                    .testTag("home_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.cd_settings)
                )
            }
        }
    }
}

@Composable
private fun FavoritesSection(
    bookmarks: List<BookmarkShortcut>,
    onBookmarkClick: (BookmarkShortcut) -> Unit,
    onRemoveBookmark: (BookmarkShortcut) -> Unit,
    onPinFolderClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_favorites_section")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.section_favorites),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            AssistChip(
                onClick = onPinFolderClick,
                label = { Text(stringResource(R.string.action_pin_favorite)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.testTag("pin_favorite_button")
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (bookmarks.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onPinFolderClick)
                    .testTag("empty_favorites_card"),
                color = glassSurfaceColor(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSpecularBorder(MaterialTheme.shapes.medium)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SkyFolderIcon(size = 38.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.empty_favorites_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.empty_favorites_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.testTag("favorites_lazy_row")
            ) {
                items(bookmarks, key = { it.id }) { shortcut ->
                    FavoriteShortcutCard(
                        shortcut = shortcut,
                        onClick = { onBookmarkClick(shortcut) },
                        onRemove = { onRemoveBookmark(shortcut) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteShortcutCard(
    shortcut: BookmarkShortcut,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(142.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("favorite_card_${shortcut.id}"),
        shape = MaterialTheme.shapes.medium,
        color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(12.dp)
        ) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
                    .testTag("remove_favorite_${shortcut.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove bookmark",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SkyFolderIcon(size = 38.dp)
                Column {
                    Text(
                        text = shortcut.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when (shortcut.sourceType) {
                            StorageSourceType.SMB -> "SMB Share"
                            StorageSourceType.WEBDAV -> "WebDAV"
                            StorageSourceType.FTP -> "FTP Server"
                            StorageSourceType.SFTP -> "SFTP Server"
                            StorageSourceType.CLOUD_WEBDAV, StorageSourceType.CLOUD_SAF -> "Cloud"
                            StorageSourceType.SAF_TREE -> "Mounted"
                            StorageSourceType.LOCAL_PATH -> "Local"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun SlidingTabHeader(
    selectedPage: Int,
    onSelectPage: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, start = 20.dp, end = 20.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabs = listOf(
                    0 to Pair(stringResource(R.string.tab_local_storage), Icons.Rounded.Storage),
                    1 to Pair(stringResource(R.string.tab_network), Icons.Rounded.Cloud)
                )
                tabs.forEach { (idx, meta) ->
                    val selected = selectedPage == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectPage(idx) }
                            .testTag(if (idx == 0) "tab_local_storage" else "tab_network_cloud")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = meta.second,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = meta.first,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalStorageTabContent(
    volumes: List<LocalStorageVolume>,
    showStorageDetails: Boolean,
    hasFullStorageAccess: Boolean,
    hasNotificationPermission: Boolean,
    onGrantFullStorageAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
    onVolumeClick: (LocalStorageVolume) -> Unit,
    onUnmountVolume: (LocalStorageVolume) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("local_storage_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasFullStorageAccess) {
            item(key = "storage_permission_card") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_storage_permission_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassSpecularBorder(MaterialTheme.shapes.medium)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.perm_storage_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = stringResource(R.string.perm_storage_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                )
                            }
                        }
                        Button(
                            onClick = onGrantFullStorageAccess,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_grant_storage_button")
                        ) {
                            Text(stringResource(R.string.perm_storage_grant_action))
                        }
                    }
                }
            }
        }

        if (!hasNotificationPermission) {
            item(key = "notification_permission_card") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_notification_permission_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassSpecularBorder(MaterialTheme.shapes.medium)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.perm_notifications_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.perm_notifications_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        FilledTonalButton(
                            onClick = onRequestNotifications,
                            modifier = Modifier.testTag("home_grant_notification_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        items(volumes, key = { it.id }) { volume ->
            LocalVolumeCard(
                volume = volume,
                showDetails = showStorageDetails,
                onClick = { onVolumeClick(volume) },
                onUnmount = if (volume.mountedId != null) ({ onUnmountVolume(volume) }) else null
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun LocalVolumeCard(
    volume: LocalStorageVolume,
    showDetails: Boolean,
    onClick: () -> Unit,
    onUnmount: (() -> Unit)?
) {
    val animatedProgress by animateFloatAsState(
        targetValue = volume.usageFraction,
        animationSpec = spring(),
        label = "storage_bar"
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("storage_card_${volume.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (volume.sourceType == StorageSourceType.SAF_TREE) {
                    SkyFolderIcon(size = 44.dp)
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (volume.isRemovable) Icons.Rounded.SdStorage else Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = volume.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = volume.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onUnmount != null) {
                    IconButton(
                        onClick = onUnmount,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Unmount folder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (showDetails && volume.totalBytes > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape),
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${FileUtils.formatBytes(volume.usedBytes)} used",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${FileUtils.formatBytes(volume.freeBytes)} free of ${FileUtils.formatBytes(volume.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkAndCloudTabContent(
    state: HomeUiState,
    onToggleScan: () -> Unit,
    onAddConnection: () -> Unit,
    onConnectDiscoveredHost: (DiscoveredHost, NetworkProtocol?) -> Unit,
    onOpenConnection: (NetworkConnection) -> Unit,
    onEditConnection: (NetworkConnection) -> Unit,
    onDeleteConnection: (NetworkConnection) -> Unit,
    onOpenCloudSafVolume: (LocalStorageVolume) -> Unit,
    onUnmountCloudSaf: (LocalStorageVolume) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("network_cloud_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            LanScannerCard(
                isScanning = state.isScanningLan,
                progress = state.lanScanProgress,
                subnetLabel = state.lanSubnetLabel,
                statusMessage = state.lanStatusMessage,
                hosts = state.discoveredHosts,
                onToggleScan = onToggleScan,
                onConnectHost = onConnectDiscoveredHost
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Saved Servers & Cloud",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FilledTonalButton(
                    onClick = onAddConnection,
                    modifier = Modifier.testTag("add_network_server_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Server")
                }
            }
        }

        if (state.networkConnections.isEmpty() && state.cloudSafVolumes.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .glassSpecularBorder(MaterialTheme.shapes.medium)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "No network or cloud servers saved",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Tap Add Server to configure SMB, WebDAV, FTP, SFTP, or Cloud storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        items(state.cloudSafVolumes, key = { it.id }) { cloudVol ->
            LocalVolumeCard(
                volume = cloudVol,
                showDetails = false,
                onClick = { onOpenCloudSafVolume(cloudVol) },
                onUnmount = { cloudVol.mountedId?.let { onUnmountCloudSaf(cloudVol) } }
            )
        }

        items(state.networkConnections, key = { it.id }) { conn ->
            NetworkConnectionCard(
                connection = conn,
                onClick = { onOpenConnection(conn) },
                onEdit = { onEditConnection(conn) },
                onDelete = { onDeleteConnection(conn) }
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun LanScannerCard(
    isScanning: Boolean,
    progress: Float,
    subnetLabel: String,
    statusMessage: String,
    hosts: List<DiscoveredHost>,
    onToggleScan: () -> Unit,
    onConnectHost: (DiscoveredHost, NetworkProtocol?) -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lan_scanner_card")
    ) {
        Column(
            modifier = Modifier
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Local Network Scanner",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subnetLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Button(
                    onClick = onToggleScan,
                    colors = if (isScanning) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier.testTag("lan_scan_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isScanning) Icons.Rounded.StopCircle else Icons.Rounded.WifiFind,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isScanning) "Stop" else "Scan")
                }
            }

            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            AnimatedVisibility(visible = isScanning) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    strokeCap = StrokeCap.Round
                )
            }

            if (hosts.isNotEmpty()) {
                val protoOrder = listOf(
                    NetworkProtocol.SMB,
                    NetworkProtocol.SFTP,
                    NetworkProtocol.WEBDAV,
                    NetworkProtocol.FTP
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    hosts.forEach { host ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onConnectHost(host, null) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = host.hostName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${host.ipAddress} • ${host.discoverySource}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "Connect",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    protoOrder.filter { it in host.detectedProtocols }.forEach { proto ->
                                        val port = host.protocolPorts[proto] ?: proto.defaultPort
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onConnectHost(host, proto) }
                                        ) {
                                            Text(
                                                text = "${proto.badge}:$port",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkConnectionCard(
    connection: NetworkConnection,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("network_card_${connection.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassSpecularBorder(MaterialTheme.shapes.medium)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (connection.protocol == NetworkProtocol.CLOUD_WEBDAV) {
                            Icons.Rounded.CloudQueue
                        } else {
                            Icons.Rounded.FolderShared
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = connection.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = connection.protocol.badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${connection.host}:${connection.port}${if (connection.shareOrPath.startsWith("/")) connection.shareOrPath else "/${connection.shareOrPath}"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

