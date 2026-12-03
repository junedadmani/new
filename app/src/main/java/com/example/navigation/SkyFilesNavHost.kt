package com.example.navigation

import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.FileUtils
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.model.AppSettings
import com.example.model.LocalStorageVolume
import com.example.model.NetworkProtocol
import com.example.model.StorageSourceType
import com.example.ui.browser.FileBrowserScreen
import com.example.ui.browser.FileBrowserViewModel
import com.example.ui.components.ShareReceiveSheet
import com.example.ui.components.SkyFilesSideDrawer
import com.example.ui.dual.DualDiskKind
import com.example.ui.dual.DualPanelScreen
import com.example.ui.dual.DualPanelSource
import com.example.ui.dual.buildAvailableDualPanelSources
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.media.DefaultMediaPlayerScreen
import com.example.ui.settings.CustomizationScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.trash.TrashScreen
import com.example.ui.vault.VaultScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class FileBrowserRoute(
    val title: String,
    val path: String,
    val sourceTypeName: String,
    val connectionId: Long = -1L,
    val isVaultMode: Boolean = false,
    val initialPaneIndex: Int = 0
)

@Serializable
data object SettingsRoute

@Serializable
data object CustomizationRoute

@Serializable
data object VaultRoute

@Serializable
data object TrashRoute

@Serializable
data class MediaViewerRoute(
    val title: String,
    val filePathOrUri: String,
    val isVideo: Boolean
)

