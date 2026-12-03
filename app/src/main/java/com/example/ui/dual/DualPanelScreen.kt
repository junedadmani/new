package com.example.ui.dual

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.model.BookmarkShortcut
import com.example.model.ClipboardBatch
import com.example.model.FileEntry
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import com.example.ui.browser.FileBrowserScreen
import com.example.ui.browser.FileBrowserViewModel

/**
 * Solid Explorer–style 2-pane file browser:
 * - Portrait (< 600dp): Two independent full-screen locations in a HorizontalPager.
 *   Sliding left smoothly opens the second location; sliding right returns to the first.
 * - Tablet / Unfolded (>= 600dp): Both full-featured file browsers side-by-side.
 */
@Composable
fun DualPanelScreen(
    repository: SkyFilesRepository,
    settingsRepository: SettingsRepository,
    initialPrimary: DualPanelSource,
    initialPaneIndex: Int = 0,
    localVolumes: List<LocalStorageVolume>,
    cloudSafVolumes: List<LocalStorageVolume>,
    networkConnections: List<NetworkConnection>,
    bookmarks: List<BookmarkShortcut>,
    drawerSelectedSource: DualPanelSource? = null,
    drawerRequestNonce: Int = 0,
    switchPaneNonce: Int = 0,
    onActivePaneSourceChanged: (DualPanelSource) -> Unit = {},
    onOpenMenu: () -> Unit,
    onGoHome: () -> Unit,
    onOpenInAppPlayer: (android.net.Uri, FileEntry) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    val (storages, favorites) = remember(localVolumes, cloudSafVolumes, networkConnections, bookmarks) {
        buildAvailableDualPanelSources(
            localVolumes = localVolumes,
            cloudSafVolumes = cloudSafVolumes,
            networkConnections = networkConnections,
            bookmarks = bookmarks
        )
    }

    val internalStorageSource = remember(storages, initialPrimary) {
        storages.firstOrNull { it.kind == DualDiskKind.LOCAL_INTERNAL } ?: initialPrimary
    }
    var pane1Source by remember(internalStorageSource) { mutableStateOf(internalStorageSource) }
    LaunchedEffect(internalStorageSource) {
        pane1Source = internalStorageSource
    }
    val initialSecond = remember(internalStorageSource) {
        pickInitialDualPanelSources(
            storages = storages,
            favorites = favorites,
            preferredPrimary = internalStorageSource
        ).second ?: internalStorageSource
    }
    var pane2Source by remember(internalStorageSource) { mutableStateOf(initialSecond) }
    var pane2LockedByUser by remember(internalStorageSource) { mutableStateOf(false) }

    LaunchedEffect(storages, favorites, internalStorageSource) {
        if (!pane2LockedByUser && pane2Source.isSameTargetAs(pane1Source)) {
            val distinctSecond = pickInitialDualPanelSources(
                storages = storages,
                favorites = favorites,
                preferredPrimary = pane1Source
            ).second
            if (distinctSecond != null && !distinctSecond.isSameTargetAs(pane1Source)) {
                pane2Source = distinctSecond
            }
        }
    }

    val startPage = initialPaneIndex.coerceIn(0, 1)
    val pagerState = rememberPagerState(initialPage = startPage, pageCount = { 2 })
    var activePane by remember(internalStorageSource, startPage) { mutableIntStateOf(startPage) }
    var pickerForPane by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(drawerRequestNonce) {
        if (drawerRequestNonce > 0 && drawerSelectedSource != null) {
            pane2Source = drawerSelectedSource
            pane2LockedByUser = true
            activePane = 1
        }
    }

    LaunchedEffect(switchPaneNonce) {
        if (switchPaneNonce > 0) {
            val targetPane = if (activePane == 0) 1 else 0
            activePane = targetPane
            if (pagerState.currentPage != targetPane) {
                pagerState.animateScrollToPage(targetPane)
            }
        }
    }

    LaunchedEffect(activePane, pane1Source, pane2Source) {
        onActivePaneSourceChanged(if (activePane == 0) pane1Source else pane2Source)
    }

    val vm1: FileBrowserViewModel = viewModel(
        key = "solid_pane1_${pane1Source.id}_${pane1Source.sourceType.name}_${pane1Source.rootPath}_${pane1Source.connectionId ?: -1L}",
        factory = FileBrowserViewModel.Factory(
            context = context,
            repository = repository,
            settingsRepository = settingsRepository,
            rootTitle = pane1Source.title,
            rootPath = pane1Source.rootPath,
            sourceType = pane1Source.sourceType,
            connectionId = pane1Source.connectionId,
            isVaultMode = false
        )
    )

    val vm2: FileBrowserViewModel = viewModel(
        key = "solid_pane2_${pane2Source.id}_${pane2Source.sourceType.name}_${pane2Source.rootPath}_${pane2Source.connectionId ?: -1L}",
        factory = FileBrowserViewModel.Factory(
            context = context,
            repository = repository,
            settingsRepository = settingsRepository,
            rootTitle = pane2Source.title,
            rootPath = pane2Source.rootPath,
            sourceType = pane2Source.sourceType,
            connectionId = pane2Source.connectionId,
            isVaultMode = false
        )
    )

    fun copyOrMoveToOtherPane(
        entries: List<FileEntry>,
        isCut: Boolean,
        sourceVm: FileBrowserViewModel,
        destVm: FileBrowserViewModel,
        destTitle: String
    ) {
        if (entries.isEmpty()) return
        val destState = destVm.uiState.value
        val destPath = destState.currentPath
        if (destState.sourceType == StorageSourceType.SMB && destPath.isBlank()) {
            sourceVm.postTemporaryMessage("Open a share inside $destTitle first")
            return
        }
        repository.setClipboard(ClipboardBatch(entries = entries, isCut = isCut))
        repository.startPasteClipboard(
            destSourceType = destState.sourceType,
            destDirPath = destPath,
            destConnectionId = destState.connectionId
        )
        sourceVm.clearSelection()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isSideBySide = maxWidth >= 600.dp
        if (isSideBySide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    FileBrowserScreen(
                        viewModel = vm1,
                        isActivePane = activePane == 0,
                        paneIndex = 0,
                        totalPanes = 2,
                        otherPaneTitle = pane2Source.title,
                        onActivatePane = { activePane = 0 },
                        onPickPaneLocation = null,
                        onCopyToOtherPane = { entries, move ->
                            copyOrMoveToOtherPane(entries, move, vm1, vm2, pane2Source.title)
                        },
                        onOpenMenu = onOpenMenu,
                        onGoHome = onGoHome,
                        onOpenInAppPlayer = onOpenInAppPlayer,
                        onExitBrowser = onBack
                    )
                }

                VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    FileBrowserScreen(
                        viewModel = vm2,
                        isActivePane = activePane == 1,
                        paneIndex = 1,
                        totalPanes = 2,
                        otherPaneTitle = pane1Source.title,
                        onActivatePane = { activePane = 1 },
                        onPickPaneLocation = {
                            activePane = 1
                            pickerForPane = 1
                        },
                        onCopyToOtherPane = { entries, move ->
                            copyOrMoveToOtherPane(entries, move, vm2, vm1, pane1Source.title)
                        },
                        onOpenMenu = onOpenMenu,
                        onGoHome = onGoHome,
                        onOpenInAppPlayer = onOpenInAppPlayer,
                        onExitBrowser = onBack
                    )
                }
            }
        } else {
            LaunchedEffect(pagerState.currentPage) {
                activePane = pagerState.currentPage
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("solid_dual_pager")
            ) { page ->
                if (page == 0) {
                    FileBrowserScreen(
                        viewModel = vm1,
                        isActivePane = activePane == 0,
                        paneIndex = 0,
                        totalPanes = 2,
                        otherPaneTitle = pane2Source.title,
                        onActivatePane = { activePane = 0 },
                        onPickPaneLocation = null,
                        onCopyToOtherPane = { entries, move ->
                            copyOrMoveToOtherPane(entries, move, vm1, vm2, pane2Source.title)
                        },
                        onOpenMenu = onOpenMenu,
                        onGoHome = onGoHome,
                        onOpenInAppPlayer = onOpenInAppPlayer,
                        onExitBrowser = onBack
                    )
                } else {
                    FileBrowserScreen(
                        viewModel = vm2,
                        isActivePane = activePane == 1,
                        paneIndex = 1,
                        totalPanes = 2,
                        otherPaneTitle = pane1Source.title,
                        onActivatePane = { activePane = 1 },
                        onPickPaneLocation = {
                            activePane = 1
                            pickerForPane = 1
                        },
                        onCopyToOtherPane = { entries, move ->
                            copyOrMoveToOtherPane(entries, move, vm2, vm1, pane1Source.title)
                        },
                        onOpenMenu = onOpenMenu,
                        onGoHome = onGoHome,
                        onOpenInAppPlayer = onOpenInAppPlayer,
                        onExitBrowser = onBack
                    )
                }
            }
        }
    }

    pickerForPane?.let { targetIndex ->
        DualPanelDiskPickerSheet(
            paneNumber = targetIndex + 1,
            currentSource = if (targetIndex == 0) pane1Source else pane2Source,
            storages = storages,
            favorites = favorites,
            onSelect = { selected ->
                if (targetIndex == 0) {
                    pane1Source = selected
                    activePane = 0
                } else {
                    pane2Source = selected
                    pane2LockedByUser = true
                    activePane = 1
                }
            },
            onDismiss = { pickerForPane = null }
        )
    }
}
