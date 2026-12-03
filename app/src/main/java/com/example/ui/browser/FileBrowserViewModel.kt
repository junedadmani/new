package com.example.ui.browser

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ArchiveEngine
import com.example.data.ArchiveEntryInfo
import com.example.data.ArchiveFormat
import com.example.data.ArchiveInspection
import com.example.data.ArchivePasswordRequiredException
import com.example.data.ExternalAppLauncher
import com.example.data.FileSearchEngine
import com.example.data.FileUtils
import com.example.data.IncomingShareBatch
import com.example.data.IncomingShareHelper
import com.example.data.InstalledAppTarget
import com.example.data.SearchCategory
import com.example.data.SearchProgressState
import com.example.data.SelectionSizeStats
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.data.TransferControl
import com.example.model.AppSettings
import com.example.model.ClipboardBatch
import com.example.model.ConflictResolution
import com.example.model.FileEntry
import com.example.model.ItemSizePreset
import com.example.model.PasteConflictPrompt
import com.example.model.SortBy
import com.example.model.StorageSourceType
import com.example.model.TransferProgress
import com.example.model.VaultFolder
import com.example.model.ViewMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class PathBreadcrumb(
    val title: String,
    val path: String
)

sealed interface BrowserContentState {
    data object Loading : BrowserContentState
    data class Success(val entries: List<FileEntry>) : BrowserContentState
    data class Error(val message: String) : BrowserContentState
}

sealed interface FilePreviewState {
    data object None : FilePreviewState
    data class Loading(val fileName: String) : FilePreviewState
    data class TextContent(val entry: FileEntry, val text: String) : FilePreviewState
    data class ImagePreview(
        val images: List<FileEntry>,
        val initialIndex: Int,
        val resolvedModels: Map<String, Any> = emptyMap(),
        val loadingIds: Set<String> = emptySet(),
        val failedMessages: Map<String, String> = emptyMap()
    ) : FilePreviewState
    data class OpenWithPopup(
        val entry: FileEntry,
        val installedApps: List<InstalledAppTarget>,
        val isPreparingFile: Boolean = false,
        val errorMessage: String? = null
    ) : FilePreviewState
    data class ArchiveViewer(
        val entry: FileEntry,
        val localArchiveFile: File? = null,
        val inspection: ArchiveInspection? = null,
        val currentArchiveFolder: String = "",
        val password: String? = null,
        val requiresPassword: Boolean = false,
        val isLoading: Boolean = true,
        val errorMessage: String? = null
    ) : FilePreviewState
    data class Properties(
        val entry: FileEntry,
        val sizeStats: SelectionSizeStats = SelectionSizeStats(
            totalBytes = if (entry.isDirectory) 0L else entry.sizeBytes.coerceAtLeast(0L),
            fileCount = if (entry.isDirectory) 0 else 1,
            subfolderCount = 0,
            isComplete = !entry.isDirectory
        )
    ) : FilePreviewState
    data class MultiProperties(
        val entries: List<FileEntry>,
        val sizeStats: SelectionSizeStats = SelectionSizeStats(
            totalBytes = entries.sumOf { if (it.isDirectory) 0L else it.sizeBytes.coerceAtLeast(0L) },
            fileCount = entries.count { !it.isDirectory },
            subfolderCount = 0,
            isComplete = entries.none { it.isDirectory }
        )
    ) : FilePreviewState
}

sealed interface ExternalLaunchEvent {
    data class ViewUri(
        val uri: Uri,
        val mimeType: String,
        val displayName: String,
        val targetApp: InstalledAppTarget?
    ) : ExternalLaunchEvent

    data class ShareUri(
        val uri: Uri,
        val mimeType: String,
        val displayName: String
    ) : ExternalLaunchEvent

    data class ShareUris(
        val uris: List<Uri>,
        val mimeType: String,
        val title: String
    ) : ExternalLaunchEvent

    data class PlayInAppMedia(
        val uri: Uri,
        val entry: FileEntry
    ) : ExternalLaunchEvent
}