@Composable
fun SkyFilesNavHost(
    settings: AppSettings,
    repository: SkyFilesRepository,
    settingsRepository: SettingsRepository
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val bookmarks by repository.bookmarksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val networkConnections by repository.networkConnectionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val mountedVolumes by repository.mountedVolumesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val trashItems by repository.trashItemsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val pendingShare by repository.pendingShareFlow.collectAsStateWithLifecycle()
    var showShareDestinationSheet by remember { mutableStateOf(false) }

    LaunchedEffect(settings.appIconColor) {
        repository.setActiveAppIconColor(settings.appIconColor)
    }

    LaunchedEffect(pendingShare?.id) {
        if (pendingShare != null) {
            showShareDestinationSheet = true
        } else {
            showShareDestinationSheet = false
        }
    }

    val builtInVolumes by produceState<List<LocalStorageVolume>>(initialValue = emptyList(), repository) {
        value = repository.getBuiltInLocalVolumes()
    }

    val localVolumes = builtInVolumes + mountedVolumes.filter { !it.isCloudProvider }
    val cloudSafVolumes = mountedVolumes.filter { it.isCloudProvider }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination
    val isHomeActive = currentDest?.hasRoute<HomeRoute>() == true
    val isTrashActive = currentDest?.hasRoute<TrashRoute>() == true
    val isSettingsActive = currentDest?.hasRoute<SettingsRoute>() == true
    val activeBrowserRoute = if (currentDest?.hasRoute<FileBrowserRoute>() == true) {
        runCatching { navBackStackEntry?.toRoute<FileBrowserRoute>() }.getOrNull()
    } else null
    val isMultiPaneBrowserActive = activeBrowserRoute != null && !activeBrowserRoute.isVaultMode

    var drawerSelectedSource by remember { mutableStateOf<DualPanelSource?>(null) }
    var drawerRequestNonce by remember { mutableIntStateOf(0) }
    var switchPaneNonce by remember { mutableIntStateOf(0) }
    var activePaneSource by remember { mutableStateOf<DualPanelSource?>(null) }

    LaunchedEffect(isMultiPaneBrowserActive) {
        if (!isMultiPaneBrowserActive) {
            activePaneSource = null
        }
    }

    val activeSourceType = when {
        isMultiPaneBrowserActive && activePaneSource != null -> activePaneSource?.sourceType
        activeBrowserRoute != null -> runCatching { StorageSourceType.valueOf(activeBrowserRoute.sourceTypeName) }.getOrNull()
        else -> null
    }
    val activePath = when {
        isMultiPaneBrowserActive && activePaneSource != null -> activePaneSource?.rootPath
        else -> activeBrowserRoute?.path
    }
    val activeConnectionId = when {
        isMultiPaneBrowserActive && activePaneSource != null -> activePaneSource?.connectionId
        else -> activeBrowserRoute?.connectionId?.takeIf { it > 0L }
    }

    fun buildSource(
        id: String,
        title: String,
        subtitle: String,
        path: String,
        sourceType: StorageSourceType,
        connectionId: Long?,
        kind: DualDiskKind
    ): DualPanelSource = DualPanelSource(
        id = id,
        title = title,
        subtitle = subtitle,
        rootPath = path,
        sourceType = sourceType,
        connectionId = connectionId,
        kind = kind
    )

    fun openLocationInBrowserOrActivePane(source: DualPanelSource) {
        scope.launch { drawerState.close() }
        if (isMultiPaneBrowserActive) {
            drawerSelectedSource = source
            drawerRequestNonce += 1
        } else {
            navController.navigate(
                FileBrowserRoute(
                    title = source.title,
                    path = source.rootPath,
                    sourceTypeName = source.sourceType.name,
                    connectionId = source.connectionId ?: -1L,
                    isVaultMode = false,
                    initialPaneIndex = 0
                )
            ) {
                popUpTo<HomeRoute> { inclusive = false }
            }
        }
    }

    fun openDualBrowserFromHome() {
        scope.launch { drawerState.close() }
        val (storages, favorites) = buildAvailableDualPanelSources(
            localVolumes = localVolumes,
            cloudSafVolumes = cloudSafVolumes,
            networkConnections = networkConnections,
            bookmarks = bookmarks
        )
        val first = storages.firstOrNull() ?: favorites.firstOrNull() ?: return
        navController.navigate(
            FileBrowserRoute(
                title = first.title,
                path = first.rootPath,
                sourceTypeName = first.sourceType.name,
                connectionId = first.connectionId ?: -1L,
                isVaultMode = false,
                initialPaneIndex = 0
            )
        )
    }

    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }

    if (pendingShare != null && showShareDestinationSheet) {
        val batch = pendingShare!!
        ShareReceiveSheet(
            batch = batch,
            localVolumes = localVolumes,
            cloudSafVolumes = cloudSafVolumes,
            networkConnections = networkConnections,
            bookmarks = bookmarks,
            onQuickSaveTo = { title, path, sourceType, connId ->
                showShareDestinationSheet = false
                repository.startSaveSharedItems(
                    batch = batch,
                    destSourceType = sourceType,
                    destDirPath = path,
                    destConnectionId = connId
                )
                navController.navigate(
                    FileBrowserRoute(
                        title = title,
                        path = path,
                        sourceTypeName = sourceType.name,
                        connectionId = connId ?: -1L,
                        isVaultMode = false,
                        initialPaneIndex = 0
                    )
                ) {
                    popUpTo<HomeRoute> { inclusive = false }
                }
            },
            onBrowseDestination = { title, path, sourceType, connId ->
                showShareDestinationSheet = false
                navController.navigate(
                    FileBrowserRoute(
                        title = title,
                        path = path,
                        sourceTypeName = sourceType.name,
                        connectionId = connId ?: -1L,
                        isVaultMode = false,
                        initialPaneIndex = 0
                    )
                ) {
                    popUpTo<HomeRoute> { inclusive = false }
                }
            },
            onCreateNewFolder = { sourceType, parentPath, folderName, connId ->
                repository.createDirectoryAndReturnPath(sourceType, parentPath, folderName, connId)
            },
            onDismissKeepPending = {
                showShareDestinationSheet = false
            },
            onCancelShare = {
                showShareDestinationSheet = false
                repository.clearPendingShare()
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            SkyFilesSideDrawer(
                settings = settings,
                localVolumes = localVolumes,
                cloudSafVolumes = cloudSafVolumes,
                networkConnections = networkConnections,
                bookmarks = bookmarks,
                isHomeActive = isHomeActive,
                activeSourceType = activeSourceType,
                activePath = activePath,
                activeConnectionId = activeConnectionId,
                trashCount = trashItems.size,
                isTrashActive = isTrashActive,
                canSwitchPanel = isMultiPaneBrowserActive,
                isSettingsActive = isSettingsActive,
                onGoHome = {
                    scope.launch { drawerState.close() }
                    navController.popBackStack(HomeRoute, inclusive = false)
                },
                onSwitchPanel = {
                    scope.launch { drawerState.close() }
                    switchPaneNonce += 1
                },
                onOpenLocalVolume = { vol ->
                    val kind = when {
                        vol.isCloudProvider || vol.sourceType == StorageSourceType.CLOUD_SAF -> DualDiskKind.CLOUD
                        vol.isRemovable -> DualDiskKind.LOCAL_REMOVABLE
                        else -> DualDiskKind.LOCAL_INTERNAL
                    }
                    openLocationInBrowserOrActivePane(
                        buildSource(
                            id = "vol_${vol.id}",
                            title = vol.title,
                            subtitle = vol.subtitle,
                            path = vol.path,
                            sourceType = vol.sourceType,
                            connectionId = null,
                            kind = kind
                        )
                    )
                },
                onOpenNetworkConnection = { conn ->
                    val src = when (conn.protocol) {
                        NetworkProtocol.SMB -> StorageSourceType.SMB
                        NetworkProtocol.WEBDAV -> StorageSourceType.WEBDAV
                        NetworkProtocol.FTP -> StorageSourceType.FTP
                        NetworkProtocol.SFTP -> StorageSourceType.SFTP
                        NetworkProtocol.CLOUD_WEBDAV -> StorageSourceType.CLOUD_WEBDAV
                    }
                    openLocationInBrowserOrActivePane(
                        buildSource(
                            id = "net_${conn.id}",
                            title = conn.name,
                            subtitle = "${conn.protocol.badge} • ${conn.host}",
                            path = conn.shareOrPath,
                            sourceType = src,
                            connectionId = conn.id,
                            kind = if (conn.protocol == NetworkProtocol.CLOUD_WEBDAV) {
                                DualDiskKind.CLOUD
                            } else {
                                DualDiskKind.NETWORK_SERVER
                            }
                        )
                    )
                },
                onOpenBookmark = { shortcut ->
                    openLocationInBrowserOrActivePane(
                        buildSource(
                            id = "bm_${shortcut.id}",
                            title = shortcut.title,
                            subtitle = shortcut.subtitle,
                            path = shortcut.targetPath,
                            sourceType = shortcut.sourceType,
                            connectionId = shortcut.connectionId,
                            kind = DualDiskKind.FAVORITE
                        )
                    )
                },
                onOpenTrash = {
                    scope.launch { drawerState.close() }
                    navController.navigate(TrashRoute) {
                        popUpTo<HomeRoute> { inclusive = false }
                    }
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    navController.navigate(SettingsRoute) {
                        popUpTo<HomeRoute> { inclusive = false }
                    }
                },
                onUnlockVault = {
                    scope.launch { drawerState.close() }
                    navController.navigate(VaultRoute) {
                        popUpTo<HomeRoute> { inclusive = false }
                    }
                },
                onShowHint = { hint ->
                    Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                }
            )
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            enterTransition = {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(240)) + fadeIn(tween(220))
            },
            exitTransition = {
                fadeOut(tween(180))
            },
            popEnterTransition = {
                fadeIn(tween(200))
            },
            popExitTransition = {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(240)) + fadeOut(tween(180))
            }
        ) {
            composable<HomeRoute> {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.Factory(context, repository, settingsRepository)
                )
                HomeScreen(
                    viewModel = homeViewModel,
                    onOpenMenu = openDrawer,
                    onOpenStorageFullScreen = { title, path, sourceType, connectionId ->
                        navController.navigate(
                            FileBrowserRoute(
                                title = title,
                                path = path,
                                sourceTypeName = sourceType.name,
                                connectionId = connectionId ?: -1L,
                                isVaultMode = false,
                                initialPaneIndex = 0
                            )
                        )
                    },
                    onOpenSettings = { navController.navigate(SettingsRoute) },
                    onOpenCustomization = { navController.navigate(CustomizationRoute) },
                    onOpenDualPanel = { openDualBrowserFromHome() }
                )
            }

            composable<FileBrowserRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<FileBrowserRoute>()
                val sourceType = runCatching { StorageSourceType.valueOf(route.sourceTypeName) }
                    .getOrDefault(StorageSourceType.LOCAL_PATH)
                val connId = route.connectionId.takeIf { it > 0L }

                if (route.isVaultMode) {
                    val browserViewModel: FileBrowserViewModel = viewModel(
                        key = "vault_${route.sourceTypeName}_${route.path}_${route.connectionId}",
                        factory = FileBrowserViewModel.Factory(
                            context = context,
                            repository = repository,
                            settingsRepository = settingsRepository,
                            rootTitle = route.title,
                            rootPath = route.path,
                            sourceType = sourceType,
                            connectionId = connId,
                            isVaultMode = true
                        )
                    )
                    FileBrowserScreen(
                        viewModel = browserViewModel,
                        onOpenMenu = openDrawer,
                        onGoHome = { navController.popBackStack(HomeRoute, inclusive = false) },
                        onOpenInAppPlayer = { uri, entry ->
                            navController.navigate(
                                MediaViewerRoute(
                                    title = entry.name,
                                    filePathOrUri = uri.toString(),
                                    isVideo = FileUtils.isVideoFile(entry.name, entry.mimeType)
                                )
                            )
                        },
                        onExitBrowser = { navController.popBackStack() }
                    )
                } else {
                    val initialPrimary = remember(route) {
                        DualPanelSource(
                            id = "route_${sourceType.name}_${route.path}_${connId ?: -1L}",
                            title = route.title,
                            subtitle = route.path,
                            rootPath = route.path,
                            sourceType = sourceType,
                            connectionId = connId,
                            kind = when {
                                sourceType.isRemoteNetwork -> DualDiskKind.NETWORK_SERVER
                                sourceType == StorageSourceType.CLOUD_SAF -> DualDiskKind.CLOUD
                                else -> DualDiskKind.LOCAL_INTERNAL
                            }
                        )
                    }
                    DualPanelScreen(
                        repository = repository,
                        settingsRepository = settingsRepository,
                        initialPrimary = initialPrimary,
                        initialPaneIndex = route.initialPaneIndex,
                        localVolumes = localVolumes,
                        cloudSafVolumes = cloudSafVolumes,
                        networkConnections = networkConnections,
                        bookmarks = bookmarks,
                        drawerSelectedSource = drawerSelectedSource,
                        drawerRequestNonce = drawerRequestNonce,
                        switchPaneNonce = switchPaneNonce,
                        onActivePaneSourceChanged = { activePaneSource = it },
                        onOpenMenu = openDrawer,
                        onGoHome = { navController.popBackStack(HomeRoute, inclusive = false) },
                        onOpenInAppPlayer = { uri, entry ->
                            navController.navigate(
                                MediaViewerRoute(
                                    title = entry.name,
                                    filePathOrUri = uri.toString(),
                                    isVideo = FileUtils.isVideoFile(entry.name, entry.mimeType)
                                )
                            )
                        },
                        onBack = { navController.popBackStack() }
                    )
                }
            }

            composable<MediaViewerRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<MediaViewerRoute>()
                DefaultMediaPlayerScreen(
                    title = route.title,
                    filePathOrUri = route.filePathOrUri,
                    isVideo = route.isVideo,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<VaultRoute> {
                VaultScreen(
                    repository = repository,
                    onOpenMenu = openDrawer,
                    onOpenVaultFolder = { title, path, sourceType, connectionId ->
                        navController.navigate(
                            FileBrowserRoute(
                                title = title,
                                path = path,
                                sourceTypeName = sourceType.name,
                                connectionId = connectionId ?: -1L,
                                isVaultMode = true
                            )
                        )
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable<SettingsRoute> {
                SettingsScreen(
                    settings = settings,
                    settingsRepository = settingsRepository,
                    repository = repository,
                    onOpenMenu = openDrawer,
                    onOpenCustomization = { navController.navigate(CustomizationRoute) },
                    onBack = { navController.popBackStack() }
                )
            }

            composable<CustomizationRoute> {
                CustomizationScreen(
                    settings = settings,
                    settingsRepository = settingsRepository,
                    onOpenMenu = openDrawer,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<TrashRoute> {
                TrashScreen(
                    repository = repository,
                    onOpenMenu = openDrawer,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
