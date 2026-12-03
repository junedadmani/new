package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.example.R
import com.example.data.ExternalAppLauncher
import com.example.data.FileUtils
import com.example.data.PermissionHelper
import com.example.data.SearchCategory
import com.example.data.SearchResultItem
import com.example.model.FileEntry
import com.example.model.ItemSizePreset
import com.example.model.ScrollAnimationStyle
import com.example.model.SortBy
import com.example.model.StorageSourceType
import com.example.model.ViewMode
import com.example.ui.components.FileEntryLeadingVisual
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.SkyFolderIcon
import com.example.ui.components.TransferProgressCard
import com.example.ui.components.glassSurfaceColor

private data class FolderNavTarget(
    val path: String,
    val title: String,
    val depth: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    viewModel: FileBrowserViewModel,
    isActivePane: Boolean = true,
    paneIndex: Int = 0,
    totalPanes: Int = 1,
    otherPaneTitle: String? = null,
    onActivatePane: () -> Unit = {},
    onPickPaneLocation: (() -> Unit)? = null,
    onCopyToOtherPane: ((List<FileEntry>, Boolean) -> Unit)? = null,
    onOpenMenu: () -> Unit = {},
    onGoHome: () -> Unit = {},
    onOpenInAppPlayer: (android.net.Uri, FileEntry) -> Unit = { _, _ -> },
    onExitBrowser: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateMenu by remember { mutableStateOf(false) }
    var showViewOptionsSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var renamingEntry by remember { mutableStateOf<FileEntry?>(null) }
    var deletingEntry by remember { mutableStateOf<FileEntry?>(null) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var compressTargetEntries by remember { mutableStateOf<List<FileEntry>?>(null) }
    var pendingApkInstallEvent by remember { mutableStateOf<ExternalLaunchEvent.ViewUri?>(null) }
    val searchFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasFullStorageAccess by remember { mutableStateOf(PermissionHelper.hasFullStorageAccess(context)) }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
        if (hasFullStorageAccess) viewModel.loadCurrentDirectory()
    }

    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val granted = PermissionHelper.hasFullStorageAccess(context)
        hasFullStorageAccess = granted
        if (granted) viewModel.loadCurrentDirectory()
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val pending = pendingApkInstallEvent
        pendingApkInstallEvent = null
        if (pending != null) {
            if (PermissionHelper.canRequestPackageInstalls(context)) {
                ExternalAppLauncher.launchViewWithApp(
                    context = context,
                    uri = pending.uri,
                    mimeType = pending.mimeType,
                    displayName = pending.displayName,
                    target = pending.targetApp
                ).onFailure {
                    scope.launch {
                        snackbarHostState.showSnackbar("No package installer available for '${pending.displayName}'")
                    }
                }
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar("Enable 'Install unknown apps' to install ${pending.displayName}")
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = PermissionHelper.hasFullStorageAccess(context)
                if (nowGranted != hasFullStorageAccess) {
                    hasFullStorageAccess = nowGranted
                    if (nowGranted && state.sourceType == StorageSourceType.LOCAL_PATH) {
                        viewModel.loadCurrentDirectory()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }


    BackHandler(enabled = isActivePane) {
        when {
            state.isSelectionMode -> viewModel.clearSelection()
            state.isSearchActive -> viewModel.setSearchActive(false)
            !viewModel.navigateUp() -> onExitBrowser()
        }
    }

    LaunchedEffect(state.snackbarMessage, isActivePane) {
        val msg = state.snackbarMessage
        if (msg != null) {
            if (isActivePane) {
                snackbarHostState.showSnackbar(msg)
            }
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.externalLaunchEvents.collect { event ->
            val launchRes = when (event) {
                is ExternalLaunchEvent.ViewUri -> {
                    if (event.mimeType.equals("application/vnd.android.package-archive", ignoreCase = true) &&
                        !PermissionHelper.canRequestPackageInstalls(context)
                    ) {
                        pendingApkInstallEvent = event
                        Result.success(Unit)
                    } else {
                        ExternalAppLauncher.launchViewWithApp(
                            context = context,
                            uri = event.uri,
                            mimeType = event.mimeType,
                            displayName = event.displayName,
                            target = event.targetApp
                        )
                    }
                }
                is ExternalLaunchEvent.ShareUri -> ExternalAppLauncher.launchShareUri(
                    context = context,
                    uri = event.uri,
                    mimeType = event.mimeType,
                    displayName = event.displayName
                )
                is ExternalLaunchEvent.ShareUris -> ExternalAppLauncher.launchShareUris(
                    context = context,
                    uris = event.uris,
                    mimeType = event.mimeType,
                    title = event.title
                )
                is ExternalLaunchEvent.PlayInAppMedia -> {
                    onOpenInAppPlayer(event.uri, event.entry)
                    Result.success(Unit)
                }
            }
            launchRes.onFailure {
                val label = when (event) {
                    is ExternalLaunchEvent.ViewUri -> event.displayName
                    is ExternalLaunchEvent.ShareUri -> event.displayName
                    is ExternalLaunchEvent.ShareUris -> event.title
                    is ExternalLaunchEvent.PlayInAppMedia -> event.entry.name
                }
                snackbarHostState.showSnackbar("No installed app found to open '$label'")
            }
        }
    }

    LiquidGlassBackdrop {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("fullscreen_file_browser"),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        if (state.isSelectionMode) {
                            IconButton(
                                onClick = { viewModel.clearSelection() },
                                modifier = Modifier.testTag("browser_close_selection_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_close)
                                )
                            }
                        } else if (state.isSearchActive) {
                            IconButton(
                                onClick = { viewModel.setSearchActive(false) },
                                modifier = Modifier.testTag("browser_close_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = onOpenMenu,
                                modifier = Modifier.testTag("browser_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = stringResource(R.string.cd_open_menu)
                                )
                            }
                        }
                    },
                    title = {
                        if (state.isSelectionMode) {
                            Text(
                                text = "${state.selectedIds.size} selected",
                                style = MaterialTheme.typography.titleLarge
                            )
                        } else if (state.isSearchActive) {
                            Column {
                                Text(
                                    text = "Search ${state.currentTitle}",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (state.searchIncludeSubfolders) "Including subfolders" else "Current folder only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            val baseStorageTitle = if (state.isVaultMode) "Hidden Vault" else state.rootTitle
                            val baseStorageSubtitle = if (state.isVaultMode) {
                                state.rootTitle
                            } else if (totalPanes > 1) {
                                "${sourceBadgeLabel(state.sourceType)} • Panel ${paneIndex + 1}/$totalPanes"
                            } else {
                                sourceBadgeLabel(state.sourceType)
                            }
                            val canPickLocation = onPickPaneLocation != null && !state.isVaultMode
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .defaultMinSize(minHeight = 48.dp)
                                    .then(
                                        if (onPickPaneLocation != null && !state.isVaultMode) {
                                            Modifier.clickable {
                                                onActivatePane()
                                                onPickPaneLocation.invoke()
                                            }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = baseStorageTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .testTag("browser_base_storage_title")
                                    )
                                    if (canPickLocation) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Switch location",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = baseStorageSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActivePane || totalPanes <= 1) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        // 1. Quick Home & Search
                        if (!state.isSearchActive) {
                            IconButton(
                                onClick = onGoHome,
                                modifier = Modifier.testTag("browser_home_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = stringResource(R.string.cd_go_home)
                                )
                            }
                            IconButton(
                                onClick = { viewModel.setSearchActive(true) },
                                modifier = Modifier.testTag("browser_search_button")
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search))
                            }
                        }

                        // 2. Select All
                        IconButton(
                            onClick = { viewModel.toggleSelectAll() },
                            modifier = Modifier.testTag("browser_select_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SelectAll,
                                contentDescription = "Select all",
                                tint = if (state.isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 3. Grid & View Settings icon (replaces top 3-dot overflow menu)
                        IconButton(
                            onClick = { showViewOptionsSheet = true },
                            modifier = Modifier.testTag("view_options_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.cd_view_options),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (!state.isSelectionMode &&
                    state.clipboard == null &&
                    state.pendingShare == null &&
                    state.transferProgress == null
                ) {
                    Box {
                        FloatingActionButton(
                            onClick = { showCreateMenu = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("browser_add_fab")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_add_new))
                        }
                        if (showCreateMenu) {
                            CreateItemBottomSheet(
                                onCreateFolder = { showNewFolderDialog = true },
                                onCreateFile = { showNewFileDialog = true },
                                onDismiss = { showCreateMenu = false }
                            )
                        }
                    }
                }
            },
            bottomBar = {
                val isTransferring = state.transferProgress != null
                val showBottomBar = state.isSelectionMode ||
                    ((state.clipboard != null || state.pendingShare != null) && !isTransferring)
                AnimatedVisibility(visible = showBottomBar) {
                    val isShowingSearchResults = state.isSearchActive &&
                        (state.searchQuery.isNotBlank() || state.searchCategory != SearchCategory.ALL)
                    val entriesList = if (isShowingSearchResults) {
                        state.searchProgress.results.map { it.entry }
                    } else {
                        (state.contentState as? BrowserContentState.Success)?.entries.orEmpty()
                    }
                    val selectedEntries = entriesList.filter { it.id in state.selectedIds }
                    val singleSelected = selectedEntries.singleOrNull()
                    val hasSelectedDirs = selectedEntries.any { it.isDirectory }
                    val hasSelectedFiles = selectedEntries.any { !it.isDirectory }

                    BrowserBottomActionBar(
                        isSelectionMode = state.isSelectionMode,
                        isTransferring = isTransferring,
                        clipboard = state.clipboard,
                        pendingShare = state.pendingShare,
                        canShareSelected = hasSelectedFiles,
                        canRenameSingle = singleSelected != null,
                        canHideInVault = hasSelectedDirs && !state.isVaultMode,
                        canPinSingleFolder = singleSelected?.isDirectory == true && !state.isVaultMode,
                        otherPaneTitle = if (!state.isVaultMode) otherPaneTitle else null,
                        onCopyToOtherPane = onCopyToOtherPane?.let { cb ->
                            {
                                onActivatePane()
                                cb(selectedEntries, false)
                            }
                        },
                        onMoveToOtherPane = onCopyToOtherPane?.let { cb ->
                            {
                                onActivatePane()
                                cb(selectedEntries, true)
                            }
                        },
                        onCut = {
                            onActivatePane()
                            viewModel.copyOrCutSelected(isCut = true)
                        },
                        onCopy = {
                            onActivatePane()
                            viewModel.copyOrCutSelected(isCut = false)
                        },
                        onPaste = {
                            onActivatePane()
                            viewModel.pasteClipboardHere()
                        },
                        onShare = { viewModel.shareSelectedEntries() },
                        onCancelClipboard = { viewModel.clearClipboard() },
                        onSavePendingShare = {
                            onActivatePane()
                            viewModel.savePendingShareHere()
                        },
                        onNewFolderPendingShare = {
                            onActivatePane()
                            showNewFolderDialog = true
                        },
                        onCancelPendingShare = { viewModel.clearPendingShare() },
                        onDelete = {
                            onActivatePane()
                            val hasRemote = state.sourceType.isRemoteNetwork || selectedEntries.any { it.sourceType.isRemoteNetwork }
                            if (state.settings.confirmBeforeDelete || hasRemote) {
                                confirmDeleteSelected = true
                            } else {
                                viewModel.deleteSelectedEntries()
                            }
                        },
                        onCompress = {
                            if (selectedEntries.isNotEmpty()) {
                                compressTargetEntries = selectedEntries
                            }
                        },
                        onRenameSingle = { singleSelected?.let { renamingEntry = it } },
                        onDetailsSingle = {
                            if (selectedEntries.size == 1) {
                                viewModel.showProperties(selectedEntries.first())
                            } else if (selectedEntries.isNotEmpty()) {
                                viewModel.showMultiProperties(selectedEntries)
                            }
                        },
                        onPinSingleFolder = { singleSelected?.let { viewModel.bookmarkFolderEntry(it) } },
                        onHideInVault = { viewModel.hideSelectedFoldersInVault() }
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Dedicated Spacious Search Bar & Category / Subfolder Filter Strip
                AnimatedVisibility(visible = state.isSearchActive) {
                    LaunchedEffect(state.isSearchActive) {
                        if (state.isSearchActive) {
                            runCatching { searchFocusRequester.requestFocus() }
                        }
                    }
                    Surface(
                        color = glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow),
                        tonalElevation = if (state.settings.isLiquidGlass) 0.dp else 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = viewModel::updateSearchQuery,
                                placeholder = {
                                    Text("Search names, extensions (.mp4, .7z), folders...")
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                                    .testTag("browser_search_input")
                            )

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item(key = "subfolders_toggle") {
                                    FilterChip(
                                        selected = state.searchIncludeSubfolders,
                                        onClick = { viewModel.toggleSearchIncludeSubfolders() },
                                        label = { Text("Subfolders") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (state.searchIncludeSubfolders) Icons.Rounded.Check else Icons.Rounded.Folder,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.testTag("search_chip_subfolders")
                                    )
                                }
                                items(SearchCategory.entries, key = { it.name }) { category ->
                                    val selected = state.searchCategory == category
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.updateSearchCategory(category) },
                                        label = { Text(category.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        ),
                                        modifier = Modifier.testTag("search_chip_${category.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Breadcrumb bar + Modern View / Grid Options controls
                Surface(
                    color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                    tonalElevation = if (state.settings.isLiquidGlass) 0.dp else 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_breadcrumbs")
                        ) {
                            itemsIndexed(state.breadcrumbs) { idx, crumb ->
                                val isLast = idx == state.breadcrumbs.lastIndex
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isLast) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { viewModel.navigateToBreadcrumb(idx) }
                                ) {
                                    Text(
                                        text = crumb.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isLast) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                                if (!isLast) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        CompactViewModeSelector(
                            activeViewMode = state.activeViewMode,
                            onSelect = viewModel::setViewMode,
                            modifier = Modifier.testTag("view_mode_segmented_selector")
                        )
                    }
                }

                // Active cross-storage / network transfer card with live progress bar & Cancel
                AnimatedVisibility(visible = isActivePane && state.transferProgress != null) {
                    state.transferProgress?.let { progress ->
                        TransferProgressCard(
                            progress = progress,
                            onCancel = { viewModel.cancelTransfer() },
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("browser_transfer_progress_banner")
                        )
                    }
                }

                val isShowingSearchResults = state.isSearchActive &&
                    (state.searchQuery.isNotBlank() || state.searchCategory != SearchCategory.ALL)

                if (isShowingSearchResults) {
                    SearchResultsPane(
                        searchProgress = state.searchProgress,
                        includeSubfolders = state.searchIncludeSubfolders,
                        activeViewMode = state.activeViewMode,
                        activeItemSize = state.activeItemSize,
                        thumbnailVersion = state.thumbnailVersion,
                        isSelectionMode = state.isSelectionMode,
                        selectedIds = state.selectedIds,
                        isVaultMode = state.isVaultMode,
                        otherPaneTitle = otherPaneTitle,
                        showExtensions = state.settings.showFileExtensions,
                        confirmBeforeDelete = state.settings.confirmBeforeDelete,
                        scrollAnimationStyle = state.settings.scrollAnimationStyle,
                        animationSpeedScale = state.settings.folderAnimationSpeed.durationScale,
                        onEnsureThumbnailCached = { viewModel.ensureRemoteThumbnailCached(it) },
                        onClick = {
                            onActivatePane()
                            viewModel.openFilePreview(it)
                        },
                        onLongClick = {
                            onActivatePane()
                            viewModel.toggleSelection(it)
                        },
                        onCopyToOtherPane = onCopyToOtherPane?.let { cb ->
                            { entry ->
                                onActivatePane()
                                cb(listOf(entry), false)
                            }
                        },
                        onMoveToOtherPane = onCopyToOtherPane?.let { cb ->
                            { entry ->
                                onActivatePane()
                                cb(listOf(entry), true)
                            }
                        },
                        onOpenWith = { viewModel.showOpenWithPopup(it) },
                        onOpenArchive = { viewModel.openArchiveViewer(it) },
                        onExtractHere = { viewModel.extractArchiveHere(it) },
                        onCompress = { compressTargetEntries = listOf(it) },
                        onBookmark = { viewModel.bookmarkFolderEntry(it) },
                        onHideInVault = { viewModel.hideFolderInVault(it) },
                        onCopy = {
                            onActivatePane()
                            viewModel.copyOrCut(it, isCut = false)
                        },
                        onMove = {
                            onActivatePane()
                            viewModel.copyOrCut(it, isCut = true)
                        },
                        onShare = { viewModel.shareEntryExternally(it) },
                        onRename = { renamingEntry = it },
                        onDelete = { entry ->
                            if (state.settings.confirmBeforeDelete || entry.sourceType.isRemoteNetwork) {
                                deletingEntry = entry
                            } else {
                                viewModel.deleteEntry(entry)
                            }
                        },
                        onInfo = { viewModel.showProperties(it) }
                    )
                } else {
                    // Swipe-down-to-refresh wrapping New GPU FolderTransitionHost Engine!
                    PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = { viewModel.refreshCurrentDirectory() },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("browser_pull_to_refresh")
                    ) {
                    val snapshotByPath = remember(state.rootTitle, state.sourceType, state.connectionId) {
                        HashMap<String, BrowserContentState>()
                    }
                    if (state.contentState !is BrowserContentState.Loading) {
                        snapshotByPath[state.currentPath] = state.contentState
                    }
                    var lastCommittedDepth by remember(state.rootTitle, state.sourceType, state.connectionId) {
                        mutableIntStateOf(state.breadcrumbs.size)
                    }
                    val isForwardTransition = remember(state.currentPath, state.breadcrumbs.size, state.isNavigatingForward) {
                        when {
                            state.breadcrumbs.size > lastCommittedDepth -> true
                            state.breadcrumbs.size < lastCommittedDepth -> false
                            else -> state.isNavigatingForward
                        }
                    }
                    SideEffect {
                        lastCommittedDepth = state.breadcrumbs.size
                    }
                    val navTarget = FolderNavTarget(
                        path = state.currentPath,
                        title = state.currentTitle,
                        depth = state.breadcrumbs.size
                    )
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isWideDisplay = maxWidth >= 600.dp
                        val horizontalEdgePad = if (isWideDisplay) 20.dp else 12.dp
                        FolderTransitionHost(
                            targetState = navTarget,
                            contentKey = { it.path },
                            forward = isForwardTransition,
                            style = state.settings.folderAnimationStyle,
                            speed = state.settings.folderAnimationSpeed,
                            modifier = Modifier.fillMaxSize()
                        ) { pageTarget ->
                            val content = if (pageTarget.path == state.currentPath) {
                                if (state.contentState is BrowserContentState.Loading) {
                                    snapshotByPath[pageTarget.path] ?: BrowserContentState.Loading
                                } else {
                                    state.contentState
                                }
                            } else {
                                snapshotByPath[pageTarget.path] ?: BrowserContentState.Loading
                            }
                            Box(modifier = Modifier.fillMaxSize()) {
                                when (content) {
                                    is BrowserContentState.Loading -> {
                                        Column(
                                            modifier = Modifier.align(Alignment.Center),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            CircularProgressIndicator()
                                            Text(
                                                text = "Loading ${pageTarget.title}...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                is BrowserContentState.Error -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .padding(28.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ErrorOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Text(
                                                text = "Couldn't open folder",
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = content.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center
                                            )
                                            if (state.sourceType == StorageSourceType.LOCAL_PATH && !hasFullStorageAccess) {
                                                Button(
                                                    onClick = {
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
                                                    modifier = Modifier.testTag("browser_grant_storage_button")
                                                ) {
                                                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(stringResource(R.string.perm_storage_grant_action))
                                                }
                                            }
                                            OutlinedButton(onClick = { viewModel.loadCurrentDirectory() }) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text("Retry")
                                            }
                                        }
                                    }
                                }

                                is BrowserContentState.Success -> {
                                    if (content.entries.isEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(rememberScrollState())
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .padding(32.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                SkyFolderIcon(size = 72.dp)
                                                Text(
                                                    text = stringResource(R.string.empty_folder_title),
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    text = stringResource(R.string.empty_folder_subtitle),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                        }
                                } else if (state.activeViewMode == ViewMode.LIST) {
                                    val savedPos = remember(pageTarget.path) {
                                        viewModel.getScrollPosition(pageTarget.path)
                                    }
                                    val listState = remember(pageTarget.path) {
                                        LazyListState(
                                            firstVisibleItemIndex = savedPos.first,
                                            firstVisibleItemScrollOffset = savedPos.second
                                        )
                                    }
                                    LaunchedEffect(listState, pageTarget.path) {
                                        snapshotFlow {
                                            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                                        }.collect { (index, offset) ->
                                            viewModel.saveScrollPosition(pageTarget.path, index, offset)
                                        }
                                    }
                                    DisposableEffect(listState, pageTarget.path) {
                                        onDispose {
                                            viewModel.saveScrollPosition(
                                                pageTarget.path,
                                                listState.firstVisibleItemIndex,
                                                listState.firstVisibleItemScrollOffset
                                            )
                                        }
                                    }
                                    val listDirectionHolder = rememberScrollDirectionHolder(listState)
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("browser_file_list"),
                                        contentPadding = PaddingValues(
                                            start = horizontalEdgePad,
                                            end = horizontalEdgePad,
                                            top = 8.dp,
                                            bottom = 96.dp
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(
                                            when (state.activeItemSize) {
                                                ItemSizePreset.SMALL -> 2.dp
                                                ItemSizePreset.NORMAL -> 4.dp
                                                ItemSizePreset.LARGE -> 5.dp
                                                ItemSizePreset.EXTRA_LARGE -> 6.dp
                                            }
                                        )
                                    ) {
                                        itemsIndexed(content.entries, key = { _, e -> e.id }) { index, entry ->
                                            Box(
                                                modifier = Modifier.animateScrollItem(
                                                    style = state.settings.scrollAnimationStyle,
                                                    itemKey = entry.id,
                                                    index = index,
                                                    directionHolder = listDirectionHolder,
                                                    speedScale = state.settings.folderAnimationSpeed.durationScale
                                                )
                                            ) {
                                                FileListRow(
                                                    entry = entry,
                                                    sizePreset = state.activeItemSize,
                                                    thumbnailVersion = state.thumbnailVersion,
                                                    isSelectionMode = state.isSelectionMode,
                                                    isSelected = entry.id in state.selectedIds,
                                                    isVaultMode = state.isVaultMode,
                                                    otherPaneTitle = otherPaneTitle,
                                                    showExtensions = state.settings.showFileExtensions,
                                                    onEnsureThumbnailCached = { viewModel.ensureRemoteThumbnailCached(entry) },
                                                    onClick = {
                                                        onActivatePane()
                                                        viewModel.openFilePreview(entry)
                                                    },
                                                    onLongClick = {
                                                        onActivatePane()
                                                        viewModel.toggleSelection(entry)
                                                    },
                                                    onCopyToOtherPane = onCopyToOtherPane?.let { cb ->
                                                        {
                                                            onActivatePane()
                                                            cb(listOf(entry), false)
                                                        }
                                                    },
                                                    onMoveToOtherPane = onCopyToOtherPane?.let { cb ->
                                                        {
                                                            onActivatePane()
                                                            cb(listOf(entry), true)
                                                        }
                                                    },
                                                    onOpenWith = { viewModel.showOpenWithPopup(entry) },
                                                    onOpenArchive = { viewModel.openArchiveViewer(entry) },
                                                    onExtractHere = { viewModel.extractArchiveHere(entry) },
                                                    onCompress = { compressTargetEntries = listOf(entry) },
                                                    onBookmark = { viewModel.bookmarkFolderEntry(entry) },
                                                    onHideInVault = { viewModel.hideFolderInVault(entry) },
                                                    onCopy = {
                                                        onActivatePane()
                                                        viewModel.copyOrCut(entry, isCut = false)
                                                    },
                                                    onMove = {
                                                        onActivatePane()
                                                        viewModel.copyOrCut(entry, isCut = true)
                                                    },
                                                    onRename = { renamingEntry = entry },
                                                    onDelete = {
                                                        if (state.settings.confirmBeforeDelete || entry.sourceType.isRemoteNetwork) {
                                                            deletingEntry = entry
                                                        } else {
                                                            viewModel.deleteEntry(entry)
                                                        }
                                                    },
                                                    onShare = { viewModel.shareEntryExternally(entry) },
                                                    onInfo = { viewModel.showProperties(entry) }
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    val savedPos = remember(pageTarget.path) {
                                        viewModel.getScrollPosition(pageTarget.path)
                                    }
                                    val gridState = remember(pageTarget.path) {
                                        LazyGridState(
                                            firstVisibleItemIndex = savedPos.first,
                                            firstVisibleItemScrollOffset = savedPos.second
                                        )
                                    }
                                    LaunchedEffect(gridState, pageTarget.path) {
                                        snapshotFlow {
                                            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                                        }.collect { (index, offset) ->
                                            viewModel.saveScrollPosition(pageTarget.path, index, offset)
                                        }
                                    }
                                    DisposableEffect(gridState, pageTarget.path) {
                                        onDispose {
                                            viewModel.saveScrollPosition(
                                                pageTarget.path,
                                                gridState.firstVisibleItemIndex,
                                                gridState.firstVisibleItemScrollOffset
                                            )
                                        }
                                    }
                                    ModernFileGrid(
                                        gridState = gridState,
                                        entries = content.entries,
                                        sizePreset = state.activeItemSize,
                                        thumbnailVersion = state.thumbnailVersion,
                                        horizontalEdgePad = horizontalEdgePad,
                                        isSelectionMode = state.isSelectionMode,
                                        selectedIds = state.selectedIds,
                                        isVaultMode = state.isVaultMode,
                                        otherPaneTitle = otherPaneTitle,
                                        onCopyToOtherPane = onCopyToOtherPane?.let { cb ->
                                            { entry ->
                                                onActivatePane()
                                                cb(listOf(entry), false)
                                            }
                                        },
                                        onMoveToOtherPane = onCopyToOtherPane?.let { cb ->
                                            { entry ->
                                                onActivatePane()
                                                cb(listOf(entry), true)
                                            }
                                        },
                                        showExtensions = state.settings.showFileExtensions,
                                        onEnsureThumbnailCached = { viewModel.ensureRemoteThumbnailCached(it) },
                                        onClick = {
                                            onActivatePane()
                                            viewModel.openFilePreview(it)
                                        },
                                        onLongClick = {
                                            onActivatePane()
                                            viewModel.toggleSelection(it)
                                        },
                                        onOpenWith = { viewModel.showOpenWithPopup(it) },
                                        onOpenArchive = { viewModel.openArchiveViewer(it) },
                                        onExtractHere = { viewModel.extractArchiveHere(it) },
                                        onCompress = { compressTargetEntries = listOf(it) },
                                        onBookmark = { viewModel.bookmarkFolderEntry(it) },
                                        onHideInVault = { viewModel.hideFolderInVault(it) },
                                        onCopy = {
                                            onActivatePane()
                                            viewModel.copyOrCut(it, isCut = false)
                                        },
                                        onMove = {
                                            onActivatePane()
                                            viewModel.copyOrCut(it, isCut = true)
                                        },
                                        onShare = { viewModel.shareEntryExternally(it) },
                                        onRename = { renamingEntry = it },
                                        onDelete = { entry ->
                                            if (state.settings.confirmBeforeDelete || entry.sourceType.isRemoteNetwork) {
                                                deletingEntry = entry
                                            } else {
                                                viewModel.deleteEntry(entry)
                                            }
                                        },
                                        onInfo = { viewModel.showProperties(it) }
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

    // Create Folder Dialog
    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createFolder(folderName)
                        showNewFolderDialog = false
                    },
                    enabled = folderName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Create Text File Dialog
    if (showNewFileDialog) {
        var fileName by remember { mutableStateOf("note.txt") }
        var fileContent by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("New Text File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("File name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = fileContent,
                        onValueChange = { fileContent = it },
                        label = { Text("Content (optional)") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createTextFile(fileName, fileContent)
                        showNewFileDialog = false
                    },
                    enabled = fileName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Rename Dialog
    renamingEntry?.let { entry ->
        var newName by remember(entry) { mutableStateOf(entry.name) }
        val trimmedName = newName.trim()
        val isCaseInsensitiveSource = entry.sourceType == StorageSourceType.LOCAL_PATH ||
            entry.sourceType == StorageSourceType.SAF_TREE ||
            entry.sourceType == StorageSourceType.CLOUD_SAF ||
            entry.sourceType == StorageSourceType.SMB
        val currentFolderEntries = remember(state.contentState, state.isSearchActive) {
            if (state.isSearchActive) {
                emptyList()
            } else {
                (state.contentState as? BrowserContentState.Success)?.entries.orEmpty()
            }
        }
        val conflictingSibling = remember(trimmedName, currentFolderEntries, entry.id, isCaseInsensitiveSource) {
            if (trimmedName.isEmpty() || trimmedName == entry.name) {
                null
            } else {
                currentFolderEntries.firstOrNull { sibling ->
                    sibling.id != entry.id && (
                        sibling.name == trimmedName ||
                            (isCaseInsensitiveSource && sibling.name.equals(trimmedName, ignoreCase = true))
                        )
                }
            }
        }
        AlertDialog(
            onDismissRequest = { renamingEntry = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New name") },
                    singleLine = true,
                    isError = conflictingSibling != null,
                    supportingText = conflictingSibling?.let { existing ->
                        {
                            Text(
                                text = "An item named '${existing.name}' already exists in this folder.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameEntry(entry, trimmedName)
                        renamingEntry = null
                    },
                    enabled = trimmedName.isNotBlank() && trimmedName != entry.name && conflictingSibling == null
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renamingEntry = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Confirmation Dialog (Single -> Direct permanent delete on network, Move to Trash locally)
    deletingEntry?.let { entry ->
        val isRemote = entry.sourceType.isRemoteNetwork
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    if (isRemote) {
                        "Delete ${if (entry.isDirectory) "Folder" else "File"} Permanently?"
                    } else {
                        "Move ${if (entry.isDirectory) "Folder" else "File"} to Trash?"
                    }
                )
            },
            text = {
                Text(
                    if (isRemote) {
                        "Trash is not used on network servers. \"${entry.name}\" will be permanently deleted right away and cannot be restored."
                    } else {
                        "\"${entry.name}\" will be moved to Trash where you can restore it or delete it forever."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteEntry(entry)
                        deletingEntry = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_button")
                ) { Text(if (isRemote) "Delete Permanently" else "Move to Trash") }
            },
            dismissButton = {
                TextButton(onClick = { deletingEntry = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Confirmation Dialog (Multi-Select)
    if (confirmDeleteSelected) {
        val isRemote = state.sourceType.isRemoteNetwork
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    if (isRemote) {
                        "Delete ${state.selectedIds.size} Item(s) Permanently?"
                    } else {
                        "Move ${state.selectedIds.size} Item(s) to Trash?"
                    }
                )
            },
            text = {
                Text(
                    if (isRemote) {
                        "Trash is not used on network servers. All ${state.selectedIds.size} selected item(s) will be permanently deleted right away and cannot be restored."
                    } else {
                        "All selected items will be moved to Trash where you can restore them later."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSelectedEntries()
                        confirmDeleteSelected = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_selected_button")
                ) { Text(if (isRemote) "Delete Permanently" else "Move to Trash") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSelected = false }) { Text("Cancel") }
            }
        )
    }

    pendingApkInstallEvent?.let { apkEvent ->
        if (PermissionHelper.requiresUnknownSourcesSettingsScreen()) {
            AlertDialog(
                onDismissRequest = { pendingApkInstallEvent = null },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = { Text("Allow App Installs") },
                text = {
                    Text(
                        "To install \"${apkEvent.displayName}\", allow SkyFiles to install unknown apps in Android Settings."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            unknownSourcesLauncher.launch(
                                PermissionHelper.buildManageUnknownSourcesIntent(context)
                            )
                        },
                        modifier = Modifier.testTag("grant_unknown_sources_button")
                    ) {
                        Text("Open Settings")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingApkInstallEvent = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }

    if (showViewOptionsSheet) {
        ViewOptionsBottomSheet(
            activeViewMode = state.activeViewMode,
            activeItemSize = state.activeItemSize,
            activeSortBy = state.activeSortBy,
            activeSortAscending = state.activeSortAscending,
            onSelectViewMode = viewModel::setViewMode,
            onSelectItemSize = viewModel::setItemSize,
            onSelectSort = viewModel::setSort,
            onDismiss = { showViewOptionsSheet = false }
        )
    }

    if (isActivePane) {
        state.pasteConflict?.let { conflict ->
            PasteConflictDialog(
                conflict = conflict,
                onResolve = { resolution, applyToAll ->
                    viewModel.resolvePasteConflict(resolution, applyToAll)
                },
                onCancelTransfer = { viewModel.cancelPasteConflict() }
            )
        }
    }

    compressTargetEntries?.let { targets ->
        val defaultName = if (targets.size == 1) {
            targets.first().name.substringBeforeLast('.', targets.first().name).ifBlank { "Archive" }
        } else {
            "Archive_${targets.size}_items"
        }
        CompressArchiveDialog(
            itemCount = targets.size,
            defaultBaseName = defaultName,
            onCompress = { baseName, format ->
                viewModel.compressEntries(targets, baseName, format)
                compressTargetEntries = null
            },
            onDismiss = { compressTargetEntries = null }
        )
    }

    // File Previews (Loading / Image / Text / Archive / Open-With Media & PDF Popup / Properties)
    when (val preview = state.previewState) {
        is FilePreviewState.None -> Unit
        is FilePreviewState.ArchiveViewer -> {
            ArchiveViewerDialog(
                preview = preview,
                onNavigateFolder = viewModel::navigateArchiveFolder,
                onSubmitPassword = { pwd -> viewModel.openArchiveViewer(preview.entry, pwd) },
                onOpenArchiveEntry = viewModel::openArchiveEntryPreview,
                onExtractToSubfolder = { viewModel.extractArchiveToSubfolder(preview.entry, preview.password) },
                onExtractHere = { viewModel.extractArchiveHere(preview.entry, preview.password) },
                onOpenWithExternal = { viewModel.showOpenWithPopup(preview.entry) },
                onDismiss = viewModel::dismissPreview
            )
        }
        is FilePreviewState.Loading -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissPreview() },
                title = { Text("Opening ${preview.fileName}") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text("Fetching preview...")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissPreview() }) { Text("Cancel") }
                }
            )
        }
        is FilePreviewState.ImagePreview -> {
            ImageGalleryViewerDialog(
                preview = preview,
                confirmBeforeDelete = state.settings.confirmBeforeDelete,
                thumbnailVersion = state.thumbnailVersion,
                onEnsureThumbnailCached = { viewModel.ensureRemoteThumbnailCached(it) },
                onPageActive = viewModel::onImagePageActive,
                onRetryLoad = viewModel::retryImageLoad,
                onOpenWith = viewModel::showOpenWithPopup,
                onShare = viewModel::shareEntryExternally,
                onDelete = viewModel::deleteImageFromPreview,
                onShowDetails = viewModel::showProperties,
                onDismiss = viewModel::dismissPreview
            )
        }
        is FilePreviewState.OpenWithPopup -> {
            OpenWithMediaPdfPopup(
                entry = preview.entry,
                installedApps = preview.installedApps,
                isPreparingFile = preview.isPreparingFile,
                errorMessage = preview.errorMessage,
                onOpenWithApp = { targetApp ->
                    viewModel.launchEntryExternally(preview.entry, targetApp)
                },
                onPlayInAppPlayer = { viewModel.playEntryInApp(preview.entry) },
                onSetAsDefault = { pkg ->
                    if (FileUtils.isPdfFile(preview.entry.name, preview.entry.mimeType)) {
                        viewModel.setDefaultPdfApp(pkg)
                    } else {
                        viewModel.setDefaultVideoApp(pkg)
                    }
                },
                onShare = { viewModel.shareEntryExternally(preview.entry) },
                onShowDetails = { viewModel.showProperties(preview.entry) },
                onCancelPrepare = viewModel::cancelPreviewPreparation,
                onDismiss = { viewModel.dismissPreview() }
            )
        }
        is FilePreviewState.TextContent -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissPreview() },
                title = { Text(preview.entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                text = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = preview.text.ifEmpty { "(Empty file)" },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.showOpenWithPopup(preview.entry) }) {
                        Text("Open With")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissPreview() }) { Text("Close") }
                }
            )
        }
        is FilePreviewState.Properties -> {
            val e = preview.entry
            val stats = preview.sizeStats
            AlertDialog(
                onDismissRequest = { viewModel.dismissPreview() },
                title = { Text(if (e.isDirectory) "Folder Details" else "File Details") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailRow("Name", e.name)
                        DetailRow("Type", if (e.isDirectory) "Folder" else e.mimeType)
                        SizeDetailRow(
                            label = "Size",
                            totalBytes = stats.totalBytes,
                            isComplete = stats.isComplete
                        )
                        if (e.isDirectory) {
                            val contentsText = buildString {
                                append("${stats.fileCount} files, ${stats.subfolderCount} subfolders")
                                if (!stats.isComplete) append(" (calculating...)")
                            }
                            DetailRow("Contains", contentsText)
                        }
                        DetailRow("Modified", FileUtils.formatDate(e.lastModifiedMs))
                        DetailRow("Location", e.path)
                        DetailRow("Hidden", if (e.isHidden) "Yes" else "No")
                        stats.errorMessage?.let { warn ->
                            Text(
                                text = warn,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                dismissButton = if (!e.isDirectory) {
                    {
                        TextButton(onClick = { viewModel.showOpenWithPopup(e) }) {
                            Text("Open With")
                        }
                    }
                } else null,
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissPreview() }) { Text("Done") }
                }
            )
        }
        is FilePreviewState.MultiProperties -> {
            val entries = preview.entries
            val stats = preview.sizeStats
            val folderCount = entries.count { it.isDirectory }
            val fileCount = entries.count { !it.isDirectory }
            AlertDialog(
                onDismissRequest = { viewModel.dismissPreview() },
                title = { Text("Selected Items Details") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailRow("Selected", "${entries.size} ($fileCount files, $folderCount folders)")
                        if (folderCount > 0) {
                            val contentsText = buildString {
                                append("${stats.fileCount} files, ${stats.subfolderCount} subfolders")
                                if (!stats.isComplete) append(" (calculating...)")
                            }
                            DetailRow("Total Contents", contentsText)
                        }
                        SizeDetailRow(
                            label = "Total Size",
                            totalBytes = stats.totalBytes,
                            isComplete = stats.isComplete
                        )
                        stats.errorMessage?.let { warn ->
                            Text(
                                text = warn,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissPreview() }) { Text("Done") }
                }
            )
        }
    }
}


@Composable
private fun SizeDetailRow(
    label: String,
    totalBytes: Long,
    isComplete: Boolean
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val formatted = FileUtils.formatBytes(totalBytes)
            val exactBytes = remember(totalBytes) {
                java.text.NumberFormat.getIntegerInstance().format(totalBytes)
            }
            val sizeText = if (totalBytes > 0L) "$formatted ($exactBytes bytes)" else formatted
            Text(
                text = if (isComplete) sizeText else "$sizeText • Calculating...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!isComplete) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SearchResultsPane(
    searchProgress: com.example.data.SearchProgressState,
    includeSubfolders: Boolean,
    activeViewMode: ViewMode,
    activeItemSize: ItemSizePreset,
    thumbnailVersion: Int,
    isSelectionMode: Boolean,
    selectedIds: Set<String>,
    isVaultMode: Boolean,
    otherPaneTitle: String? = null,
    showExtensions: Boolean,
    confirmBeforeDelete: Boolean,
    scrollAnimationStyle: ScrollAnimationStyle = ScrollAnimationStyle.SILK_FADE,
    animationSpeedScale: Float = 1f,
    onEnsureThumbnailCached: (FileEntry) -> Unit,
    onClick: (FileEntry) -> Unit,
    onLongClick: (FileEntry) -> Unit,
    onCopyToOtherPane: ((FileEntry) -> Unit)? = null,
    onMoveToOtherPane: ((FileEntry) -> Unit)? = null,
    onOpenWith: (FileEntry) -> Unit,
    onOpenArchive: (FileEntry) -> Unit,
    onExtractHere: (FileEntry) -> Unit,
    onCompress: (FileEntry) -> Unit,
    onBookmark: (FileEntry) -> Unit,
    onHideInVault: (FileEntry) -> Unit,
    onCopy: (FileEntry) -> Unit,
    onMove: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onRename: (FileEntry) -> Unit,
    onDelete: (FileEntry) -> Unit,
    onInfo: (FileEntry) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("browser_search_results_pane")) {
        if (searchProgress.isSearching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        val statusText = if (searchProgress.isSearching) {
            "Searching • ${searchProgress.scannedDirs} folders scanned • ${searchProgress.results.size} match(es)"
        } else {
            val scopeLabel = if (includeSubfolders) "across ${searchProgress.scannedDirs} folder(s)" else "in current folder"
            "${searchProgress.results.size} match(es) $scopeLabel"
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        if (searchProgress.results.isEmpty() && !searchProgress.isSearching) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SearchOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "No matching files found",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Try different keywords, enable Subfolders, or switch category filters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val horizontalEdgePad = if (maxWidth >= 600.dp) 20.dp else 12.dp
                if (activeViewMode == ViewMode.LIST) {
                    val searchListState = rememberLazyListState()
                    val searchDirectionHolder = rememberScrollDirectionHolder(searchListState)
                    LazyColumn(
                        state = searchListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("search_results_list"),
                        contentPadding = PaddingValues(
                            start = horizontalEdgePad,
                            end = horizontalEdgePad,
                            top = 4.dp,
                            bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(searchProgress.results, key = { _, item -> item.entry.id }) { index, item ->
                            val entry = item.entry
                            Box(
                                modifier = Modifier.animateScrollItem(
                                    style = scrollAnimationStyle,
                                    itemKey = entry.id,
                                    index = index,
                                    directionHolder = searchDirectionHolder,
                                    speedScale = animationSpeedScale
                                )
                            ) {
                                FileListRow(
                                    entry = entry,
                                    sizePreset = activeItemSize,
                                    thumbnailVersion = thumbnailVersion,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = entry.id in selectedIds,
                                    isVaultMode = isVaultMode,
                                    otherPaneTitle = otherPaneTitle,
                                    showExtensions = showExtensions,
                                    relativeFolderPath = item.relativeFolderPath,
                                    onEnsureThumbnailCached = { onEnsureThumbnailCached(entry) },
                                    onClick = { onClick(entry) },
                                    onLongClick = { onLongClick(entry) },
                                    onCopyToOtherPane = onCopyToOtherPane?.let { cb -> { cb(entry) } },
                                    onMoveToOtherPane = onMoveToOtherPane?.let { cb -> { cb(entry) } },
                                    onOpenWith = { onOpenWith(entry) },
                                    onOpenArchive = { onOpenArchive(entry) },
                                    onExtractHere = { onExtractHere(entry) },
                                    onCompress = { onCompress(entry) },
                                    onBookmark = { onBookmark(entry) },
                                    onHideInVault = { onHideInVault(entry) },
                                    onCopy = { onCopy(entry) },
                                    onMove = { onMove(entry) },
                                    onRename = { onRename(entry) },
                                    onDelete = { onDelete(entry) },
                                    onShare = { onShare(entry) },
                                    onInfo = { onInfo(entry) }
                                )
                            }
                        }
                    }
                } else {
                    val entries = remember(searchProgress.results) { searchProgress.results.map { it.entry } }
                    val relMap = remember(searchProgress.results) {
                        searchProgress.results.associate { it.entry.id to it.relativeFolderPath }
                    }
                    ModernFileGrid(
                        entries = entries,
                        sizePreset = activeItemSize,
                        thumbnailVersion = thumbnailVersion,
                        horizontalEdgePad = horizontalEdgePad,
                        isSelectionMode = isSelectionMode,
                        selectedIds = selectedIds,
                        isVaultMode = isVaultMode,
                        otherPaneTitle = otherPaneTitle,
                        onCopyToOtherPane = onCopyToOtherPane,
                        onMoveToOtherPane = onMoveToOtherPane,
                        showExtensions = showExtensions,
                        relativePathsById = relMap,
                        onEnsureThumbnailCached = onEnsureThumbnailCached,
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onOpenWith = onOpenWith,
                        onOpenArchive = onOpenArchive,
                        onExtractHere = onExtractHere,
                        onCompress = onCompress,
                        onBookmark = onBookmark,
                        onHideInVault = onHideInVault,
                        onCopy = onCopy,
                        onMove = onMove,
                        onShare = onShare,
                        onRename = onRename,
                        onDelete = onDelete,
                        onInfo = onInfo
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    entry: FileEntry,
    sizePreset: ItemSizePreset,
    thumbnailVersion: Int,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isVaultMode: Boolean,
    otherPaneTitle: String? = null,
    showExtensions: Boolean,
    relativeFolderPath: String? = null,
    onEnsureThumbnailCached: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    onOpenWith: () -> Unit,
    onOpenArchive: () -> Unit = {},
    onExtractHere: () -> Unit = {},
    onCompress: () -> Unit = {},
    onBookmark: () -> Unit,
    onHideInVault: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    val iconSize = when (sizePreset) {
        ItemSizePreset.SMALL -> 42.dp
        ItemSizePreset.NORMAL -> 50.dp
        ItemSizePreset.LARGE -> 64.dp
        ItemSizePreset.EXTRA_LARGE -> 84.dp
    }
    val verticalPad = when (sizePreset) {
        ItemSizePreset.SMALL -> 6.dp
        ItemSizePreset.NORMAL -> 8.dp
        ItemSizePreset.LARGE -> 11.dp
        ItemSizePreset.EXTRA_LARGE -> 13.dp
    }
    val titleStyle = when (sizePreset) {
        ItemSizePreset.SMALL -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
        ItemSizePreset.NORMAL -> MaterialTheme.typography.titleSmall
        ItemSizePreset.LARGE -> MaterialTheme.typography.titleMedium
        ItemSizePreset.EXTRA_LARGE -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
    }
    val metaStyle = when (sizePreset) {
        ItemSizePreset.SMALL -> MaterialTheme.typography.labelSmall
        ItemSizePreset.NORMAL -> MaterialTheme.typography.labelMedium
        ItemSizePreset.LARGE -> MaterialTheme.typography.bodySmall
        ItemSizePreset.EXTRA_LARGE -> MaterialTheme.typography.bodyMedium
    }

    val rowShape = RoundedCornerShape(14.dp)
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
    } else {
        Color.Transparent
    }

    Surface(
        shape = rowShape,
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .let { mod ->
                if (isSelected) mod.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), rowShape)
                else mod
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("file_row_${entry.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = verticalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            FileEntryLeadingVisual(
                entry = entry,
                size = iconSize,
                thumbnailVersion = thumbnailVersion,
                onEnsureThumbnailCached = onEnsureThumbnailCached
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = FileUtils.displayName(entry, showExtensions),
                    style = titleStyle,
                    color = if (entry.isHidden) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val baseMeta = if (entry.isDirectory) {
                    val countPart = entry.childCount?.let { "$it items • " } ?: ""
                    "$countPart${FileUtils.formatDate(entry.lastModifiedMs)}"
                } else {
                    "${FileUtils.formatBytes(entry.sizeBytes)} • ${FileUtils.formatDate(entry.lastModifiedMs)}"
                }
                val meta = if (!relativeFolderPath.isNullOrEmpty()) "$relativeFolderPath • $baseMeta" else baseMeta
                Text(
                    text = meta,
                    style = metaStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode) {
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (menuOpen) {
                        FileActionsBottomSheet(
                            entry = entry,
                            isVaultMode = isVaultMode,
                            otherPaneTitle = otherPaneTitle,
                            onCopyToOtherPane = onCopyToOtherPane,
                            onMoveToOtherPane = onMoveToOtherPane,
                            onOpenWith = {
                                menuOpen = false
                                onOpenWith()
                            },
                            onOpenArchive = {
                                menuOpen = false
                                onOpenArchive()
                            },
                            onExtractHere = {
                                menuOpen = false
                                onExtractHere()
                            },
                            onCompress = {
                                menuOpen = false
                                onCompress()
                            },
                            onCopy = {
                                menuOpen = false
                                onCopy()
                            },
                            onMove = {
                                menuOpen = false
                                onMove()
                            },
                            onShare = {
                                menuOpen = false
                                onShare()
                            },
                            onRename = {
                                menuOpen = false
                                onRename()
                            },
                            onDetails = {
                                menuOpen = false
                                onInfo()
                            },
                            onBookmark = {
                                menuOpen = false
                                onBookmark()
                            },
                            onHideInVault = {
                                menuOpen = false
                                onHideInVault()
                            },
                            onDelete = {
                                menuOpen = false
                                onDelete()
                            },
                            onDismiss = { menuOpen = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactViewModeSelector(
    activeViewMode: ViewMode,
    onSelect: (ViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val outerShape = RoundedCornerShape(13.dp)
    val innerShape = RoundedCornerShape(10.dp)
    val pillOffset by animateDpAsState(
        targetValue = if (activeViewMode == ViewMode.LIST) 0.dp else 44.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "view_mode_pill"
    )
    Box(
        modifier = modifier.height(48.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(94.dp)
                .height(36.dp)
                .clip(outerShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    shape = outerShape
                )
                .padding(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(44.dp)
                    .fillMaxHeight()
                    .clip(innerShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(innerShape)
                    .clickable { onSelect(ViewMode.LIST) }
                    .testTag("view_mode_list_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ViewList,
                    contentDescription = stringResource(R.string.cd_list_view),
                    tint = if (activeViewMode == ViewMode.LIST) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(innerShape)
                    .clickable { onSelect(ViewMode.GRID) }
                    .testTag("view_mode_grid_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = stringResource(R.string.cd_grid_view),
                    tint = if (activeViewMode == ViewMode.GRID) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun sourceBadgeLabel(type: StorageSourceType): String = when (type) {
    StorageSourceType.LOCAL_PATH -> "Local Storage"
    StorageSourceType.SAF_TREE -> "Mounted Storage (SAF)"
    StorageSourceType.CLOUD_SAF -> "Cloud Drive (SAF)"
    StorageSourceType.SMB -> "SMB / Samba Network"
    StorageSourceType.WEBDAV -> "WebDAV Server"
    StorageSourceType.CLOUD_WEBDAV -> "Cloud WebDAV"
    StorageSourceType.FTP -> "FTP / FTPS Server"
    StorageSourceType.SFTP -> "SFTP (SSH) Server"
}
