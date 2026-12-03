package com.example.ui.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.data.network.LanScanUpdate
import com.example.model.AppSettings
import com.example.model.BookmarkShortcut
import com.example.model.DiscoveredHost
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.StorageSourceType
import com.example.model.TransferProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val settings: AppSettings = AppSettings(),
    val bookmarks: List<BookmarkShortcut> = emptyList(),
    val localVolumes: List<LocalStorageVolume> = emptyList(),
    val cloudSafVolumes: List<LocalStorageVolume> = emptyList(),
    val networkConnections: List<NetworkConnection> = emptyList(),
    val isScanningLan: Boolean = false,
    val lanScanProgress: Float = 0f,
    val lanSubnetLabel: String = "Local Wi-Fi",
    val lanStatusMessage: String = "Scan your Wi-Fi for SMB, WebDAV, FTP & SFTP servers",
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val transferProgress: TransferProgress? = null,
    val snackbarMessage: String? = null
)

class HomeViewModel(
    private val appContext: Context,
    private val repository: SkyFilesRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val builtInVolumes = MutableStateFlow<List<LocalStorageVolume>>(emptyList())
    private val lanState = MutableStateFlow(
        LanScanUpdate(
            isScanning = false,
            progress = 0f,
            subnetLabel = "Local Wi-Fi",
            hosts = emptyList(),
            statusMessage = "Tap Scan to discover SMB, WebDAV, FTP & SFTP devices on your Wi-Fi"
        )
    )
    private val snackbarFlow = MutableStateFlow<String?>(null)
    private var scanJob: Job? = null

    private data class CoreHomeData(
        val settings: AppSettings,
        val bookmarks: List<BookmarkShortcut>,
        val builtIn: List<LocalStorageVolume>,
        val mounted: List<LocalStorageVolume>,
        val connections: List<NetworkConnection>
    )

    private val coreDataFlow = combine(
        settingsRepository.settingsFlow,
        repository.bookmarksFlow,
        builtInVolumes,
        repository.mountedVolumesFlow,
        repository.networkConnectionsFlow
    ) { settings, bookmarks, builtIn, mounted, connections ->
        CoreHomeData(settings, bookmarks, builtIn, mounted, connections)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        coreDataFlow,
        lanState,
        repository.transferProgressFlow,
        snackbarFlow
    ) { core, lan, transfer, snackbar ->
        val localMounted = core.mounted.filter { !it.isCloudProvider }
        val cloudMounted = core.mounted.filter { it.isCloudProvider }
        HomeUiState(
            settings = core.settings,
            bookmarks = core.bookmarks,
            localVolumes = core.builtIn + localMounted,
            cloudSafVolumes = cloudMounted,
            networkConnections = core.connections,
            isScanningLan = lan.isScanning,
            lanScanProgress = lan.progress,
            lanSubnetLabel = lan.subnetLabel,
            lanStatusMessage = lan.statusMessage,
            discoveredHosts = lan.hosts,
            transferProgress = transfer,
            snackbarMessage = snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState()
    )

    init {
        refreshLocalVolumes()
        viewModelScope.launch {
            repository.transferEvents.collect { event ->
                snackbarFlow.value = event.message
                refreshLocalVolumes()
            }
        }
    }

    fun refreshLocalVolumes() {
        viewModelScope.launch {
            builtInVolumes.value = repository.getBuiltInLocalVolumes()
        }
    }

    fun clearSnackbar() {
        snackbarFlow.value = null
    }

    fun cancelTransfer() {
        repository.cancelActiveTransfer()
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch {
            repository.removeBookmark(id)
            snackbarFlow.value = "Shortcut removed"
        }
    }

    fun pinWorkspaceFolder(title: String, path: String) {
        viewModelScope.launch {
            val added = repository.toggleBookmark(
                title = title,
                subtitle = path,
                targetPath = path,
                uriString = null,
                sourceType = StorageSourceType.LOCAL_PATH,
                connectionId = null
            )
            snackbarFlow.value = if (added) "Pinned '$title' to Shortcuts" else "Removed '$title' from Shortcuts"
        }
    }

    fun handleSafTreeMounted(uri: Uri, isCloud: Boolean, pinAsFavorite: Boolean = false) {
        viewModelScope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(uri, flags)
            }
            val doc = DocumentFile.fromTreeUri(appContext, uri)
            val label = doc?.name?.takeIf { it.isNotBlank() }
                ?: if (isCloud) "Cloud Drive" else "Mounted Folder"

            if (pinAsFavorite) {
                repository.toggleBookmark(
                    title = label,
                    subtitle = if (isCloud) "Cloud Shortcut" else "Device Shortcut",
                    targetPath = uri.toString(),
                    uriString = uri.toString(),
                    sourceType = if (isCloud) StorageSourceType.CLOUD_SAF else StorageSourceType.SAF_TREE,
                    connectionId = null
                )
                snackbarFlow.value = "Bookmarked '$label'"
            } else {
                repository.addMountedVolume(
                    title = label,
                    uriString = uri.toString(),
                    isCloud = isCloud
                )
                snackbarFlow.value = if (isCloud) "Connected cloud folder '$label'" else "Mounted '$label'"
            }
        }
    }

    fun removeMountedVolume(id: Long) {
        viewModelScope.launch {
            repository.removeMountedVolume(id)
            snackbarFlow.value = "Folder unmounted"
        }
    }

    fun saveNetworkConnection(conn: NetworkConnection) {
        viewModelScope.launch {
            repository.saveNetworkConnection(conn)
            snackbarFlow.value = "Saved '${conn.name}'"
        }
    }

    fun saveNetworkConnectionAndGetId(conn: NetworkConnection, onSaved: (Long) -> Unit) {
        viewModelScope.launch {
            val savedId = repository.saveNetworkConnection(conn)
            onSaved(savedId)
        }
    }

    fun deleteNetworkConnection(id: Long) {
        viewModelScope.launch {
            repository.deleteNetworkConnection(id)
            snackbarFlow.value = "Connection deleted"
        }
    }

    suspend fun testNetworkConnection(conn: NetworkConnection): Result<String> {
        return repository.testNetworkConnection(conn)
    }

    fun toggleLanScan() {
        if (lanState.value.isScanning) {
            scanJob?.cancel()
            scanJob = null
            lanState.value = lanState.value.copy(
                isScanning = false,
                statusMessage = "Scan stopped • ${lanState.value.hosts.size} device(s) found"
            )
            return
        }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            repository.lanScanner.scanNetwork().collect { update ->
                lanState.value = update
            }
        }
    }

    fun markNotificationsPrompted() {
        viewModelScope.launch {
            settingsRepository.setHasPromptedNotifications(true)
        }
    }

    override fun onCleared() {
        scanJob?.cancel()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val repository: SkyFilesRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(context.applicationContext, repository, settingsRepository) as T
        }
    }
}