data class FileBrowserUiState(
    val rootTitle: String = "",
    val sourceType: StorageSourceType = StorageSourceType.LOCAL_PATH,
    val connectionId: Long? = null,
    val isVaultMode: Boolean = false,
    val breadcrumbs: List<PathBreadcrumb> = emptyList(),
    val isNavigatingForward: Boolean = true,
    val contentState: BrowserContentState = BrowserContentState.Loading,
    val settings: AppSettings = AppSettings(),
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val searchCategory: SearchCategory = SearchCategory.ALL,
    val searchIncludeSubfolders: Boolean = true,
    val searchProgress: SearchProgressState = SearchProgressState(),
    val viewModeOverride: ViewMode? = null,
    val itemSizeOverride: ItemSizePreset? = null,
    val sortByOverride: SortBy? = null,
    val sortAscendingOverride: Boolean? = null,
    val selectedIds: Set<String> = emptySet(),
    val isCurrentBookmarked: Boolean = false,
    val clipboard: ClipboardBatch? = null,
    val pendingShare: IncomingShareBatch? = null,
    val transferProgress: TransferProgress? = null,
    val pasteConflict: PasteConflictPrompt? = null,
    val isRefreshing: Boolean = false,
    val previewState: FilePreviewState = FilePreviewState.None,
    val snackbarMessage: String? = null,
    val thumbnailVersion: Int = 0
) {
    val activeViewMode: ViewMode get() = viewModeOverride ?: settings.defaultViewMode
    val activeItemSize: ItemSizePreset get() = itemSizeOverride ?: settings.defaultItemSize
    val activeSortBy: SortBy get() = sortByOverride ?: settings.defaultSortBy
    val activeSortAscending: Boolean get() = sortAscendingOverride ?: settings.sortAscending
    val currentPath: String get() = breadcrumbs.lastOrNull()?.path.orEmpty()
    val currentTitle: String get() = breadcrumbs.lastOrNull()?.title ?: rootTitle
    val canNavigateUp: Boolean get() = breadcrumbs.size > 1
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

class FileBrowserViewModel(
    private val appContext: Context,
    private val repository: SkyFilesRepository,
    private val settingsRepository: SettingsRepository,
    private val rootTitle: String,
    private val rootPath: String,
    private val sourceType: StorageSourceType,
    private val connectionId: Long?,
    private val isVaultMode: Boolean
) : ViewModel() {

    private val rawEntries = MutableStateFlow<Pair<String, Result<List<FileEntry>>>?>(null)
    private val cachedEntriesByPath = MutableStateFlow<Map<String, List<FileEntry>>>(emptyMap())
    private var directoryLoadJob: Job? = null
    private val isLoading = MutableStateFlow(true)
    private val isPullRefreshing = MutableStateFlow(false)
    private val breadcrumbs = MutableStateFlow(listOf(PathBreadcrumb(rootTitle, rootPath)))
    private val isNavigatingForward = MutableStateFlow(true)
    private val searchQuery = MutableStateFlow("")
    private val isSearchActive = MutableStateFlow(false)
    private val searchCategory = MutableStateFlow(SearchCategory.ALL)
    private val searchIncludeSubfolders = MutableStateFlow(true)
    private val searchProgress = MutableStateFlow(SearchProgressState())
    private val viewModeOverride = MutableStateFlow<ViewMode?>(null)
    private val itemSizeOverride = MutableStateFlow<ItemSizePreset?>(null)
    private val sortByOverride = MutableStateFlow<SortBy?>(null)
    private val sortAscendingOverride = MutableStateFlow<Boolean?>(null)
    private val selectedIds = MutableStateFlow<Set<String>>(emptySet())
    private val isBookmarked = MutableStateFlow(false)
    private val previewState = MutableStateFlow<FilePreviewState>(FilePreviewState.None)
    private val imageLoadJobs = mutableMapOf<String, Job>()
    private var activePreviewPrepareJob: Job? = null
    private var activePreviewPrepareControl: TransferControl? = null
    private val thumbnailSemaphore = Semaphore(permits = 2)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val _externalLaunchEvents = MutableSharedFlow<ExternalLaunchEvent>(extraBufferCapacity = 4)
    val externalLaunchEvents: SharedFlow<ExternalLaunchEvent> = _externalLaunchEvents.asSharedFlow()
    private val scrollPositionsByPath = mutableMapOf<String, Pair<Int, Int>>()

    fun getScrollPosition(path: String): Pair<Int, Int> = scrollPositionsByPath[path] ?: (0 to 0)

    fun saveScrollPosition(path: String, index: Int, offset: Int) {
        scrollPositionsByPath[path] = index to offset
    }

    private data class FilterControls(
        val settings: AppSettings,
        val query: String,
        val searchActive: Boolean,
        val viewMode: ViewMode?,
        val itemSize: ItemSizePreset?,
        val sortBy: SortBy?,
        val sortAsc: Boolean?,
        val vaultFolders: List<VaultFolder>
    )

    private val controlsFlow = combine(
        settingsRepository.settingsFlow,
        combine(searchQuery, isSearchActive) { q, a -> q to a },
        combine(viewModeOverride, itemSizeOverride) { v, s -> v to s },
        combine(sortByOverride, sortAscendingOverride) { s, a -> s to a },
        repository.vaultFoldersFlow
    ) { settings, searchPair, viewPair, sortPair, vaultList ->
        FilterControls(
            settings = settings,
            query = searchPair.first,
            searchActive = searchPair.second,
            viewMode = viewPair.first,
            itemSize = viewPair.second,
            sortBy = sortPair.first,
            sortAsc = sortPair.second,
            vaultFolders = vaultList
        )
    }

    private val contentFlow = combine(
        isLoading,
        rawEntries,
        breadcrumbs,
        controlsFlow
    ) { loading, rawPair, crumbs, ctrl ->
        val activePath = crumbs.lastOrNull()?.path
        val matchingResult = rawPair?.takeIf { it.first == activePath }?.second
            ?: activePath?.let { path -> cachedEntriesByPath.value[path]?.let { Result.success(it) } }
        val content = when {
            loading && matchingResult == null -> BrowserContentState.Loading
            matchingResult == null -> BrowserContentState.Loading
            matchingResult.isFailure -> BrowserContentState.Error(
                matchingResult.exceptionOrNull()?.message ?: "Failed to load directory."
            )
            else -> {
                val rawList = matchingResult.getOrDefault(emptyList())
                val vaultHiddenPaths = if (isVaultMode) {
                    emptySet()
                } else {
                    ctrl.vaultFolders
                        .filter { it.sourceType == sourceType && it.connectionId == connectionId }
                        .map { it.targetPath }
                        .toSet()
                }
                val visible = rawList.filterNot { entry ->
                    if (!entry.isDirectory || vaultHiddenPaths.isEmpty()) return@filterNot false
                    val keyPath = entry.uriString.takeIf {
                        entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF
                    } ?: entry.path
                    keyPath in vaultHiddenPaths
                }
                val list = FileUtils.filterAndSort(
                    entries = visible,
                    settings = ctrl.settings,
                    searchQuery = "",
                    sortByOverride = ctrl.sortBy,
                    sortAscendingOverride = ctrl.sortAsc
                )
                BrowserContentState.Success(list)
            }
        }
        content to ctrl
    }

    private data class NavExtras(
        val crumbs: List<PathBreadcrumb>,
        val forward: Boolean,
        val bookmarked: Boolean,
        val selected: Set<String>
    )

    private val navExtrasFlow = combine(
        breadcrumbs,
        isNavigatingForward,
        isBookmarked,
        selectedIds
    ) { crumbs, forward, bookmarked, selected ->
        NavExtras(crumbs, forward, bookmarked, selected)
    }

    private data class OverlayExtras(
        val clipboard: ClipboardBatch?,
        val pendingShare: IncomingShareBatch?,
        val transferProgress: TransferProgress?,
        val pasteConflict: PasteConflictPrompt?,
        val preview: FilePreviewState,
        val snackbar: String?
    )

    private val overlayExtrasFlow = combine(
        repository.clipboardFlow,
        repository.pendingShareFlow,
        repository.transferProgressFlow,
        repository.activeConflictFlow,
        combine(previewState, snackbarMessage) { p, s -> p to s }
    ) { c, ps, tp, conflict, (p, s) ->
        OverlayExtras(c, ps, tp, conflict, p, s)
    }

    private val searchExtrasFlow = combine(
        searchCategory,
        searchIncludeSubfolders,
        searchProgress
    ) { cat, sub, prog ->
        Triple(cat, sub, prog)
    }

    private val _thumbnailVersion = MutableStateFlow(0)

    val uiState: StateFlow<FileBrowserUiState> = combine(
        contentFlow,
        navExtrasFlow,
        overlayExtrasFlow,
        searchExtrasFlow,
        combine(isPullRefreshing, _thumbnailVersion) { r, t -> r to t }
    ) { (content, ctrl), nav, extras, (cat, includeSub, prog), (refreshing, thumbVer) ->
        FileBrowserUiState(
            rootTitle = rootTitle,
            sourceType = sourceType,
            connectionId = connectionId,
            isVaultMode = isVaultMode,
            breadcrumbs = nav.crumbs,
            isNavigatingForward = nav.forward,
            contentState = content,
            settings = ctrl.settings,
            searchQuery = ctrl.query,
            isSearchActive = ctrl.searchActive,
            searchCategory = cat,
            searchIncludeSubfolders = includeSub,
            searchProgress = prog,
            viewModeOverride = ctrl.viewMode,
            itemSizeOverride = ctrl.itemSize,
            sortByOverride = ctrl.sortBy,
            sortAscendingOverride = ctrl.sortAsc,
            selectedIds = nav.selected,
            isCurrentBookmarked = nav.bookmarked,
            clipboard = extras.clipboard,
            pendingShare = extras.pendingShare,
            transferProgress = extras.transferProgress,
            pasteConflict = extras.pasteConflict,
            isRefreshing = refreshing,
            previewState = extras.preview,
            snackbarMessage = extras.snackbar,
            thumbnailVersion = thumbVer
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = FileBrowserUiState(
            rootTitle = rootTitle,
            sourceType = sourceType,
            connectionId = connectionId,
            isVaultMode = isVaultMode,
            breadcrumbs = listOf(PathBreadcrumb(rootTitle, rootPath))
        )
    )

    private data class SearchRequest(
        val query: String,
        val active: Boolean,
        val category: SearchCategory,
        val includeSubfolders: Boolean,
        val currentPath: String,
        val settings: AppSettings,
        val vaultFolders: List<VaultFolder>
    )

    init {
        loadCurrentDirectory()
        viewModelScope.launch {
            repository.transferEvents.collect { event ->
                snackbarMessage.value = event.message
                loadCurrentDirectory()
            }
        }
        viewModelScope.launch {
            combine(
                searchQuery,
                isSearchActive,
                searchCategory,
                searchIncludeSubfolders,
                combine(breadcrumbs, settingsRepository.settingsFlow, repository.vaultFoldersFlow) { b, s, v ->
                    Triple(b, s, v)
                }
            ) { query, active, category, includeSubfolders, (crumbs, settings, vaultList) ->
                SearchRequest(
                    query = query,
                    active = active,
                    category = category,
                    includeSubfolders = includeSubfolders,
                    currentPath = crumbs.lastOrNull()?.path.orEmpty(),
                    settings = settings,
                    vaultFolders = vaultList
                )
            }.collectLatest { req ->
                if (!req.active || (req.query.isBlank() && req.category == SearchCategory.ALL)) {
                    searchProgress.value = SearchProgressState()
                    return@collectLatest
                }
                val vaultHiddenPaths = if (isVaultMode) {
                    emptySet()
                } else {
                    req.vaultFolders
                        .filter { it.sourceType == sourceType && it.connectionId == connectionId }
                        .map { it.targetPath }
                        .toSet()
                }
                val seedEntries = rawEntries.value?.takeIf { it.first == req.currentPath }?.second?.getOrNull()
                    ?: cachedEntriesByPath.value[req.currentPath]

                if (!req.includeSubfolders) {
                    val visibleSeed = seedEntries.orEmpty().filterNot { entry ->
                        if (!entry.isDirectory || vaultHiddenPaths.isEmpty()) return@filterNot false
                        val keyPath = entry.uriString.takeIf {
                            entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF
                        } ?: entry.path
                        keyPath in vaultHiddenPaths
                    }
                    val filtered = FileSearchEngine.filterSingleFolder(
                        entries = visibleSeed,
                        rawQuery = req.query,
                        category = req.category,
                        settings = req.settings
                    )
                    searchProgress.value = SearchProgressState(
                        results = filtered,
                        isSearching = false,
                        scannedDirs = 1,
                        scannedItems = visibleSeed.size
                    )
                    return@collectLatest
                }

                if (req.query.isNotBlank()) {
                    delay(180L)
                }
                FileSearchEngine.searchRecursiveFlow(
                    rootPath = req.currentPath,
                    sourceType = sourceType,
                    connectionId = connectionId,
                    rawQuery = req.query,
                    category = req.category,
                    settings = req.settings,
                    vaultHiddenPaths = vaultHiddenPaths,
                    isVaultMode = isVaultMode,
                    seedCurrentEntries = seedEntries,
                    listDirectory = repository::listDirectory
                ).collect { progressState ->
                    searchProgress.value = progressState
                }
            }
        }
    }

    fun loadCurrentDirectory() {
        val current = breadcrumbs.value.lastOrNull() ?: return
        val targetPath = current.path
        selectedIds.value = emptySet()
        directoryLoadJob?.cancel()

        val cached = cachedEntriesByPath.value[targetPath]
        if (cached != null) {
            rawEntries.value = targetPath to Result.success(cached)
            isLoading.value = false
        } else {
            rawEntries.value = null
            isLoading.value = true
        }

        directoryLoadJob = viewModelScope.launch {
            val bookmarked = repository.isBookmarked(targetPath, sourceType, connectionId)
            if (breadcrumbs.value.lastOrNull()?.path == targetPath) {
                isBookmarked.value = bookmarked
            }
            val result = repository.listDirectory(sourceType, targetPath, connectionId)
            result.onSuccess { list ->
                cachedEntriesByPath.value = cachedEntriesByPath.value + (targetPath to list)
            }
            if (breadcrumbs.value.lastOrNull()?.path == targetPath) {
                rawEntries.value = targetPath to result
                isLoading.value = false
            }
        }
    }

    fun refreshCurrentDirectory() {
        val current = breadcrumbs.value.lastOrNull() ?: return
        val targetPath = current.path
        if (isPullRefreshing.value) return
        viewModelScope.launch {
            isPullRefreshing.value = true
            val bookmarked = repository.isBookmarked(targetPath, sourceType, connectionId)
            if (breadcrumbs.value.lastOrNull()?.path == targetPath) {
                isBookmarked.value = bookmarked
            }
            val result = repository.listDirectory(sourceType, targetPath, connectionId)
            result.onSuccess { list ->
                cachedEntriesByPath.value = cachedEntriesByPath.value + (targetPath to list)
            }
            if (breadcrumbs.value.lastOrNull()?.path == targetPath) {
                val existing = rawEntries.value?.takeIf { it.first == targetPath }?.second
                if (result.isSuccess || existing == null || existing.isFailure) {
                    rawEntries.value = targetPath to result
                } else {
                    snackbarMessage.value = result.exceptionOrNull()?.message ?: "Refresh failed"
                }
            }
            isPullRefreshing.value = false
        }
    }

    fun openFolder(entry: FileEntry) {
        if (!entry.isDirectory) return
        val nextPath = entry.uriString.takeIf {
            sourceType == StorageSourceType.SAF_TREE || sourceType == StorageSourceType.CLOUD_SAF
        } ?: entry.path
        if (breadcrumbs.value.lastOrNull()?.path == nextPath) return

        val currentCrumbs = breadcrumbs.value
        val activeParentPath = currentCrumbs.lastOrNull()?.path
        val targetBreadcrumbs = if (
            isSearchActive.value &&
            sourceType == StorageSourceType.LOCAL_PATH &&
            activeParentPath != null &&
            nextPath.startsWith(activeParentPath.trimEnd('/') + "/")
        ) {
            val relSegments = nextPath.removePrefix(activeParentPath.trimEnd('/') + "/")
                .split('/')
                .filter { it.isNotBlank() }
            var acc = activeParentPath.trimEnd('/')
            currentCrumbs + relSegments.map { seg ->
                acc = "$acc/$seg"
                PathBreadcrumb(seg, acc)
            }
        } else {
            currentCrumbs + PathBreadcrumb(entry.name, nextPath)
        }

        directoryLoadJob?.cancel()
        val cached = cachedEntriesByPath.value[nextPath]
        if (cached != null) {
            searchQuery.value = ""
            searchCategory.value = SearchCategory.ALL
            isSearchActive.value = false
            selectedIds.value = emptySet()
            isNavigatingForward.value = true
            rawEntries.value = nextPath to Result.success(cached)
            isLoading.value = false
            breadcrumbs.value = targetBreadcrumbs
            directoryLoadJob = viewModelScope.launch {
                val bookmarked = repository.isBookmarked(nextPath, sourceType, connectionId)
                if (breadcrumbs.value.lastOrNull()?.path == nextPath) {
                    isBookmarked.value = bookmarked
                }
                val result = repository.listDirectory(sourceType, nextPath, connectionId)
                result.onSuccess { list ->
                    cachedEntriesByPath.value = cachedEntriesByPath.value + (nextPath to list)
                }
                if (breadcrumbs.value.lastOrNull()?.path == nextPath) {
                    rawEntries.value = nextPath to result
                    isLoading.value = false
                }
            }
            return
        }

        directoryLoadJob = viewModelScope.launch {
            val listDeferred = async { repository.listDirectory(sourceType, nextPath, connectionId) }
            val quickResult = withTimeoutOrNull(90L) { listDeferred.await() }

            searchQuery.value = ""
            searchCategory.value = SearchCategory.ALL
            isSearchActive.value = false
            selectedIds.value = emptySet()
            isNavigatingForward.value = true

            if (quickResult != null) {
                quickResult.onSuccess { list ->
                    cachedEntriesByPath.value = cachedEntriesByPath.value + (nextPath to list)
                }
                rawEntries.value = nextPath to quickResult
                isLoading.value = false
                breadcrumbs.value = targetBreadcrumbs
                val bookmarked = repository.isBookmarked(nextPath, sourceType, connectionId)
                if (breadcrumbs.value.lastOrNull()?.path == nextPath) {
                    isBookmarked.value = bookmarked
                }
            } else {
                rawEntries.value = null
                isLoading.value = true
                breadcrumbs.value = targetBreadcrumbs
                val bookmarked = repository.isBookmarked(nextPath, sourceType, connectionId)
                if (breadcrumbs.value.lastOrNull()?.path == nextPath) {
                    isBookmarked.value = bookmarked
                }
                val result = listDeferred.await()
                result.onSuccess { list ->
                    cachedEntriesByPath.value = cachedEntriesByPath.value + (nextPath to list)
                }
                if (breadcrumbs.value.lastOrNull()?.path == nextPath) {
                    rawEntries.value = nextPath to result
                    isLoading.value = false
                }
            }
        }
    }

    fun navigateToBreadcrumb(index: Int) {
        if (index < 0 || index >= breadcrumbs.value.size - 1) return
        isNavigatingForward.value = false
        selectedIds.value = emptySet()
        breadcrumbs.value = breadcrumbs.value.take(index + 1)
        loadCurrentDirectory()
    }

    fun navigateUp(): Boolean {
        if (breadcrumbs.value.size <= 1) return false
        isNavigatingForward.value = false
        selectedIds.value = emptySet()
        breadcrumbs.value = breadcrumbs.value.dropLast(1)
        loadCurrentDirectory()
        return true
    }

    fun setSearchActive(active: Boolean) {
        isSearchActive.value = active
        if (!active) {
            searchQuery.value = ""
            searchCategory.value = SearchCategory.ALL
        }
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun updateSearchCategory(category: SearchCategory) {
        searchCategory.value = category
    }

    fun toggleSearchIncludeSubfolders() {
        searchIncludeSubfolders.value = !searchIncludeSubfolders.value
    }

    private fun activeDisplayedEntries(): List<FileEntry> {
        val st = uiState.value
        return if (st.isSearchActive && (st.searchQuery.isNotBlank() || st.searchCategory != SearchCategory.ALL)) {
            st.searchProgress.results.map { it.entry }
        } else {
            (st.contentState as? BrowserContentState.Success)?.entries.orEmpty()
        }
    }

    fun setViewMode(mode: ViewMode) {
        viewModeOverride.value = mode
        viewModelScope.launch {
            settingsRepository.setDefaultViewMode(mode)
        }
    }

    fun setItemSize(size: ItemSizePreset) {
        itemSizeOverride.value = size
        viewModelScope.launch {
            settingsRepository.setDefaultItemSize(size)
        }
    }

    fun setSort(sortBy: SortBy, ascending: Boolean) {
        sortByOverride.value = sortBy
        sortAscendingOverride.value = ascending
        viewModelScope.launch {
            settingsRepository.setDefaultSortBy(sortBy)
            settingsRepository.setSortAscending(ascending)
        }
    }

    fun toggleSelectAll() {
        val currentEntries = activeDisplayedEntries()
        if (currentEntries.isEmpty()) return
        val allIds = currentEntries.map { it.id }.toSet()
        selectedIds.value = if (selectedIds.value.size == allIds.size) emptySet() else allIds
    }

    fun toggleSelection(entry: FileEntry) {
        val cur = selectedIds.value
        selectedIds.value = if (entry.id in cur) cur - entry.id else cur + entry.id
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun hideFolderInVault(entry: FileEntry) {
        if (!entry.isDirectory) return
        viewModelScope.launch {
            val hidden = repository.hideFolderInVault(entry)
            snackbarMessage.value = if (hidden) {
                "'${entry.name}' moved to Hidden Vault"
            } else {
                "'${entry.name}' is already in Hidden Vault"
            }
        }
    }

    fun hideSelectedFoldersInVault() {
        val currentEntries = activeDisplayedEntries()
        val selectedDirs = currentEntries.filter { it.id in selectedIds.value && it.isDirectory }
        if (selectedDirs.isEmpty()) {
            snackbarMessage.value = "Select one or more folders to hide in Vault"
            return
        }
        viewModelScope.launch {
            var count = 0
            selectedDirs.forEach { dir ->
                if (repository.hideFolderInVault(dir)) count++
            }
            selectedIds.value = emptySet()
            snackbarMessage.value = "Hidden $count folder(s) in Vault"
        }
    }

    private fun pruneDeletedEntriesFromUiAndCache(deletedIds: Set<String>, deletedPaths: List<String>) {
        if (deletedIds.isEmpty() && deletedPaths.isEmpty()) return
        val normalizedDeletedDirs = deletedPaths
            .map { it.trimEnd('/') }
            .filter { it.isNotEmpty() }

        cachedEntriesByPath.value = cachedEntriesByPath.value.mapNotNull { (dirPath, list) ->
            val normDir = dirPath.trimEnd('/')
            val isDeletedSubtree = normalizedDeletedDirs.any { del ->
                normDir == del || normDir.startsWith("$del/")
            }
            if (isDeletedSubtree) {
                null
            } else {
                dirPath to list.filterNot { it.id in deletedIds }
            }
        }.toMap()

        rawEntries.value?.let { (path, res) ->
            res.getOrNull()?.let { list ->
                rawEntries.value = path to Result.success(list.filterNot { it.id in deletedIds })
            }
        }

        val currentSearch = searchProgress.value
        if (currentSearch.results.any { it.entry.id in deletedIds }) {
            searchProgress.value = currentSearch.copy(
                results = currentSearch.results.filterNot { it.entry.id in deletedIds }
            )
        }
    }

    fun deleteSelectedEntries() {
        val currentEntries = activeDisplayedEntries()
        val targets = currentEntries.filter { it.id in selectedIds.value }
        if (targets.isEmpty()) return
        val parentPath = breadcrumbs.value.lastOrNull()?.path
        val hasRemote = targets.any { it.sourceType.isRemoteNetwork }
        viewModelScope.launch {
            if (hasRemote) {
                snackbarMessage.value = "Deleting ${targets.size} item(s)..."
            }
            var movedToTrash = 0
            var deletedRemote = 0
            val succeededEntries = mutableListOf<FileEntry>()
            var lastErr: String? = null
            targets.forEach { entry ->
                val op = if (entry.sourceType.isRemoteNetwork) {
                    repository.deleteEntry(entry).onSuccess {
                        deletedRemote++
                        succeededEntries.add(entry)
                    }
                } else {
                    repository.moveToTrash(entry, parentPath).onSuccess {
                        movedToTrash++
                        succeededEntries.add(entry)
                    }
                }
                op.onFailure { lastErr = it.message }
            }
            selectedIds.value = emptySet()
            if (succeededEntries.isNotEmpty()) {
                pruneDeletedEntriesFromUiAndCache(
                    deletedIds = succeededEntries.map { it.id }.toSet(),
                    deletedPaths = succeededEntries.filter { it.isDirectory }.map { it.path }
                )
            }
            val totalOk = movedToTrash + deletedRemote
            snackbarMessage.value = when {
                totalOk > 0 && lastErr == null -> if (deletedRemote > 0 && movedToTrash == 0) {
                    "Deleted $deletedRemote item(s)"
                } else {
                    "Moved $totalOk item(s) to Trash"
                }
                totalOk > 0 -> "Completed $totalOk item(s) ($lastErr)"
                else -> lastErr ?: "Delete failed"
            }
            loadCurrentDirectory()
        }
    }

    fun toggleBookmarkCurrentFolder() {
        val current = breadcrumbs.value.lastOrNull() ?: return
        viewModelScope.launch {
            val subtitle = if (sourceType == StorageSourceType.LOCAL_PATH) current.path else rootTitle
            val added = repository.toggleBookmark(
                title = current.title,
                subtitle = subtitle,
                targetPath = current.path,
                uriString = if (sourceType == StorageSourceType.SAF_TREE || sourceType == StorageSourceType.CLOUD_SAF) current.path else null,
                sourceType = sourceType,
                connectionId = connectionId
            )
            isBookmarked.value = added
            snackbarMessage.value = if (added) {
                "Pinned '${current.title}' to Favorites"
            } else {
                "Removed '${current.title}' from Favorites"
            }
        }
    }

    fun bookmarkFolderEntry(entry: FileEntry) {
        if (!entry.isDirectory) return
        viewModelScope.launch {
            val targetPath = entry.uriString.takeIf {
                entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF
            } ?: entry.path
            val added = repository.toggleBookmark(
                title = entry.name,
                subtitle = rootTitle,
                targetPath = targetPath,
                uriString = entry.uriString,
                sourceType = entry.sourceType,
                connectionId = entry.connectionId
            )
            snackbarMessage.value = if (added) "Pinned '${entry.name}' to Favorites" else "Removed '${entry.name}' from Favorites"
        }
    }

    fun createFolder(name: String) {
        val current = breadcrumbs.value.lastOrNull() ?: return
        viewModelScope.launch {
            repository.createDirectory(sourceType, current.path, name, connectionId)
                .onSuccess {
                    snackbarMessage.value = "Created folder '$name'"
                    loadCurrentDirectory()
                }
                .onFailure { snackbarMessage.value = it.message ?: "Failed to create folder" }
        }
    }

    fun createTextFile(name: String, content: String) {
        val current = breadcrumbs.value.lastOrNull() ?: return
        viewModelScope.launch {
            repository.createTextFile(sourceType, current.path, name, content, connectionId)
                .onSuccess {
                    snackbarMessage.value = "Created file '$name'"
                    loadCurrentDirectory()
                }
                .onFailure { snackbarMessage.value = it.message ?: "Failed to create file" }
        }
    }

    fun renameEntry(entry: FileEntry, newName: String) {
        val parentPath = breadcrumbs.value.lastOrNull()?.path
        val trimmed = newName.trim()
        viewModelScope.launch {
            repository.renameEntry(entry, trimmed, parentPath)
                .onSuccess {
                    snackbarMessage.value = "Renamed to '$trimmed'"
                    loadCurrentDirectory()
                }
                .onFailure { snackbarMessage.value = it.message ?: "Rename failed" }
        }
    }

    fun deleteEntry(entry: FileEntry) {
        val parentPath = breadcrumbs.value.lastOrNull()?.path
        val isRemote = entry.sourceType.isRemoteNetwork
        viewModelScope.launch {
            if (isRemote && entry.isDirectory) {
                snackbarMessage.value = "Deleting '${entry.name}'..."
            }
            val result = if (isRemote) {
                repository.deleteEntry(entry)
            } else {
                repository.moveToTrash(entry, parentPath)
            }
            result
                .onSuccess {
                    pruneDeletedEntriesFromUiAndCache(
                        deletedIds = setOf(entry.id),
                        deletedPaths = if (entry.isDirectory) listOf(entry.path) else emptyList()
                    )
                    snackbarMessage.value = if (isRemote) {
                        "Deleted '${entry.name}'"
                    } else {
                        "Moved '${entry.name}' to Trash"
                    }
                    loadCurrentDirectory()
                }
                .onFailure {
                    snackbarMessage.value = it.message ?: if (isRemote) "Delete failed" else "Could not move to Trash"
                }
        }
    }

    fun deleteImageFromPreview(entry: FileEntry) {
        val gallery = previewState.value as? FilePreviewState.ImagePreview
        if (gallery != null) {
            val oldIndex = gallery.images.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
            val remaining = gallery.images.filterNot { it.id == entry.id }
            if (remaining.isEmpty()) {
                dismissPreview()
            } else {
                val nextIndex = oldIndex.coerceAtMost(remaining.lastIndex)
                previewState.value = gallery.copy(
                    images = remaining,
                    initialIndex = nextIndex,
                    resolvedModels = gallery.resolvedModels - entry.id,
                    loadingIds = gallery.loadingIds - entry.id,
                    failedMessages = gallery.failedMessages - entry.id
                )
                onImagePageActive(nextIndex)
            }
        }
        val parentPath = breadcrumbs.value.lastOrNull()?.path
        val isRemote = entry.sourceType.isRemoteNetwork
        viewModelScope.launch {
            val result = if (isRemote) {
                repository.deleteEntry(entry)
            } else {
                repository.moveToTrash(entry, parentPath)
            }
            result
                .onSuccess {
                    pruneDeletedEntriesFromUiAndCache(
                        deletedIds = setOf(entry.id),
                        deletedPaths = emptyList()
                    )
                    snackbarMessage.value = if (isRemote) {
                        "Deleted '${entry.name}'"
                    } else {
                        "Moved '${entry.name}' to Trash"
                    }
                    loadCurrentDirectory()
                }
                .onFailure {
                    snackbarMessage.value = it.message ?: if (isRemote) {
                        "Could not delete '${entry.name}'"
                    } else {
                        "Could not move '${entry.name}' to Trash"
                    }
                }
        }
    }

    fun copyOrCut(entry: FileEntry, isCut: Boolean) {
        repository.setClipboard(ClipboardBatch(listOf(entry), isCut))
        snackbarMessage.value = if (isCut) {
            "Ready to move '${entry.name}' — navigate to any folder or server and tap Paste"
        } else {
            "Copied '${entry.name}' — navigate to any folder or server and tap Paste"
        }
    }

    fun copyOrCutSelected(isCut: Boolean) {
        val currentEntries = activeDisplayedEntries()
        val targets = currentEntries.filter { it.id in selectedIds.value }
        if (targets.isEmpty()) return
        repository.setClipboard(ClipboardBatch(targets, isCut))
        selectedIds.value = emptySet()
        snackbarMessage.value = if (isCut) {
            "Cut ${targets.size} item(s) — navigate to destination and tap Paste"
        } else {
            "Copied ${targets.size} item(s) — navigate to destination and tap Paste"
        }
    }

    fun clearClipboard() {
        repository.clearClipboard()
    }

    fun pasteClipboardHere() {
        if (repository.clipboardFlow.value == null) return
        val destPath = breadcrumbs.value.lastOrNull()?.path ?: return
        if (sourceType == StorageSourceType.SMB && destPath.isBlank()) {
            snackbarMessage.value = "Open a share inside $rootTitle first"
            return
        }
        selectedIds.value = emptySet()
        repository.startPasteClipboard(
            destSourceType = sourceType,
            destDirPath = destPath,
            destConnectionId = connectionId
        )
    }

    fun resolvePasteConflict(resolution: ConflictResolution, applyToAll: Boolean) {
        repository.resolveActiveConflict(resolution, applyToAll)
    }

    fun cancelPasteConflict() {
        repository.cancelActiveConflict()
    }

    fun savePendingShareHere() {
        val batch = repository.pendingShareFlow.value ?: return
        val destPath = breadcrumbs.value.lastOrNull()?.path ?: return
        repository.startSaveSharedItems(
            batch = batch,
            destSourceType = sourceType,
            destDirPath = destPath,
            destConnectionId = connectionId
        )
    }

    fun clearPendingShare() {
        repository.clearPendingShare()
    }

    fun cancelTransfer() {
        repository.cancelActiveTransfer()
    }

    fun importPickedUri(uri: Uri) {
        val current = breadcrumbs.value.lastOrNull() ?: return
        val item = IncomingShareHelper.resolveUriMeta(appContext, uri)
        repository.startSaveSharedItems(
            batch = IncomingShareBatch(items = listOf(item)),
            destSourceType = sourceType,
            destDirPath = current.path,
            destConnectionId = connectionId
        )
    }

    fun openFilePreview(entry: FileEntry) {
        if (selectedIds.value.isNotEmpty()) {
            toggleSelection(entry)
            return
        }
        if (entry.isDirectory) {
            openFolder(entry)
            return
        }
        cancelPreviewPreparationOnly()
        val control = TransferControl()
        activePreviewPrepareControl = control
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                when {
                    entry.isImage -> {
                        openImageGallery(entry)
                    }
                    ArchiveEngine.isSupportedArchive(entry.name) -> {
                        openArchiveViewer(entry)
                    }
                    FileUtils.isVideoFile(entry.name, entry.mimeType) ||
                        FileUtils.isAudioFile(entry.name, entry.mimeType) -> {
                        val defPkg = uiState.value.settings.defaultVideoAppPackage
                        if (defPkg == "internal_player") {
                            playEntryInApp(entry)
                            return@launch
                        } else if (defPkg.isNotBlank()) {
                            val apps = ExternalAppLauncher.queryInstalledAppsForEntry(appContext, entry)
                            val target = apps.firstOrNull { it.packageName == defPkg }
                            if (target != null) {
                                launchEntryExternally(entry, target)
                                return@launch
                            }
                        }
                        showOpenWithPopup(entry)
                    }
                    FileUtils.isPdfFile(entry.name, entry.mimeType) -> {
                        val defPkg = uiState.value.settings.defaultPdfAppPackage
                        if (defPkg.isNotBlank()) {
                            val apps = ExternalAppLauncher.queryInstalledAppsForEntry(appContext, entry)
                            val target = apps.firstOrNull { it.packageName == defPkg }
                            if (target != null) {
                                launchEntryExternally(entry, target)
                                return@launch
                            }
                        }
                        showOpenWithPopup(entry)
                    }
                    FileUtils.isTextPreviewable(entry.name, entry.mimeType) -> {
                        previewState.value = FilePreviewState.Loading(entry.name)
                        if (entry.sourceType == StorageSourceType.LOCAL_PATH ||
                            entry.sourceType == StorageSourceType.SAF_TREE ||
                            entry.sourceType == StorageSourceType.CLOUD_SAF
                        ) {
                            repository.localEngine.readTextPreview(entry)
                                .onSuccess { text -> previewState.value = FilePreviewState.TextContent(entry, text) }
                                .onFailure {
                                    previewState.value = FilePreviewState.None
                                    snackbarMessage.value = it.message ?: "Could not read file"
                                }
                        } else {
                            repository.downloadRemoteToCache(entry, control = control)
                                .onSuccess { cached ->
                                    val text = runCatching { cached.readText().take(128 * 1024) }.getOrDefault("")
                                    previewState.value = FilePreviewState.TextContent(entry, text)
                                }
                                .onFailure { err ->
                                    previewState.value = FilePreviewState.None
                                    if (err !is CancellationException && !control.isCancelled.get()) {
                                        snackbarMessage.value = err.message ?: "Could not download file"
                                    }
                                }
                        }
                    }
                    else -> {
                        showOpenWithPopup(entry)
                    }
                }
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    fun openArchiveViewer(entry: FileEntry, password: String? = null) {
        if (entry.isDirectory || !ArchiveEngine.isSupportedArchive(entry.name)) return
        cancelPreviewPreparationOnly()
        val control = TransferControl()
        activePreviewPrepareControl = control
        val prevViewer = previewState.value as? FilePreviewState.ArchiveViewer
        val cachedLocal = prevViewer?.takeIf { it.entry.id == entry.id }?.localArchiveFile
        previewState.value = FilePreviewState.ArchiveViewer(
            entry = entry,
            localArchiveFile = cachedLocal,
            password = password,
            isLoading = true
        )
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                val res = if (cachedLocal != null && cachedLocal.exists()) {
                    ArchiveEngine.inspectArchive(cachedLocal, password).map { cachedLocal to it }
                } else {
                    repository.inspectArchiveEntry(entry, password, control)
                }
                res.onSuccess { (localFile, inspection) ->
                    previewState.value = FilePreviewState.ArchiveViewer(
                        entry = entry,
                        localArchiveFile = localFile,
                        inspection = inspection,
                        currentArchiveFolder = "",
                        password = password,
                        requiresPassword = false,
                        isLoading = false,
                        errorMessage = null
                    )
                }.onFailure { err ->
                    if (err is CancellationException || control.isCancelled.get()) return@onFailure
                    val needsPwd = err is ArchivePasswordRequiredException ||
                        err.message?.contains("password", ignoreCase = true) == true
                    previewState.value = FilePreviewState.ArchiveViewer(
                        entry = entry,
                        localArchiveFile = cachedLocal,
                        inspection = null,
                        password = password,
                        requiresPassword = needsPwd,
                        isLoading = false,
                        errorMessage = if (needsPwd && password != null) {
                            "Incorrect password. Try again."
                        } else if (!needsPwd) {
                            err.message ?: "Could not open archive"
                        } else {
                            null
                        }
                    )
                }
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    fun navigateArchiveFolder(folderPath: String) {
        val viewer = previewState.value as? FilePreviewState.ArchiveViewer ?: return
        previewState.value = viewer.copy(currentArchiveFolder = folderPath)
    }

    fun openArchiveEntryPreview(archiveEntryInfo: ArchiveEntryInfo) {
        if (archiveEntryInfo.isDirectory) return
        val viewer = previewState.value as? FilePreviewState.ArchiveViewer ?: return
        val localArchive = viewer.localArchiveFile ?: return
        val archivePassword = viewer.password
        previewState.value = FilePreviewState.Loading(archiveEntryInfo.name)
        viewModelScope.launch {
            repository.extractArchiveSingleEntryToCache(
                archiveLocalFile = localArchive,
                entryFullPath = archiveEntryInfo.fullPath,
                entryName = archiveEntryInfo.name,
                password = archivePassword
            ).onSuccess { extractedFile ->
                val inferredMime = FileUtils.inferMimeType(archiveEntryInfo.name, false)
                val tempEntry = FileEntry(
                    id = "archive_entry_${extractedFile.absolutePath}",
                    name = archiveEntryInfo.name,
                    path = extractedFile.absolutePath,
                    isDirectory = false,
                    sizeBytes = extractedFile.length(),
                    lastModifiedMs = extractedFile.lastModified(),
                    mimeType = inferredMime,
                    isHidden = false,
                    isImage = FileUtils.isImageFile(archiveEntryInfo.name, inferredMime),
                    sourceType = StorageSourceType.LOCAL_PATH
                )
                when {
                    tempEntry.isImage -> {
                        previewState.value = FilePreviewState.ImagePreview(
                            images = listOf(tempEntry),
                            initialIndex = 0,
                            resolvedModels = mapOf(tempEntry.id to extractedFile)
                        )
                    }
                    FileUtils.isTextPreviewable(tempEntry.name, tempEntry.mimeType) -> {
                        val text = runCatching { extractedFile.readText().take(128 * 1024) }.getOrDefault("")
                        previewState.value = FilePreviewState.TextContent(tempEntry, text)
                    }
                    else -> {
                        showOpenWithPopup(tempEntry)
                    }
                }
            }.onFailure { err ->
                previewState.value = viewer
                snackbarMessage.value = err.message ?: "Could not open '${archiveEntryInfo.name}'"
            }
        }
    }

    fun extractArchiveHere(entry: FileEntry, password: String? = null) {
        val destPath = breadcrumbs.value.lastOrNull()?.path ?: return
        if (previewState.value is FilePreviewState.ArchiveViewer) {
            previewState.value = FilePreviewState.None
        }
        repository.startExtractArchive(
            archiveEntry = entry,
            destSourceType = sourceType,
            destDirPath = destPath,
            destConnectionId = connectionId,
            extractIntoSubfolder = false,
            password = password
        )
    }

    fun extractArchiveToSubfolder(entry: FileEntry, password: String? = null) {
        val destPath = breadcrumbs.value.lastOrNull()?.path ?: return
        if (previewState.value is FilePreviewState.ArchiveViewer) {
            previewState.value = FilePreviewState.None
        }
        repository.startExtractArchive(
            archiveEntry = entry,
            destSourceType = sourceType,
            destDirPath = destPath,
            destConnectionId = connectionId,
            extractIntoSubfolder = true,
            password = password
        )
    }

    fun compressEntries(entries: List<FileEntry>, archiveBaseName: String, format: ArchiveFormat) {
        val destPath = breadcrumbs.value.lastOrNull()?.path ?: return
        selectedIds.value = emptySet()
        repository.startCompressEntries(
            entries = entries,
            archiveBaseName = archiveBaseName,
            format = format,
            destSourceType = sourceType,
            destDirPath = destPath,
            destConnectionId = connectionId
        )
    }

    fun showOpenWithPopup(entry: FileEntry) {
        if (entry.isDirectory) return
        val apps = ExternalAppLauncher.queryInstalledAppsForEntry(appContext, entry)
        previewState.value = FilePreviewState.OpenWithPopup(
            entry = entry,
            installedApps = apps,
            isPreparingFile = false,
            errorMessage = null
        )
    }

    fun launchEntryExternally(entry: FileEntry, targetApp: InstalledAppTarget?) {
        cancelPreviewPreparationOnly()
        val currentPopup = previewState.value as? FilePreviewState.OpenWithPopup
        val mime = ExternalAppLauncher.effectiveMimeType(entry)
        val isMedia = FileUtils.isVideoFile(entry.name, entry.mimeType) || FileUtils.isAudioFile(entry.name, entry.mimeType)
        val control = TransferControl()
        activePreviewPrepareControl = control
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                if (entry.sourceType == StorageSourceType.SMB && entry.connectionId != null && isMedia) {
                    val streamUrl = repository.getMediaStreamUrl(entry)
                    if (streamUrl != null && !control.isCancelled.get()) {
                        previewState.value = FilePreviewState.None
                        _externalLaunchEvents.emit(
                            ExternalLaunchEvent.ViewUri(
                                uri = Uri.parse(streamUrl),
                                mimeType = mime,
                                displayName = entry.name,
                                targetApp = targetApp
                            )
                        )
                        return@launch
                    }
                }
                resolveUriForEntry(entry, showLoadingInPopup = currentPopup, control = control)
                    .onSuccess { uri ->
                        if (control.isCancelled.get()) return@onSuccess
                        previewState.value = FilePreviewState.None
                        _externalLaunchEvents.emit(
                            ExternalLaunchEvent.ViewUri(
                                uri = uri,
                                mimeType = mime,
                                displayName = entry.name,
                                targetApp = targetApp
                            )
                        )
                    }
                    .onFailure { err ->
                        val cancelled = err is CancellationException || control.isCancelled.get()
                        if (!cancelled) {
                            val msg = err.message ?: "Could not open ${entry.name}"
                            val latestPopup = previewState.value as? FilePreviewState.OpenWithPopup ?: currentPopup
                            if (latestPopup != null) {
                                previewState.value = latestPopup.copy(
                                    isPreparingFile = false,
                                    errorMessage = msg
                                )
                            }
                            snackbarMessage.value = msg
                        } else if (previewState.value is FilePreviewState.Loading) {
                            previewState.value = FilePreviewState.None
                        }
                    }
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    fun playEntryInApp(entry: FileEntry) {
        cancelPreviewPreparationOnly()
        val currentPopup = previewState.value as? FilePreviewState.OpenWithPopup
        val control = TransferControl()
        activePreviewPrepareControl = control
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                if (entry.sourceType == StorageSourceType.SMB && entry.connectionId != null) {
                    val streamUrl = repository.getMediaStreamUrl(entry)
                    if (streamUrl != null && !control.isCancelled.get()) {
                        previewState.value = FilePreviewState.None
                        _externalLaunchEvents.emit(
                            ExternalLaunchEvent.PlayInAppMedia(
                                uri = Uri.parse(streamUrl),
                                entry = entry
                            )
                        )
                        return@launch
                    }
                }
                resolveUriForEntry(entry, showLoadingInPopup = currentPopup, control = control)
                    .onSuccess { uri ->
                        if (control.isCancelled.get()) return@onSuccess
                        previewState.value = FilePreviewState.None
                        _externalLaunchEvents.emit(
                            ExternalLaunchEvent.PlayInAppMedia(
                                uri = uri,
                                entry = entry
                            )
                        )
                    }
                    .onFailure { err ->
                        val cancelled = err is CancellationException || control.isCancelled.get()
                        if (!cancelled) {
                            val msg = err.message ?: "Could not play ${entry.name}"
                            val latestPopup = previewState.value as? FilePreviewState.OpenWithPopup ?: currentPopup
                            if (latestPopup != null) {
                                previewState.value = latestPopup.copy(
                                    isPreparingFile = false,
                                    errorMessage = msg
                                )
                            }
                            snackbarMessage.value = msg
                        } else if (previewState.value is FilePreviewState.Loading) {
                            previewState.value = FilePreviewState.None
                        }
                    }
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    fun setDefaultVideoApp(pkg: String) {
        viewModelScope.launch {
            settingsRepository.setDefaultVideoAppPackage(pkg)
        }
    }

    fun setDefaultPdfApp(pkg: String) {
        viewModelScope.launch {
            settingsRepository.setDefaultPdfAppPackage(pkg)
        }
    }

    fun shareEntryExternally(entry: FileEntry) {
        if (entry.isDirectory) return
        cancelPreviewPreparationOnly()
        val currentPopup = previewState.value as? FilePreviewState.OpenWithPopup
        val mime = ExternalAppLauncher.effectiveMimeType(entry)
        val control = TransferControl()
        activePreviewPrepareControl = control
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                resolveUriForEntry(entry, showLoadingInPopup = currentPopup, control = control)
                    .onSuccess { uri ->
                        if (control.isCancelled.get()) return@onSuccess
                        if (currentPopup != null) {
                            previewState.value = FilePreviewState.None
                        }
                        _externalLaunchEvents.emit(
                            ExternalLaunchEvent.ShareUri(
                                uri = uri,
                                mimeType = mime,
                                displayName = entry.name
                            )
                        )
                    }
                    .onFailure { err ->
                        val cancelled = err is CancellationException || control.isCancelled.get()
                        if (!cancelled) {
                            val msg = err.message ?: "Could not prepare ${entry.name} for sharing"
                            val latestPopup = previewState.value as? FilePreviewState.OpenWithPopup ?: currentPopup
                            if (latestPopup != null) {
                                previewState.value = latestPopup.copy(
                                    isPreparingFile = false,
                                    errorMessage = msg
                                )
                            }
                            snackbarMessage.value = msg
                        } else if (previewState.value is FilePreviewState.Loading) {
                            previewState.value = FilePreviewState.None
                        }
                    }
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    fun shareSelectedEntries() {
        val currentEntries = activeDisplayedEntries()
        val selected = currentEntries.filter { it.id in selectedIds.value }
        val files = selected.filter { !it.isDirectory }
        if (files.isEmpty()) {
            snackbarMessage.value = "Select one or more files to share"
            return
        }
        val skippedFolders = selected.size - files.size
        val title = if (files.size == 1) files.first().name else "${files.size} files"
        val hasRemote = files.any {
            it.sourceType != StorageSourceType.LOCAL_PATH &&
                it.sourceType != StorageSourceType.SAF_TREE &&
                it.sourceType != StorageSourceType.CLOUD_SAF
        }
        cancelPreviewPreparationOnly()
        val control = TransferControl()
        activePreviewPrepareControl = control
        activePreviewPrepareJob = viewModelScope.launch {
            try {
                if (hasRemote) {
                    previewState.value = FilePreviewState.Loading(title)
                }
                val uris = ArrayList<Uri>(files.size)
                var firstError: Throwable? = null
                for (fileEntry in files) {
                    if (control.isCancelled.get()) break
                    val uriRes = when (fileEntry.sourceType) {
                        StorageSourceType.LOCAL_PATH -> runCatching {
                            ExternalAppLauncher.resolveLocalFileUri(appContext, File(fileEntry.path))
                        }
                        StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> runCatching {
                            Uri.parse(fileEntry.uriString ?: fileEntry.path)
                        }
                        else -> repository.downloadRemoteToCache(fileEntry, control = control).mapCatching { cached ->
                            ExternalAppLauncher.resolveLocalFileUri(appContext, cached)
                        }
                    }
                    uriRes.onSuccess { uris += it }
                        .onFailure { if (firstError == null) firstError = it }
                }
                if (previewState.value is FilePreviewState.Loading) {
                    previewState.value = FilePreviewState.None
                }
                if (control.isCancelled.get()) return@launch
                if (uris.isEmpty()) {
                    snackbarMessage.value = firstError?.message ?: "Could not prepare selected files for sharing"
                    return@launch
                }
                selectedIds.value = emptySet()
                if (skippedFolders > 0) {
                    snackbarMessage.value = "Sharing ${uris.size} file(s); skipped $skippedFolders folder(s)"
                }
                _externalLaunchEvents.emit(
                    ExternalLaunchEvent.ShareUris(
                        uris = uris,
                        mimeType = ExternalAppLauncher.combinedMimeType(files),
                        title = title
                    )
                )
            } finally {
                if (activePreviewPrepareControl === control) {
                    activePreviewPrepareControl = null
                    activePreviewPrepareJob = null
                }
            }
        }
    }

    private suspend fun resolveUriForEntry(
        entry: FileEntry,
        showLoadingInPopup: FilePreviewState.OpenWithPopup?,
        control: TransferControl
    ): Result<Uri> {
        return when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> runCatching {
                ExternalAppLauncher.resolveLocalFileUri(appContext, File(entry.path))
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> runCatching {
                Uri.parse(entry.uriString ?: entry.path)
            }
            else -> {
                if (showLoadingInPopup != null) {
                    previewState.value = showLoadingInPopup.copy(
                        isPreparingFile = true,
                        errorMessage = null
                    )
                } else {
                    previewState.value = FilePreviewState.Loading(entry.name)
                }
                val downloadRes = if (FileUtils.isVideoFile(entry.name, entry.mimeType) || FileUtils.isAudioFile(entry.name, entry.mimeType)) {
                    repository.prepareRemoteMediaForStreaming(entry, control = control)
                } else {
                    repository.downloadRemoteToCache(entry, control = control)
                }
                downloadRes.mapCatching { cached ->
                    ExternalAppLauncher.resolveLocalFileUri(appContext, cached)
                }.also {
                    if (showLoadingInPopup == null && previewState.value is FilePreviewState.Loading) {
                        previewState.value = FilePreviewState.None
                    }
                }
            }
        }
    }

    private fun directLocalImageModel(entry: FileEntry): Any? {
        return when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> File(entry.path)
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> entry.uriString ?: entry.path
            else -> {
                val safeName = FileUtils.sanitizeSingleName(entry.name) ?: return null
                val cacheDir = File(appContext.cacheDir, "skyfiles_preview")
                val cacheKey = "${entry.id.hashCode().toUInt()}_${entry.sizeBytes}_${entry.lastModifiedMs}_$safeName"
                val cached = File(cacheDir, cacheKey)
                cached.takeIf { it.exists() && (entry.sizeBytes <= 0L || it.length() == entry.sizeBytes) }
            }
        }
    }

    private fun openImageGallery(selectedEntry: FileEntry) {
        cancelImageLoadJobs()
        val folderImages = activeDisplayedEntries().filter { it.isImage }
        val images = if (folderImages.any { it.id == selectedEntry.id }) {
            folderImages
        } else {
            listOf(selectedEntry) + folderImages
        }
        val initialIndex = images.indexOfFirst { it.id == selectedEntry.id }.coerceAtLeast(0)
        val initialModels = buildMap {
            images.forEach { item ->
                directLocalImageModel(item)?.let { put(item.id, it) }
            }
        }
        previewState.value = FilePreviewState.ImagePreview(
            images = images,
            initialIndex = initialIndex,
            resolvedModels = initialModels
        )
        onImagePageActive(initialIndex)
    }

    fun onImagePageActive(index: Int) {
        val gallery = previewState.value as? FilePreviewState.ImagePreview ?: return
        val active = gallery.images.getOrNull(index) ?: return
        ensureImageLoaded(active, isPriority = true)
        gallery.images.getOrNull(index + 1)?.let { ensureImageLoaded(it, isPriority = false) }
        gallery.images.getOrNull(index - 1)?.let { ensureImageLoaded(it, isPriority = false) }
    }

    fun retryImageLoad(entry: FileEntry) {
        val gallery = previewState.value as? FilePreviewState.ImagePreview ?: return
        previewState.value = gallery.copy(
            failedMessages = gallery.failedMessages - entry.id
        )
        ensureImageLoaded(entry, isPriority = true)
    }

    private fun ensureImageLoaded(entry: FileEntry, isPriority: Boolean) {
        val gallery = previewState.value as? FilePreviewState.ImagePreview ?: return
        if (entry.id in gallery.resolvedModels || entry.id in gallery.loadingIds) return
        if (!isPriority && entry.id in gallery.failedMessages) return

        val localModel = directLocalImageModel(entry)
        if (localModel != null) {
            previewState.value = gallery.copy(
                resolvedModels = gallery.resolvedModels + (entry.id to localModel),
                failedMessages = gallery.failedMessages - entry.id
            )
            return
        }

        previewState.value = gallery.copy(
            loadingIds = gallery.loadingIds + entry.id,
            failedMessages = gallery.failedMessages - entry.id
        )

        val job = viewModelScope.launch {
            val result = repository.downloadRemoteToCache(entry)
            val current = previewState.value as? FilePreviewState.ImagePreview ?: return@launch
            result.onSuccess { cachedFile ->
                previewState.value = current.copy(
                    resolvedModels = current.resolvedModels + (entry.id to cachedFile),
                    loadingIds = current.loadingIds - entry.id,
                    failedMessages = current.failedMessages - entry.id
                )
            }.onFailure { err ->
                previewState.value = current.copy(
                    loadingIds = current.loadingIds - entry.id,
                    failedMessages = current.failedMessages + (entry.id to (err.message ?: "Could not load image"))
                )
            }
            imageLoadJobs.remove(entry.id)
        }
        imageLoadJobs[entry.id] = job
    }

    private fun cancelImageLoadJobs() {
        imageLoadJobs.values.forEach { it.cancel() }
        imageLoadJobs.clear()
    }

    private var propertiesJob: Job? = null

    fun showProperties(entry: FileEntry) {
        propertiesJob?.cancel()
        val initialStats = SelectionSizeStats(
            totalBytes = if (entry.isDirectory) 0L else entry.sizeBytes.coerceAtLeast(0L),
            fileCount = if (entry.isDirectory) 0 else 1,
            subfolderCount = 0,
            isComplete = !entry.isDirectory
        )
        previewState.value = FilePreviewState.Properties(entry = entry, sizeStats = initialStats)
        if (entry.isDirectory) {
            propertiesJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                repository.calculateEntriesProperties(listOf(entry)) { updatedStats ->
                    val current = previewState.value
                    if (current is FilePreviewState.Properties && current.entry.id == entry.id) {
                        previewState.value = current.copy(sizeStats = updatedStats)
                    }
                }
            }
        }
    }

    fun showMultiProperties(entries: List<FileEntry>) {
        propertiesJob?.cancel()
        if (entries.isEmpty()) return
        val hasDirs = entries.any { it.isDirectory }
        val initialStats = SelectionSizeStats(
            totalBytes = entries.sumOf { if (it.isDirectory) 0L else it.sizeBytes.coerceAtLeast(0L) },
            fileCount = entries.count { !it.isDirectory },
            subfolderCount = 0,
            isComplete = !hasDirs
        )
        previewState.value = FilePreviewState.MultiProperties(entries = entries, sizeStats = initialStats)
        if (hasDirs) {
            val expectedIds = entries.map { it.id }
            propertiesJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                repository.calculateEntriesProperties(entries) { updatedStats ->
                    val current = previewState.value
                    if (current is FilePreviewState.MultiProperties &&
                        current.entries.map { it.id } == expectedIds
                    ) {
                        previewState.value = current.copy(sizeStats = updatedStats)
                    }
                }
            }
        }
    }

    private val thumbnailJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    fun ensureRemoteThumbnailCached(entry: FileEntry) {
        if (!entry.isImage) return
        if (entry.sourceType == StorageSourceType.LOCAL_PATH ||
            entry.sourceType == StorageSourceType.SAF_TREE ||
            entry.sourceType == StorageSourceType.CLOUD_SAF) return
        if (thumbnailJobs.containsKey(entry.id)) return

        val job = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                thumbnailSemaphore.withPermit {
                    runCatching {
                        repository.downloadRemoteToCache(entry)
                    }
                }
            } finally {
                thumbnailJobs.remove(entry.id)
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                _thumbnailVersion.value++
            }
        }
        thumbnailJobs[entry.id] = job
    }

    private fun cancelPreviewPreparationOnly() {
        activePreviewPrepareControl?.cancelAll()
        activePreviewPrepareJob?.cancel()
        activePreviewPrepareControl = null
        activePreviewPrepareJob = null
    }

    fun cancelPreviewPreparation() {
        cancelPreviewPreparationOnly()
        val current = previewState.value
        when (current) {
            is FilePreviewState.OpenWithPopup -> {
                previewState.value = current.copy(isPreparingFile = false, errorMessage = null)
            }
            is FilePreviewState.Loading -> {
                previewState.value = FilePreviewState.None
            }
            else -> Unit
        }
    }

    fun dismissPreview() {
        propertiesJob?.cancel()
        propertiesJob = null
        cancelPreviewPreparationOnly()
        cancelImageLoadJobs()
        previewState.value = FilePreviewState.None
    }

    override fun onCleared() {
        propertiesJob?.cancel()
        cancelPreviewPreparationOnly()
        cancelImageLoadJobs()
        super.onCleared()
    }

    fun postTemporaryMessage(message: String) {
        snackbarMessage.value = message
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }

    class Factory(
        private val context: Context,
        private val repository: SkyFilesRepository,
        private val settingsRepository: SettingsRepository,
        private val rootTitle: String,
        private val rootPath: String,
        private val sourceType: StorageSourceType,
        private val connectionId: Long?,
        private val isVaultMode: Boolean = false
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FileBrowserViewModel(
                appContext = context.applicationContext,
                repository = repository,
                settingsRepository = settingsRepository,
                rootTitle = rootTitle,
                rootPath = rootPath,
                sourceType = sourceType,
                connectionId = connectionId,
                isVaultMode = isVaultMode
            ) as T
        }
    }
}
