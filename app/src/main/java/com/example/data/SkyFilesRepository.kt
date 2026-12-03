package com.example.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.example.data.local.BookmarkEntity
import com.example.data.local.MountedVolumeEntity
import com.example.data.local.NetworkConnectionEntity
import com.example.data.local.SkyFilesDatabase
import com.example.data.local.TrashItemEntity
import com.example.data.local.VaultFolderEntity
import com.example.data.network.FtpClientEngine
import com.example.data.network.LanNetworkScanner
import com.example.data.network.LocalFileEngine
import com.example.data.network.SftpClientEngine
import com.example.data.network.SmbClientEngine
import com.example.data.network.WebDavClient
import com.example.model.BookmarkShortcut
import com.example.model.ClipboardBatch
import com.example.model.ConflictDecision
import com.example.model.ConflictResolution
import com.example.model.FileEntry
import com.example.model.LocalStorageVolume
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.example.model.PasteConflictPrompt
import com.example.model.StorageSourceType
import com.example.model.TransferProgress
import com.example.model.TrashItem
import com.example.model.VaultFolder
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PasteOutcome(
    val successCount: Int,
    val totalCount: Int,
    val lastError: String?
)

data class TransferFinishedEvent(
    val message: String,
    val succeeded: Boolean,
    val cancelled: Boolean
)

data class SelectionSizeStats(
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val subfolderCount: Int = 0,
    val isComplete: Boolean = false,
    val errorMessage: String? = null
)

class SkyFilesRepository(private val context: Context) {

    private val database = SkyFilesDatabase.getInstance(context)
    private val bookmarkDao = database.bookmarkDao()
    private val connectionDao = database.networkConnectionDao()
    private val mountedDao = database.mountedVolumeDao()
    private val vaultDao = database.vaultFolderDao()
    private val trashDao = database.trashDao()

    val localEngine = LocalFileEngine(context)
    val lanScanner = LanNetworkScanner(context)
    val notificationManager = TransferNotificationManager(context)
    private val webDavClient = WebDavClient(context)
    private val smbClient = SmbClientEngine(context)
    private val ftpClient = FtpClientEngine(context)
    private val sftpClient = SftpClientEngine(context)

    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTransferJob: Job? = null
    @Volatile
    private var activeTransferControl: TransferControl? = null
    @Volatile
    private var activeNotificationId: Int? = null
    private val inFlightPreviewDownloads = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Result<File>>>()
    private val completedPreviewCacheKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _clipboardFlow = MutableStateFlow<ClipboardBatch?>(null)
    val clipboardFlow: StateFlow<ClipboardBatch?> = _clipboardFlow.asStateFlow()

    private val _pendingShareFlow = MutableStateFlow<IncomingShareBatch?>(null)
    val pendingShareFlow: StateFlow<IncomingShareBatch?> = _pendingShareFlow.asStateFlow()

    private val _transferProgressFlow = MutableStateFlow<TransferProgress?>(null)
    val transferProgressFlow: StateFlow<TransferProgress?> = _transferProgressFlow.asStateFlow()

    private val _transferEvents = MutableSharedFlow<TransferFinishedEvent>(extraBufferCapacity = 8)
    val transferEvents: SharedFlow<TransferFinishedEvent> = _transferEvents.asSharedFlow()

    private val _activeConflictFlow = MutableStateFlow<PasteConflictPrompt?>(null)
    val activeConflictFlow: StateFlow<PasteConflictPrompt?> = _activeConflictFlow.asStateFlow()
    @Volatile
    private var pendingConflictDeferred: CompletableDeferred<ConflictDecision?>? = null

    init {
        transferScope.launch {
            TransferCancelBus.cancelEvents.collect {
                cancelActiveTransfer()
            }
        }
    }

    fun setClipboard(batch: ClipboardBatch?) {
        _clipboardFlow.value = batch
    }

    fun clearClipboard() {
        _clipboardFlow.value = null
    }

    fun setPendingShare(batch: IncomingShareBatch?) {
        _pendingShareFlow.value = batch
    }

    fun clearPendingShare() {
        _pendingShareFlow.value = null
    }

    fun resolveActiveConflict(resolution: ConflictResolution, applyToAll: Boolean) {
        _activeConflictFlow.value = null
        pendingConflictDeferred?.complete(ConflictDecision(resolution, applyToAll))
    }

    fun cancelActiveConflict() {
        _activeConflictFlow.value = null
        pendingConflictDeferred?.complete(null)
        cancelActiveTransfer()
    }

    fun setActiveAppIconColor(iconColor: com.example.model.AppIconColor) {
        notificationManager.setActiveIconColor(iconColor)
    }

    fun cancelActiveTransfer() {
        _activeConflictFlow.value = null
        pendingConflictDeferred?.complete(null)
        activeTransferControl?.cancelAll()
        activeNotificationId?.let { notificationManager.cancel(it) }
        _transferProgressFlow.value = null
        activeTransferJob?.cancel()
    }

    val bookmarksFlow: Flow<List<BookmarkShortcut>> = bookmarkDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val vaultFoldersFlow: Flow<List<VaultFolder>> = vaultDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val networkConnectionsFlow: Flow<List<NetworkConnection>> = connectionDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val trashItemsFlow: Flow<List<TrashItem>> = trashDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val mountedVolumesFlow: Flow<List<LocalStorageVolume>> = mountedDao.observeAll().map { list ->
        list.map { entity ->
            LocalStorageVolume(
                id = "saf_${entity.id}",
                title = entity.title,
                subtitle = if (entity.isCloudProvider) "Cloud Storage (SAF)" else "Mounted Folder (SAF)",
                path = entity.uriString,
                uriString = entity.uriString,
                sourceType = if (entity.isCloudProvider) StorageSourceType.CLOUD_SAF else StorageSourceType.SAF_TREE,
                totalBytes = 0L,
                usedBytes = 0L,
                freeBytes = 0L,
                isRemovable = !entity.isCloudProvider,
                isCloudProvider = entity.isCloudProvider,
                mountedId = entity.id
            )
        }
    }

    suspend fun getBuiltInLocalVolumes(): List<LocalStorageVolume> = localEngine.getBuiltInVolumes()

    suspend fun addMountedVolume(title: String, uriString: String, isCloud: Boolean): Long {
        return mountedDao.insert(
            MountedVolumeEntity(
                title = title,
                uriString = uriString,
                isCloudProvider = isCloud
            )
        )
    }

    suspend fun removeMountedVolume(id: Long) = mountedDao.deleteById(id)

    suspend fun isBookmarked(path: String, sourceType: StorageSourceType, connectionId: Long?): Boolean {
        return bookmarkDao.findMatching(path, sourceType.name, connectionId) != null
    }

    suspend fun toggleBookmark(
        title: String,
        subtitle: String,
        targetPath: String,
        uriString: String?,
        sourceType: StorageSourceType,
        connectionId: Long?
    ): Boolean {
        val existing = bookmarkDao.findMatching(targetPath, sourceType.name, connectionId)
        return if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            bookmarkDao.insert(
                BookmarkEntity(
                    title = title,
                    subtitle = subtitle,
                    targetPath = targetPath,
                    uriString = uriString,
                    sourceType = sourceType.name,
                    connectionId = connectionId
                )
            )
            true
        }
    }

    suspend fun removeBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun hideFolderInVault(entry: FileEntry): Boolean {
        if (!entry.isDirectory) return false
        val targetPath = entry.uriString.takeIf {
            entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF
        } ?: entry.path
        val existing = vaultDao.findMatching(targetPath, entry.sourceType.name, entry.connectionId)
        if (existing != null) return false
        bookmarkDao.findMatching(targetPath, entry.sourceType.name, entry.connectionId)?.let {
            bookmarkDao.deleteById(it.id)
        }
        vaultDao.insert(
            VaultFolderEntity(
                title = entry.name,
                targetPath = targetPath,
                uriString = entry.uriString,
                sourceType = entry.sourceType.name,
                connectionId = entry.connectionId
            )
        )
        return true
    }

    suspend fun unhideVaultFolder(id: Long) = vaultDao.deleteById(id)

    suspend fun saveNetworkConnection(conn: NetworkConnection): Long {
        val encrypted = CredentialCipher.encrypt(conn.password)
        val entity = NetworkConnectionEntity(
            id = conn.id,
            name = conn.name.trim(),
            protocol = conn.protocol.name,
            host = conn.host.trim(),
            port = conn.port,
            shareOrPath = conn.shareOrPath.ifBlank { if (conn.protocol == NetworkProtocol.SMB) "" else "/" },
            username = conn.username.trim(),
            encryptedPassword = encrypted,
            useTls = conn.useTls,
            isAnonymous = conn.isAnonymous,
            cloudProviderName = conn.cloudProviderName
        )
        return if (conn.id == 0L) {
            connectionDao.insert(entity)
        } else {
            connectionDao.update(entity)
            conn.id
        }
    }

    suspend fun deleteNetworkConnection(id: Long) = connectionDao.deleteById(id)

    suspend fun getNetworkConnection(id: Long): NetworkConnection? = connectionDao.getById(id)?.toDomain()

    suspend fun testNetworkConnection(conn: NetworkConnection): Result<String> {
        return when (conn.protocol) {
            NetworkProtocol.WEBDAV, NetworkProtocol.CLOUD_WEBDAV -> webDavClient.testConnection(conn)
            NetworkProtocol.SMB -> smbClient.testConnection(conn)
            NetworkProtocol.FTP -> ftpClient.testConnection(conn)
            NetworkProtocol.SFTP -> sftpClient.testConnection(conn)
        }
    }

    suspend fun listDirectory(
        sourceType: StorageSourceType,
        path: String,
        connectionId: Long?
    ): Result<List<FileEntry>> {
        return when (sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.listLocalDirectory(path)
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> localEngine.listSafDirectory(path, sourceType)
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                webDavClient.listDirectory(conn, path)
            }
            StorageSourceType.SMB -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                smbClient.listDirectory(conn, path)
            }
            StorageSourceType.FTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                ftpClient.listDirectory(conn, path)
            }
            StorageSourceType.SFTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                sftpClient.listDirectory(conn, path)
            }
        }
    }

    suspend fun createDirectory(
        sourceType: StorageSourceType,
        parentPath: String,
        name: String,
        connectionId: Long?
    ): Result<Unit> {
        return when (sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.createLocalDirectory(parentPath, name).map { }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> localEngine.createSafDirectory(parentPath, name)
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                webDavClient.createDirectory(conn, parentPath, name)
            }
            StorageSourceType.SMB -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                smbClient.createDirectory(conn, parentPath, name)
            }
            StorageSourceType.FTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                ftpClient.createDirectory(conn, parentPath, name)
            }
            StorageSourceType.SFTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                sftpClient.createDirectory(conn, parentPath, name)
            }
        }
    }

    suspend fun createDirectoryAndReturnPath(
        sourceType: StorageSourceType,
        parentPath: String,
        name: String,
        connectionId: Long?
    ): Result<String> {
        val safeName = FileUtils.sanitizeSingleName(name)
            ?: return Result.failure(IllegalArgumentException("Invalid folder name."))
        return when (sourceType) {
            StorageSourceType.LOCAL_PATH ->
                localEngine.createLocalDirectory(parentPath, safeName).map { it.absolutePath }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.createSafDirectoryReturningUri(parentPath, safeName)
            else -> {
                if (sourceType == StorageSourceType.SMB && parentPath.trim().isEmpty()) {
                    return Result.failure(IllegalArgumentException("Select a share first by tapping Browse."))
                }
                createDirectory(sourceType, parentPath, safeName, connectionId).map {
                    val cleanParent = parentPath.trimEnd('/')
                    if (cleanParent.isEmpty()) "/$safeName" else "$cleanParent/$safeName"
                }
            }
        }
    }

    suspend fun createTextFile(
        sourceType: StorageSourceType,
        parentPath: String,
        name: String,
        content: String,
        connectionId: Long?
    ): Result<Unit> {
        return when (sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.createLocalFile(parentPath, name, content).map { }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.createSafFile(parentPath, name, content)
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                webDavClient.uploadStream(conn, parentPath, name, content.byteInputStream())
            }
            StorageSourceType.SMB -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                smbClient.uploadStream(conn, parentPath, name, content.byteInputStream())
            }
            StorageSourceType.FTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                ftpClient.uploadStream(conn, parentPath, name, content.byteInputStream())
            }
            StorageSourceType.SFTP -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                sftpClient.uploadStream(conn, parentPath, name, content.byteInputStream())
            }
        }
    }

    suspend fun renameEntry(
        entry: FileEntry,
        newName: String,
        parentDirPath: String? = null
    ): Result<Unit> {
        val safeName = FileUtils.sanitizeSingleName(newName)
            ?: return Result.failure(IllegalArgumentException("Invalid name."))
        if (safeName == entry.name) return Result.success(Unit)

        if (entry.sourceType != StorageSourceType.LOCAL_PATH &&
            entry.sourceType != StorageSourceType.SAF_TREE &&
            entry.sourceType != StorageSourceType.CLOUD_SAF
        ) {
            val resolvedParent = entry.path.trimEnd('/').substringBeforeLast('/', "")
                .ifEmpty { parentDirPath ?: "/" }
            val siblings = listDirectory(entry.sourceType, resolvedParent, entry.connectionId).getOrNull()
            if (siblings != null) {
                val ignoreCase = entry.sourceType == StorageSourceType.SMB
                val conflicting = siblings.firstOrNull { sibling ->
                    sibling.path != entry.path &&
                        sibling.name != entry.name &&
                        sibling.name.equals(safeName, ignoreCase = ignoreCase)
                }
                if (conflicting != null) {
                    return Result.failure(
                        IllegalStateException(
                            "An item named '${conflicting.name}' already exists in this folder."
                        )
                    )
                }
            }
        }

        return when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.renameLocal(entry.path, safeName)
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.renameSaf(entry.uriString ?: entry.path, safeName, parentDirPath)
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                webDavClient.rename(conn, entry.path, safeName)
            }
            StorageSourceType.SMB -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                smbClient.rename(conn, entry.path, safeName, entry.isDirectory)
            }
            StorageSourceType.FTP -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                ftpClient.rename(conn, entry.path, safeName)
            }
            StorageSourceType.SFTP -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                sftpClient.rename(conn, entry.path, safeName)
            }
        }
    }

    suspend fun deleteEntry(entry: FileEntry): Result<Unit> {
        return when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.deleteLocal(entry.path)
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.deleteSaf(entry.uriString ?: entry.path)
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                webDavClient.delete(conn, entry.path)
            }
            StorageSourceType.SMB -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                smbClient.delete(conn, entry.path, entry.isDirectory)
            }
            StorageSourceType.FTP -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                ftpClient.delete(conn, entry.path, entry.isDirectory)
            }
            StorageSourceType.SFTP -> {
                val conn = entry.connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                sftpClient.delete(conn, entry.path, entry.isDirectory)
            }
        }
    }

    private fun getTrashRootDir(): File = File(context.filesDir, "skyfiles_trash").apply { mkdirs() }

    suspend fun moveToTrash(entry: FileEntry, parentPath: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        if (entry.sourceType.isRemoteNetwork) {
            return@withContext Result.failure(
                UnsupportedOperationException("Trash is disabled for network servers. Delete permanently instead.")
            )
        }
        val safeName = FileUtils.sanitizeSingleName(entry.name) ?: "item_${System.currentTimeMillis()}"
        val trashTarget = File(getTrashRootDir(), "${UUID.randomUUID()}_$safeName")
        val resolvedParent = when {
            !parentPath.isNullOrBlank() -> parentPath
            entry.sourceType == StorageSourceType.LOCAL_PATH -> File(entry.path).parent ?: localEngine.getAppWorkspaceDir().absolutePath
            else -> entry.path.trimEnd('/').substringBeforeLast('/', "").ifBlank { "/" }
        }

        val moveResult: Result<Long> = when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> {
                localEngine.moveLocalToTrashTarget(entry.path, trashTarget)
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                val uriStr = entry.uriString ?: entry.path
                val dl = localEngine.downloadSafToLocalTarget(uriStr, trashTarget)
                if (dl.isFailure) {
                    dl
                } else {
                    val del = localEngine.deleteSaf(uriStr)
                    if (del.isFailure) {
                        runCatching { trashTarget.deleteRecursively() }
                        Result.failure(del.exceptionOrNull()!!)
                    } else {
                        dl
                    }
                }
            }
            else -> Result.failure(
                UnsupportedOperationException("Trash is only supported for internal storage and device folders.")
            )
        }

        moveResult.mapCatching { sizeBytes ->
            trashDao.insert(
                TrashItemEntity(
                    name = entry.name,
                    originalPath = entry.path,
                    originalParentPath = resolvedParent,
                    originalUriString = entry.uriString,
                    sourceType = entry.sourceType.name,
                    connectionId = entry.connectionId,
                    isDirectory = entry.isDirectory,
                    sizeBytes = if (sizeBytes > 0L) sizeBytes else entry.sizeBytes,
                    mimeType = entry.mimeType,
                    trashLocalPath = trashTarget.absolutePath,
                    deletedAtMs = System.currentTimeMillis()
                )
            )
            Unit
        }
    }

    private suspend fun downloadRemoteEntryRecursiveToLocal(entry: FileEntry, target: File): Result<Long> {
        return if (!entry.isDirectory) {
            target.parentFile?.mkdirs()
            downloadRemoteToFile(entry, target).map { target.length() }
        } else {
            runCatching {
                target.mkdirs()
                val children = listDirectory(entry.sourceType, entry.path, entry.connectionId).getOrThrow()
                var total = 0L
                for (child in children) {
                    val childSafe = FileUtils.sanitizeSingleName(child.name) ?: continue
                    val childRes = downloadRemoteEntryRecursiveToLocal(child, File(target, childSafe))
                    total += childRes.getOrThrow()
                }
                total
            }
        }
    }

    suspend fun restoreTrashItem(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val entity = trashDao.getById(id)
            ?: return@withContext Result.failure(IllegalStateException("Trash item not found."))
        val trashFile = File(entity.trashLocalPath)
        if (!trashFile.exists()) {
            trashDao.deleteById(id)
            return@withContext Result.failure(IllegalStateException("Trashed file is no longer on device."))
        }
        val sourceType = runCatching { StorageSourceType.valueOf(entity.sourceType) }
            .getOrDefault(StorageSourceType.LOCAL_PATH)

        val restoreRes: Result<Unit> = when (sourceType) {
            StorageSourceType.LOCAL_PATH -> {
                val destParent = File(entity.originalPath).parent ?: entity.originalParentPath
                localEngine.restoreLocalFromTrashTarget(trashFile, destParent, entity.name)
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                localEngine.restoreLocalTreeToSafParent(
                    trashTarget = trashFile,
                    destParentTreeUri = entity.originalParentPath,
                    originalName = entity.name,
                    mimeType = entity.mimeType
                )
            }
            else -> {
                val conn = entity.connectionId?.let { getNetworkConnection(it) }
                    ?: return@withContext Result.failure(IllegalStateException("Original network connection was removed."))
                restoreLocalTreeToRemote(
                    localFile = trashFile,
                    destSourceType = sourceType,
                    conn = conn,
                    destParentPath = entity.originalParentPath,
                    itemName = entity.name
                )
            }
        }

        restoreRes.onSuccess {
            runCatching {
                if (trashFile.isDirectory) trashFile.deleteRecursively() else trashFile.delete()
            }
            trashDao.deleteById(id)
        }
    }

    private suspend fun restoreLocalTreeToRemote(
        localFile: File,
        destSourceType: StorageSourceType,
        conn: NetworkConnection,
        destParentPath: String,
        itemName: String
    ): Result<Unit> {
        val safeName = FileUtils.sanitizeSingleName(itemName) ?: localFile.name
        return if (localFile.isDirectory) {
            val createRes = createDirectory(destSourceType, destParentPath, safeName, conn.id)
            if (createRes.isFailure) {
                val exists = listDirectory(destSourceType, destParentPath, conn.id)
                    .getOrNull()?.any { it.isDirectory && it.name == safeName } == true
                if (!exists) return createRes
            }
            val cleanParent = destParentPath.trimEnd('/')
            val childRemoteParent = if (cleanParent.isEmpty()) "/$safeName" else "$cleanParent/$safeName"
            val children = localFile.listFiles().orEmpty()
            for (child in children) {
                val childRes = restoreLocalTreeToRemote(child, destSourceType, conn, childRemoteParent, child.name)
                if (childRes.isFailure) return childRes
            }
            Result.success(Unit)
        } else {
            localFile.inputStream().use { input ->
                uploadStreamToRemote(
                    destSourceType = destSourceType,
                    conn = conn,
                    destDirPath = destParentPath,
                    fileName = safeName,
                    inputStream = input,
                    uniqueIfExists = true
                )
            }
        }
    }

    suspend fun permanentlyDeleteTrashItem(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val entity = trashDao.getById(id)
            if (entity != null) {
                val f = File(entity.trashLocalPath)
                if (f.exists()) {
                    if (f.isDirectory) f.deleteRecursively() else f.delete()
                }
                trashDao.deleteById(id)
            }
            Unit
        }
    }

    suspend fun emptyTrash(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val all = trashDao.getAllOnce()
            all.forEach { entity ->
                val f = File(entity.trashLocalPath)
                if (f.exists()) {
                    if (f.isDirectory) f.deleteRecursively() else f.delete()
                }
            }
            trashDao.deleteAll()
            Unit
        }
    }

    suspend fun getMediaStreamUrl(entry: FileEntry): String? = withContext(Dispatchers.IO) {
        val conn = entry.connectionId?.let { getNetworkConnection(it) } ?: return@withContext null
        val mime = entry.mimeType.ifBlank { FileUtils.inferMimeType(entry.name, false) }
        val source: StreamDataSource? = when (entry.sourceType) {
            StorageSourceType.SMB -> smbClient.openStreamDataSource(conn, entry.path, mime, entry.sizeBytes)
            else -> null
        }
        source?.let { LocalMediaStreamer.registerStream(it) }
    }

    suspend fun prepareRemoteMediaForStreaming(
        entry: FileEntry,
        control: TransferControl? = null
    ): Result<File> {
        val safeName = FileUtils.sanitizeSingleName(entry.name) ?: "stream_${System.currentTimeMillis()}"
        val cacheDir = File(context.cacheDir, "skyfiles_preview").apply { mkdirs() }
        val cacheKey = "${entry.id.hashCode().toUInt()}_${entry.sizeBytes}_${entry.lastModifiedMs}_$safeName"
        val destFile = File(cacheDir, cacheKey)

        if (destFile.exists() && destFile.length() > 0L) {
            return Result.success(destFile)
        }

        val partFile = File(cacheDir, "${cacheKey}_stream.part")
        if (!partFile.exists() || partFile.length() == 0L) {
            transferScope.launch {
                runCatching {
                    downloadRemoteToFile(entry, partFile, control = control)
                        .onSuccess { downloaded ->
                            if (destFile.exists()) destFile.delete()
                            if (!downloaded.renameTo(destFile)) {
                                downloaded.copyTo(destFile, overwrite = true)
                                downloaded.delete()
                            }
                        }
                }
            }
            for (i in 0 until 50) {
                if (partFile.exists() && partFile.length() > 0L) break
                kotlinx.coroutines.delay(100)
            }
        }
        return Result.success(if (destFile.exists() && destFile.length() > 0L) destFile else partFile)
    }

    suspend fun downloadRemoteToCache(
        entry: FileEntry,
        control: TransferControl? = null
    ): Result<File> {
        control?.checkCancelled()
        val safeName = FileUtils.sanitizeSingleName(entry.name) ?: "preview_${System.currentTimeMillis()}"
        val cacheDir = File(context.cacheDir, "skyfiles_preview").apply { mkdirs() }
        val cacheKey = "${entry.id.hashCode().toUInt()}_${entry.sizeBytes}_${entry.lastModifiedMs}_$safeName"
        val destFile = File(cacheDir, cacheKey)

        if (destFile.exists() &&
            ((entry.sizeBytes > 0L && destFile.length() == entry.sizeBytes) ||
                (entry.sizeBytes <= 0L && cacheKey in completedPreviewCacheKeys))
        ) {
            return Result.success(destFile)
        }

        val cancelHook = if (control != null) {
            kotlinx.coroutines.currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    control.cancelAll()
                }
            }
        } else {
            null
        }

        try {
            // Foreground requests with an explicit TransferControl get a dedicated download pipeline
            // (dedicated SMB transfer session + instant cancel) so they never block behind background thumbnails.
            if (control != null) {
                val partFile = File(cacheDir, "${cacheKey}_fg_${System.nanoTime()}.part")
                runCatching { partFile.delete() }
                val res = downloadRemoteToFile(entry, partFile, control = control).mapCatching { downloaded ->
                    control.checkCancelled()
                    if (destFile.exists()) destFile.delete()
                    if (!downloaded.renameTo(destFile)) {
                        downloaded.copyTo(destFile, overwrite = true)
                        downloaded.delete()
                    }
                    completedPreviewCacheKeys.add(cacheKey)
                    destFile
                }
                if (res.isFailure) {
                    runCatching { partFile.delete() }
                }
                return res
            }

            while (true) {
                inFlightPreviewDownloads[cacheKey]?.let { existingDeferred ->
                    return existingDeferred.await()
                }
                val newDeferred = kotlinx.coroutines.CompletableDeferred<Result<File>>()
                val racer = inFlightPreviewDownloads.putIfAbsent(cacheKey, newDeferred)
                if (racer != null) {
                    return racer.await()
                }

                try {
                    val partFile = File(cacheDir, "$cacheKey.part")
                    runCatching { partFile.delete() }
                    val res = downloadRemoteToFile(entry, partFile).mapCatching { downloaded ->
                        if (destFile.exists()) destFile.delete()
                        if (!downloaded.renameTo(destFile)) {
                            downloaded.copyTo(destFile, overwrite = true)
                            downloaded.delete()
                        }
                        completedPreviewCacheKeys.add(cacheKey)
                        destFile
                    }
                    if (res.isFailure) {
                        runCatching { partFile.delete() }
                    }
                    newDeferred.complete(res)
                    return res
                } catch (t: Throwable) {
                    newDeferred.complete(Result.failure(t))
                    if (t is CancellationException) throw t
                    return Result.failure(t)
                } finally {
                    inFlightPreviewDownloads.remove(cacheKey, newDeferred)
                }
            }
        } finally {
            cancelHook?.dispose()
        }
    }

    private suspend fun downloadRemoteToFile(
        entry: FileEntry,
        destFile: File,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null
    ): Result<File> {
        val conn = entry.connectionId?.let { getNetworkConnection(it) }
            ?: return Result.failure(IllegalStateException("Connection not found."))

        return when (entry.sourceType) {
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV ->
                webDavClient.downloadToFile(conn, entry.path, destFile, control, onBytesDelta)
            StorageSourceType.SMB -> smbClient.downloadToFile(conn, entry.path, destFile, control, onBytesDelta)
            StorageSourceType.FTP -> ftpClient.downloadToFile(conn, entry.path, destFile, control, onBytesDelta)
            StorageSourceType.SFTP -> sftpClient.downloadToFile(conn, entry.path, destFile, control, onBytesDelta)
            else -> Result.failure(IllegalArgumentException("Not a remote file."))
        }
    }

    suspend fun importUriToCurrentDir(
        sourceUri: Uri,
        sourceType: StorageSourceType,
        currentPath: String,
        connectionId: Long?,
        fallbackName: String
    ): Result<Unit> {
        return when (sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.importUriToLocalDir(sourceUri, currentPath, fallbackName).map { }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.importStreamToSafDir(sourceUri, currentPath, fallbackName)
            else -> {
                val conn = connectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Connection not found."))
                val stream: InputStream = context.contentResolver.openInputStream(sourceUri)
                    ?: return Result.failure(IllegalStateException("Cannot open selected file."))
                stream.use { input ->
                    uploadStreamToRemote(sourceType, conn, currentPath, fallbackName, input)
                }
            }
        }
    }

    private suspend fun uploadStreamToRemote(
        destSourceType: StorageSourceType,
        conn: NetworkConnection,
        destDirPath: String,
        fileName: String,
        inputStream: InputStream,
        control: TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        uniqueIfExists: Boolean = false
    ): Result<Unit> {
        return when (destSourceType) {
            StorageSourceType.WEBDAV, StorageSourceType.CLOUD_WEBDAV ->
                webDavClient.uploadStream(conn, destDirPath, fileName, inputStream, control, onBytesDelta)
            StorageSourceType.SMB ->
                smbClient.uploadStream(conn, destDirPath, fileName, inputStream, control, onBytesDelta, uniqueIfExists)
            StorageSourceType.FTP ->
                ftpClient.uploadStream(conn, destDirPath, fileName, inputStream, control, onBytesDelta)
            StorageSourceType.SFTP ->
                sftpClient.uploadStream(conn, destDirPath, fileName, inputStream, control, onBytesDelta)
            else -> Result.failure(IllegalStateException("Unsupported remote target."))
        }
    }

    private fun StorageSourceType.isRemote(): Boolean = when (this) {
        StorageSourceType.SMB,
        StorageSourceType.WEBDAV,
        StorageSourceType.FTP,
        StorageSourceType.SFTP,
        StorageSourceType.CLOUD_WEBDAV -> true
        else -> false
    }

    fun startSaveSharedItems(
        batch: IncomingShareBatch,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?
    ) {
        if (activeTransferJob?.isActive == true) {
            _transferEvents.tryEmit(TransferFinishedEvent("A transfer is already in progress", false, false))
            return
        }
        if (batch.items.isEmpty()) return

        val control = TransferControl()
        activeTransferControl = control

        activeTransferJob = transferScope.launch {
            val totalItems = batch.items.size
            val totalWorkBytes = batch.totalBytes
            val notifId = notificationManager.nextNotificationId()
            activeNotificationId = notifId
            var successCount = 0
            var skippedCount = 0
            var lastError: String? = null
            var wasCancelled = false

            val transferredBytes = AtomicLong(0L)
            val completedFiles = AtomicInteger(0)
            var currentName = batch.items.firstOrNull()?.displayName.orEmpty()
            var lastEmitTime = 0L
            var speedSampleTimeMs = SystemClock.elapsedRealtime()
            var speedSampleBytes = 0L
            var currentSpeedBps = 0L

            fun publishProgress(force: Boolean) {
                if (control.isCancelled.get()) return
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastEmitTime < 120L) return
                lastEmitTime = now
                val doneBytes = transferredBytes.get()
                val doneFiles = completedFiles.get()

                val elapsedForSpeed = now - speedSampleTimeMs
                if (elapsedForSpeed >= 300L) {
                    val deltaBytes = (doneBytes - speedSampleBytes).coerceAtLeast(0L)
                    val instantBps = ((deltaBytes.toDouble() / elapsedForSpeed.toDouble()) * 1000.0).toLong()
                    currentSpeedBps = when {
                        instantBps <= 0L && elapsedForSpeed > 1500L -> 0L
                        currentSpeedBps <= 0L -> instantBps
                        else -> ((currentSpeedBps * 0.4) + (instantBps * 0.6)).toLong()
                    }
                    speedSampleTimeMs = now
                    speedSampleBytes = doneBytes
                }

                val pct = if (totalWorkBytes > 0L) {
                    ((doneBytes.toFloat() / totalWorkBytes.toFloat()) * 100f).toInt().coerceIn(0, 100)
                } else if (totalItems > 0) {
                    ((doneFiles.toFloat() / totalItems.toFloat()) * 100f).toInt().coerceIn(0, 100)
                } else {
                    0
                }
                val title = if (totalItems > 1) {
                    "Saving shared ($doneFiles/$totalItems) • $pct%"
                } else {
                    "Saving shared • $pct%"
                }
                val progress = TransferProgress(
                    title = title,
                    detail = currentName.ifBlank { "Saving..." },
                    bytesTransferred = if (totalWorkBytes > 0L) doneBytes.coerceAtMost(totalWorkBytes) else doneBytes,
                    totalBytes = totalWorkBytes,
                    speedBytesPerSec = currentSpeedBps,
                    completedItems = doneFiles,
                    totalItems = totalItems,
                    isIndeterminate = totalWorkBytes <= 0L && totalItems <= 1
                )
                _transferProgressFlow.value = progress
                notificationManager.notifyProgress(notifId, progress)
            }

            val conflictCoordinator = createPasteConflictCoordinator(control)
            publishProgress(force = true)

            try {
                for ((idx, item) in batch.items.withIndex()) {
                    control.checkCancelled()
                    currentName = item.displayName
                    publishProgress(force = true)

                    val outcome: Result<Boolean> = runCatching {
                        val safeName = FileUtils.sanitizeSingleName(item.displayName)
                            ?: "shared_${System.currentTimeMillis()}"
                        val (existingMatch, destChildren) = findExistingInDestination(
                            destSourceType = destSourceType,
                            destDirPath = destDirPath,
                            destConnectionId = destConnectionId,
                            targetName = safeName
                        )
                        val targetFileName: String = if (existingMatch != null) {
                            val decision = conflictCoordinator.resolve(
                                sourceName = safeName,
                                sourceSizeBytes = item.sizeBytes.coerceAtLeast(0L),
                                sourceLastModifiedMs = System.currentTimeMillis(),
                                existingSizeBytes = existingMatch.sizeBytes,
                                existingLastModifiedMs = existingMatch.lastModifiedMs,
                                isDirectory = false,
                                isSameFile = false,
                                remainingItems = (totalItems - idx - 1).coerceAtLeast(0)
                            )
                            when (decision) {
                                ConflictResolution.SKIP -> return@runCatching false
                                ConflictResolution.KEEP_BOTH -> {
                                    resolveUniqueDestName(
                                        destSourceType = destSourceType,
                                        destDirPath = destDirPath,
                                        destConnectionId = destConnectionId,
                                        rawName = safeName,
                                        cachedDestChildren = destChildren
                                    )
                                }
                                ConflictResolution.REPLACE -> {
                                    if (existingMatch.isDirectory) {
                                        throw IllegalStateException(
                                            "Cannot replace folder '${existingMatch.name}' with file '$safeName'."
                                        )
                                    }
                                    existingMatch.name
                                }
                            }
                        } else {
                            safeName
                        }

                        val input: InputStream = when {
                            item.uri != null -> context.contentResolver.openInputStream(item.uri)
                                ?: throw IllegalStateException("Cannot read '${item.displayName}' from sharing app.")
                            item.textFallback != null -> item.textFallback.byteInputStream()
                            else -> throw IllegalStateException("No readable content for '${item.displayName}'.")
                        }
                        input.use { stream ->
                            val writeRes = when (destSourceType) {
                                StorageSourceType.LOCAL_PATH -> localEngine.writeStreamToLocalDir(
                                    destDirPath = destDirPath,
                                    fileName = targetFileName,
                                    inputStream = stream,
                                    control = control,
                                    onBytesDelta = { delta ->
                                        if (delta > 0L) {
                                            transferredBytes.addAndGet(delta)
                                            publishProgress(force = false)
                                        }
                                    },
                                    overwrite = true
                                ).map { }

                                StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                                    localEngine.writeStreamToSafDir(
                                        destTreeUriString = destDirPath,
                                        fileName = targetFileName,
                                        mimeType = item.mimeType,
                                        inputStream = stream,
                                        control = control,
                                        onBytesDelta = { delta ->
                                            if (delta > 0L) {
                                                transferredBytes.addAndGet(delta)
                                                publishProgress(force = false)
                                            }
                                        },
                                        overwrite = true
                                    )

                                else -> {
                                    val conn = destConnectionId?.let { getNetworkConnection(it) }
                                        ?: throw IllegalStateException("Destination connection not found.")
                                    uploadStreamToRemote(
                                        destSourceType = destSourceType,
                                        conn = conn,
                                        destDirPath = destDirPath,
                                        fileName = targetFileName,
                                        inputStream = stream,
                                        control = control,
                                        onBytesDelta = { delta ->
                                            if (delta > 0L) {
                                                transferredBytes.addAndGet(delta)
                                                publishProgress(force = false)
                                            }
                                        },
                                        uniqueIfExists = false
                                    )
                                }
                            }
                            writeRes.getOrThrow()
                        }
                        true
                    }

                    outcome.onSuccess { executed ->
                        if (executed) successCount++ else skippedCount++
                        completedFiles.incrementAndGet()
                        publishProgress(force = true)
                    }.onFailure { err ->
                        if (err is CancellationException || control.isCancelled.get()) {
                            throw CancellationException("Save cancelled")
                        }
                        lastError = err.message ?: "Failed to save ${item.displayName}"
                    }
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } finally {
                _activeConflictFlow.value = null
                pendingConflictDeferred?.complete(null)
                pendingConflictDeferred = null
                _transferProgressFlow.value = null
                activeTransferControl = null
                activeNotificationId = null
                activeTransferJob = null

                if (wasCancelled) {
                    val cancelMsg = "Share save cancelled"
                    notificationManager.cancel(notifId)
                    _transferEvents.tryEmit(TransferFinishedEvent(cancelMsg, succeeded = false, cancelled = true))
                } else {
                    if ((successCount > 0 || skippedCount > 0) && _pendingShareFlow.value?.id == batch.id) {
                        _pendingShareFlow.value = null
                    }
                    val doneTitle = when {
                        successCount == totalItems -> "Saved $successCount shared file(s)"
                        successCount > 0 && skippedCount > 0 ->
                            "Saved $successCount file(s), skipped $skippedCount"
                        skippedCount == totalItems -> "Skipped $skippedCount conflicting file(s)"
                        successCount > 0 -> "Saved $successCount of $totalItems shared file(s)"
                        else -> "Could not save shared file(s)"
                    }
                    val doneDetail = when {
                        lastError != null -> lastError
                        skippedCount > 0 && successCount == 0 -> "No files overwritten"
                        else -> "Saved to SkyFiles"
                    }
                    notificationManager.notifyComplete(
                        notificationId = notifId,
                        title = doneTitle,
                        detail = doneDetail,
                        success = (successCount > 0 || skippedCount == totalItems) && lastError == null
                    )
                    val uiMsg = if (lastError == null) {
                        doneTitle
                    } else if (successCount > 0) {
                        "$doneTitle: $lastError"
                    } else {
                        lastError
                    }
                    _transferEvents.tryEmit(
                        TransferFinishedEvent(
                            message = uiMsg,
                            succeeded = (successCount > 0 || skippedCount == totalItems) && lastError == null,
                            cancelled = false
                        )
                    )
                }
            }
        }
    }

    /**
     * Starts copying or moving the shared clipboard on a repository-owned background scope
     * with live byte-level progress tracking and instant cancellation support.
     */
    fun startPasteClipboard(
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?
    ) {
        if (activeTransferJob?.isActive == true) {
            _transferEvents.tryEmit(TransferFinishedEvent("A transfer is already in progress", false, false))
            return
        }
        val batch = _clipboardFlow.value ?: run {
            _transferEvents.tryEmit(TransferFinishedEvent("Clipboard is empty", false, false))
            return
        }

        val control = TransferControl()
        activeTransferControl = control

        activeTransferJob = transferScope.launch {
            val topCount = batch.entries.size
            val notifId = notificationManager.nextNotificationId()
            activeNotificationId = notifId
            val actionVerb = if (batch.isCut) "Moving" else "Copying"
            var successCount = 0
            var lastError: String? = null
            var skippedCount = 0
            var wasCancelled = false

            val prepProgress = TransferProgress(
                title = "$actionVerb $topCount item(s)",
                detail = "Preparing transfer...",
                totalItems = topCount,
                isIndeterminate = true
            )
            _transferProgressFlow.value = prepProgress
            notificationManager.notifyProgress(notifId, prepProgress)

            val conflictCoordinator = createPasteConflictCoordinator(control)

            try {
                // 1. Pre-compute total byte size and total file count for smooth progress bars
                var totalWorkBytes = 0L
                var totalFileCount = 0
                for (entry in batch.entries) {
                    control.checkCancelled()
                    val (rawBytes, count) = runCatching { computeEntryStats(entry, control) }
                        .getOrElse { err ->
                            if (err is CancellationException || control.isCancelled.get()) throw err
                            entry.sizeBytes.coerceAtLeast(0L) to 1
                        }
                    val factor = if (entry.sourceType.isRemote() && destSourceType.isRemote()) {
                        2L
                    } else {
                        1L
                    }
                    totalWorkBytes += rawBytes * factor
                    totalFileCount += count
                }
                val finalTotalFiles = totalFileCount.coerceAtLeast(topCount)

                val transferredBytes = AtomicLong(0L)
                val completedFiles = AtomicInteger(0)
                var currentName = batch.entries.firstOrNull()?.name.orEmpty()
                var lastEmitTime = 0L
                var speedSampleTimeMs = SystemClock.elapsedRealtime()
                var speedSampleBytes = 0L
                var currentSpeedBps = 0L

                fun publishProgress(force: Boolean) {
                    if (control.isCancelled.get()) return
                    val now = SystemClock.elapsedRealtime()
                    if (!force && now - lastEmitTime < 120L) return
                    lastEmitTime = now
                    val doneBytes = transferredBytes.get()
                    val doneFiles = completedFiles.get()

                    val elapsedForSpeed = now - speedSampleTimeMs
                    if (elapsedForSpeed >= 300L) {
                        val deltaBytes = (doneBytes - speedSampleBytes).coerceAtLeast(0L)
                        val instantBps = ((deltaBytes.toDouble() / elapsedForSpeed.toDouble()) * 1000.0).toLong()
                        currentSpeedBps = when {
                            instantBps <= 0L && elapsedForSpeed > 1500L -> 0L
                            currentSpeedBps <= 0L -> instantBps
                            else -> ((currentSpeedBps * 0.4) + (instantBps * 0.6)).toLong()
                        }
                        speedSampleTimeMs = now
                        speedSampleBytes = doneBytes
                    }

                    val pct = if (totalWorkBytes > 0L) {
                        ((doneBytes.toFloat() / totalWorkBytes.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    } else if (finalTotalFiles > 0) {
                        ((doneFiles.toFloat() / finalTotalFiles.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    val title = if (finalTotalFiles > 1) {
                        "$actionVerb ($doneFiles/$finalTotalFiles) • $pct%"
                    } else {
                        "$actionVerb • $pct%"
                    }
                    val progress = TransferProgress(
                        title = title,
                        detail = currentName.ifBlank { "Transferring..." },
                        bytesTransferred = doneBytes.coerceAtMost(totalWorkBytes),
                        totalBytes = totalWorkBytes,
                        speedBytesPerSec = currentSpeedBps,
                        completedItems = doneFiles,
                        totalItems = finalTotalFiles,
                        isIndeterminate = totalWorkBytes <= 0L && finalTotalFiles <= 1
                    )
                    _transferProgressFlow.value = progress
                    notificationManager.notifyProgress(notifId, progress)
                }

                publishProgress(force = true)

                val tracker = object : TransferProgressTracker {
                    override val control: TransferControl = control
                    override fun onFileStarted(name: String) {
                        currentName = name
                        publishProgress(force = true)
                    }

                    override fun onBytesDelta(delta: Long) {
                        if (delta > 0L) {
                            transferredBytes.addAndGet(delta)
                            publishProgress(force = false)
                        }
                    }

                    override fun onFileFinished() {
                        completedFiles.incrementAndGet()
                        publishProgress(force = true)
                    }
                }

                // 2. Execute each copied/moved entry sequentially
                for ((idx, entry) in batch.entries.withIndex()) {
                    control.checkCancelled()
                    currentName = entry.name
                    publishProgress(force = true)
                    val remaining = (batch.entries.size - idx - 1).coerceAtLeast(0)
                    val res = copyOrMoveEntry(
                        entry = entry,
                        destSourceType = destSourceType,
                        destDirPath = destDirPath,
                        destConnectionId = destConnectionId,
                        isCut = batch.isCut,
                        tracker = tracker,
                        conflictCoordinator = conflictCoordinator,
                        remainingItems = remaining
                    )
                    res.onSuccess { executed ->
                        if (executed) successCount++ else skippedCount++
                    }.onFailure { err ->
                        if (err is CancellationException || control.isCancelled.get()) {
                            throw CancellationException("Transfer cancelled")
                        }
                        lastError = err.message ?: "Failed to transfer ${entry.name}"
                    }
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } finally {
                _activeConflictFlow.value = null
                pendingConflictDeferred?.complete(null)
                pendingConflictDeferred = null
                _transferProgressFlow.value = null
                activeTransferControl = null
                activeNotificationId = null
                activeTransferJob = null

                if (wasCancelled) {
                    val cancelMsg = "Transfer cancelled"
                    notificationManager.cancel(notifId)
                    _transferEvents.tryEmit(TransferFinishedEvent(cancelMsg, succeeded = false, cancelled = true))
                } else {
                    if (successCount > 0 || skippedCount > 0) {
                        _clipboardFlow.value = null
                    }
                    val doneTitle = when {
                        successCount == topCount -> if (batch.isCut) "Moved $successCount item(s)" else "Pasted $successCount item(s)"
                        successCount > 0 && skippedCount > 0 ->
                            "${if (batch.isCut) "Moved" else "Pasted"} $successCount item(s), skipped $skippedCount"
                        skippedCount == topCount -> "Skipped $skippedCount conflicting item(s)"
                        successCount > 0 -> "Transferred $successCount of $topCount item(s)"
                        else -> "Transfer failed"
                    }
                    val doneDetail = when {
                        lastError != null -> lastError!!
                        skippedCount > 0 && successCount == 0 -> "No files overwritten"
                        else -> "Transfer complete"
                    }
                    notificationManager.notifyComplete(
                        notificationId = notifId,
                        title = doneTitle,
                        detail = doneDetail,
                        success = (successCount > 0 || skippedCount == topCount) && lastError == null
                    )
                    val uiMsg = if (lastError == null) {
                        doneTitle
                    } else if (successCount > 0) {
                        "$doneTitle: $lastError"
                    } else {
                        lastError ?: "Paste failed"
                    }
                    _transferEvents.tryEmit(
                        TransferFinishedEvent(
                            message = uiMsg,
                            succeeded = (successCount > 0 || skippedCount == topCount) && lastError == null,
                            cancelled = false
                        )
                    )
                }
            }
        }
    }

    private interface TransferProgressTracker {
        val control: TransferControl
        fun onFileStarted(name: String)
        fun onBytesDelta(delta: Long)
        fun onFileFinished()
    }

    private suspend fun computeEntryStats(entry: FileEntry, control: TransferControl): Pair<Long, Int> {
        control.checkCancelled()
        return when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> localEngine.computeLocalStats(entry.path, control)
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF ->
                localEngine.computeSafStats(entry.uriString ?: entry.path, control)
            else -> {
                if (!entry.isDirectory) {
                    entry.sizeBytes.coerceAtLeast(0L) to 1
                } else {
                    var totalBytes = 0L
                    var fileCount = 0
                    val queue = ArrayDeque<String>()
                    queue.addLast(entry.path)
                    var visitedDirs = 0
                    while (queue.isNotEmpty() && visitedDirs < 64) {
                        control.checkCancelled()
                        val dirPath = queue.removeFirst()
                        visitedDirs++
                        val children = listDirectory(entry.sourceType, dirPath, entry.connectionId)
                            .getOrNull() ?: continue
                        for (child in children) {
                            control.checkCancelled()
                            if (child.isDirectory) {
                                queue.addLast(child.path)
                            } else {
                                totalBytes += child.sizeBytes.coerceAtLeast(0L)
                                fileCount++
                            }
                        }
                    }
                    totalBytes to fileCount.coerceAtLeast(1)
                }
            }
        }
    }

    suspend fun calculateEntriesProperties(
        rawEntries: List<FileEntry>,
        onProgress: (SelectionSizeStats) -> Unit
    ): SelectionSizeStats = withContext(Dispatchers.IO) {
        if (rawEntries.isEmpty()) {
            return@withContext SelectionSizeStats(isComplete = true).also(onProgress)
        }

        // Deduplicate entries and skip items nested inside another selected folder (e.g., Search selection)
        val distinctEntries = rawEntries.distinctBy { "${it.sourceType}:${it.connectionId}:${it.uriString ?: it.path}" }
        val localDirPrefixes = distinctEntries
            .filter { it.isDirectory && it.sourceType == StorageSourceType.LOCAL_PATH }
            .map { runCatching { File(it.path).canonicalPath }.getOrDefault(it.path).trimEnd(File.separatorChar) + File.separator }
        val remoteDirPrefixes = distinctEntries
            .filter { it.isDirectory && it.sourceType.isRemote() }
            .map { Triple(it.sourceType, it.connectionId, it.path.trimEnd('/') + "/") }

        val entries = distinctEntries.filter { candidate ->
            when {
                candidate.sourceType == StorageSourceType.LOCAL_PATH -> {
                    val candidatePath = runCatching { File(candidate.path).canonicalPath }.getOrDefault(candidate.path)
                    localDirPrefixes.none { prefix ->
                        val selfPrefix = candidatePath.trimEnd(File.separatorChar) + File.separator
                        prefix != selfPrefix && candidatePath.startsWith(prefix)
                    }
                }
                candidate.sourceType.isRemote() -> {
                    val candidatePath = candidate.path.trimEnd('/')
                    remoteDirPrefixes.none { (st, cid, prefix) ->
                        st == candidate.sourceType &&
                            cid == candidate.connectionId &&
                            prefix != "$candidatePath/" &&
                            candidatePath.startsWith(prefix)
                    }
                }
                else -> true
            }
        }

        var totalBytes = 0L
        var fileCount = 0
        var subfolderCount = 0
        var errorMessage: String? = null

        for (fileEntry in entries) {
            coroutineContext.ensureActive()
            if (!fileEntry.isDirectory) {
                totalBytes += fileEntry.sizeBytes.coerceAtLeast(0L)
                fileCount++
            }
        }

        val dirEntries = entries.filter { it.isDirectory }
        if (dirEntries.isEmpty()) {
            return@withContext SelectionSizeStats(
                totalBytes = totalBytes,
                fileCount = fileCount,
                subfolderCount = 0,
                isComplete = true
            ).also(onProgress)
        }

        onProgress(
            SelectionSizeStats(
                totalBytes = totalBytes,
                fileCount = fileCount,
                subfolderCount = 0,
                isComplete = false
            )
        )

        for (dirEntry in dirEntries) {
            coroutineContext.ensureActive()
            when (dirEntry.sourceType) {
                StorageSourceType.LOCAL_PATH -> {
                    runCatching {
                        localEngine.computeLocalRecursiveStats(dirEntry.path) { dBytes, dFiles, dFolders ->
                            totalBytes += dBytes
                            fileCount += dFiles
                            subfolderCount += dFolders
                            onProgress(
                                SelectionSizeStats(
                                    totalBytes = totalBytes,
                                    fileCount = fileCount,
                                    subfolderCount = subfolderCount,
                                    isComplete = false,
                                    errorMessage = errorMessage
                                )
                            )
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        if (errorMessage == null) errorMessage = err.message ?: "Some folders could not be read"
                    }
                }
                StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                    runCatching {
                        localEngine.computeSafRecursiveStats(dirEntry.uriString ?: dirEntry.path) { dBytes, dFiles, dFolders ->
                            totalBytes += dBytes
                            fileCount += dFiles
                            subfolderCount += dFolders
                            onProgress(
                                SelectionSizeStats(
                                    totalBytes = totalBytes,
                                    fileCount = fileCount,
                                    subfolderCount = subfolderCount,
                                    isComplete = false,
                                    errorMessage = errorMessage
                                )
                            )
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        if (errorMessage == null) errorMessage = err.message ?: "Some folders could not be read"
                    }
                }
                else -> {
                    val queue = ArrayDeque<String>()
                    val visitedRemoteDirs = HashSet<String>()
                    val rootClean = dirEntry.path.trimEnd('/')
                    visitedRemoteDirs.add(rootClean)
                    queue.addLast(dirEntry.path)
                    var lastRemoteEmitMs = System.currentTimeMillis()
                    while (queue.isNotEmpty()) {
                        coroutineContext.ensureActive()
                        val dirPath = queue.removeFirst()
                        val listRes = listDirectory(dirEntry.sourceType, dirPath, dirEntry.connectionId)
                        if (listRes.isFailure) {
                            val err = listRes.exceptionOrNull()
                            if (err is CancellationException) throw err
                            if (errorMessage == null) {
                                errorMessage = err?.message ?: "Some remote subfolders could not be read"
                            }
                            continue
                        }
                        val children = listRes.getOrDefault(emptyList())
                        for (child in children) {
                            coroutineContext.ensureActive()
                            if (child.isDirectory) {
                                val normalized = child.path.trimEnd('/')
                                if (visitedRemoteDirs.add(normalized)) {
                                    subfolderCount++
                                    queue.addLast(child.path)
                                }
                            } else {
                                totalBytes += child.sizeBytes.coerceAtLeast(0L)
                                fileCount++
                            }
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastRemoteEmitMs >= 100L) {
                            lastRemoteEmitMs = now
                            onProgress(
                                SelectionSizeStats(
                                    totalBytes = totalBytes,
                                    fileCount = fileCount,
                                    subfolderCount = subfolderCount,
                                    isComplete = false,
                                    errorMessage = errorMessage
                                )
                            )
                        }
                    }
                }
            }
        }

        val finalStats = SelectionSizeStats(
            totalBytes = totalBytes,
            fileCount = fileCount,
            subfolderCount = subfolderCount,
            isComplete = true,
            errorMessage = errorMessage
        )
        onProgress(finalStats)
        finalStats
    }

    private interface PasteConflictCoordinator {
        suspend fun resolve(
            sourceName: String,
            sourceSizeBytes: Long,
            sourceLastModifiedMs: Long,
            existingSizeBytes: Long?,
            existingLastModifiedMs: Long?,
            isDirectory: Boolean,
            isSameFile: Boolean,
            remainingItems: Int
        ): ConflictResolution
    }

    private fun createPasteConflictCoordinator(control: TransferControl): PasteConflictCoordinator {
        val conflictLock = Mutex()
        var batchConflictResolution: ConflictResolution? = null
        return object : PasteConflictCoordinator {
            override suspend fun resolve(
                sourceName: String,
                sourceSizeBytes: Long,
                sourceLastModifiedMs: Long,
                existingSizeBytes: Long?,
                existingLastModifiedMs: Long?,
                isDirectory: Boolean,
                isSameFile: Boolean,
                remainingItems: Int
            ): ConflictResolution {
                control.checkCancelled()
                return conflictLock.withLock {
                    control.checkCancelled()
                    val saved = batchConflictResolution
                    if (saved != null) {
                        return@withLock if (isSameFile && saved == ConflictResolution.REPLACE) {
                            ConflictResolution.KEEP_BOTH
                        } else {
                            saved
                        }
                    }
                    val deferred = CompletableDeferred<ConflictDecision?>()
                    pendingConflictDeferred = deferred
                    _activeConflictFlow.value = PasteConflictPrompt(
                        id = UUID.randomUUID().toString(),
                        sourceName = sourceName,
                        sourceSizeBytes = sourceSizeBytes,
                        sourceLastModifiedMs = sourceLastModifiedMs,
                        existingSizeBytes = existingSizeBytes,
                        existingLastModifiedMs = existingLastModifiedMs,
                        isDirectory = isDirectory,
                        isSameFile = isSameFile,
                        remainingItems = remainingItems
                    )
                    val decision = try {
                        deferred.await()
                    } finally {
                        if (pendingConflictDeferred === deferred) {
                            pendingConflictDeferred = null
                        }
                        _activeConflictFlow.value = null
                    } ?: throw CancellationException("Transfer cancelled")
                    if (decision.applyToAll) {
                        batchConflictResolution = decision.resolution
                    }
                    if (isSameFile && decision.resolution == ConflictResolution.REPLACE) {
                        ConflictResolution.KEEP_BOTH
                    } else {
                        decision.resolution
                    }
                }
            }
        }
    }

    private suspend fun copyOrMoveEntry(
        entry: FileEntry,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        isCut: Boolean,
        tracker: TransferProgressTracker,
        conflictCoordinator: PasteConflictCoordinator,
        remainingItems: Int
    ): Result<Boolean> {
        tracker.control.checkCancelled()

        // Fast path for Local -> Local with recursive conflict checks, byte progress & cancellation
        if (entry.sourceType == StorageSourceType.LOCAL_PATH && destSourceType == StorageSourceType.LOCAL_PATH) {
            return localEngine.copyOrMoveLocal(
                sourcePath = entry.path,
                destDirPath = destDirPath,
                move = isCut,
                control = tracker.control,
                onConflict = { srcFile, existingDestFile ->
                    val isSame = runCatching {
                        srcFile.canonicalFile == existingDestFile.canonicalFile
                    }.getOrDefault(false)
                    conflictCoordinator.resolve(
                        sourceName = srcFile.name,
                        sourceSizeBytes = if (srcFile.isDirectory) 0L else srcFile.length(),
                        sourceLastModifiedMs = srcFile.lastModified(),
                        existingSizeBytes = if (existingDestFile.isDirectory) null else existingDestFile.length(),
                        existingLastModifiedMs = existingDestFile.lastModified(),
                        isDirectory = srcFile.isDirectory,
                        isSameFile = isSame,
                        remainingItems = remainingItems
                    )
                },
                onFileStart = { tracker.onFileStarted(it) },
                onBytesDelta = { tracker.onBytesDelta(it) }
            ).onSuccess { executed ->
                if (executed) tracker.onFileFinished()
            }
        }

        // Guard against pasting a folder inside itself on the same source
        if (entry.isDirectory && entry.sourceType == destSourceType && entry.connectionId == destConnectionId) {
            val cleanSrc = entry.path.trimEnd('/')
            val cleanDest = destDirPath.trimEnd('/')
            if (cleanDest == cleanSrc || cleanDest.startsWith("$cleanSrc/")) {
                return Result.failure(IllegalArgumentException("Cannot paste '${entry.name}' inside itself."))
            }
        }

        return if (entry.isDirectory) {
            copyOrMoveDirectoryCrossSource(
                dirEntry = entry,
                destSourceType = destSourceType,
                destParentPath = destDirPath,
                destConnectionId = destConnectionId,
                isCut = isCut,
                tracker = tracker,
                conflictCoordinator = conflictCoordinator,
                remainingItems = remainingItems
            )
        } else {
            copyOrMoveFileCrossSource(
                entry = entry,
                destSourceType = destSourceType,
                destDirPath = destDirPath,
                destConnectionId = destConnectionId,
                isCut = isCut,
                tracker = tracker,
                conflictCoordinator = conflictCoordinator,
                remainingItems = remainingItems
            )
        }
    }

    private data class ExistingDestMatch(
        val name: String,
        val isDirectory: Boolean,
        val sizeBytes: Long?,
        val lastModifiedMs: Long?,
        val pathOrUri: String
    )

    private suspend fun findExistingInDestination(
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        targetName: String,
        cachedDestChildren: List<FileEntry>? = null
    ): Pair<ExistingDestMatch?, List<FileEntry>?> {
        return when (destSourceType) {
            StorageSourceType.LOCAL_PATH -> {
                val destDir = File(destDirPath).canonicalFile
                val candidate = File(destDir, targetName)
                val match = if (candidate.exists()) {
                    ExistingDestMatch(
                        name = candidate.name,
                        isDirectory = candidate.isDirectory,
                        sizeBytes = if (candidate.isDirectory) null else candidate.length(),
                        lastModifiedMs = candidate.lastModified(),
                        pathOrUri = candidate.canonicalPath
                    )
                } else null
                match to null
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                val list = cachedDestChildren
                    ?: listDirectory(destSourceType, destDirPath, destConnectionId).getOrThrow()
                val found = list.firstOrNull { it.name == targetName }
                    ?: list.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                val match = found?.let {
                    ExistingDestMatch(
                        name = it.name,
                        isDirectory = it.isDirectory,
                        sizeBytes = if (it.isDirectory) null else it.sizeBytes,
                        lastModifiedMs = it.lastModifiedMs,
                        pathOrUri = it.uriString ?: it.path
                    )
                }
                match to list
            }
            else -> {
                val list = cachedDestChildren
                    ?: listDirectory(destSourceType, destDirPath, destConnectionId).getOrThrow()
                val found = list.firstOrNull { it.name.equals(targetName, ignoreCase = false) }
                    ?: if (destSourceType == StorageSourceType.SMB) {
                        list.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                    } else null
                val match = found?.let {
                    ExistingDestMatch(
                        name = it.name,
                        isDirectory = it.isDirectory,
                        sizeBytes = if (it.isDirectory) null else it.sizeBytes,
                        lastModifiedMs = it.lastModifiedMs,
                        pathOrUri = it.path
                    )
                }
                match to list
            }
        }
    }

    private suspend fun resolveUniqueDestName(
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        rawName: String,
        cachedDestChildren: List<FileEntry>?
    ): String {
        return when (destSourceType) {
            StorageSourceType.LOCAL_PATH -> {
                val destDir = File(destDirPath).canonicalFile
                FileUtils.nextAvailableName(rawName) { candidate -> File(destDir, candidate).exists() }
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                val list = cachedDestChildren
                    ?: listDirectory(destSourceType, destDirPath, destConnectionId).getOrNull().orEmpty()
                val existingNames = list.map { it.name }
                FileUtils.nextAvailableName(rawName) { candidate ->
                    existingNames.any { it.equals(candidate, ignoreCase = true) }
                }
            }
            else -> {
                val list = cachedDestChildren
                    ?: listDirectory(destSourceType, destDirPath, destConnectionId).getOrNull().orEmpty()
                val existingNames = list.map { it.name }
                val ignoreCase = destSourceType == StorageSourceType.SMB
                FileUtils.nextAvailableName(rawName) { candidate ->
                    existingNames.any { it.equals(candidate, ignoreCase = ignoreCase) }
                }
            }
        }
    }

    private suspend fun copyOrMoveDirectoryCrossSource(
        dirEntry: FileEntry,
        destSourceType: StorageSourceType,
        destParentPath: String,
        destConnectionId: Long?,
        isCut: Boolean,
        tracker: TransferProgressTracker,
        conflictCoordinator: PasteConflictCoordinator,
        remainingItems: Int
    ): Result<Boolean> {
        tracker.control.checkCancelled()
        val safeName = FileUtils.sanitizeSingleName(dirEntry.name)
            ?: return Result.failure(IllegalArgumentException("Invalid folder name: ${dirEntry.name}"))

        val srcParent = dirEntry.path.trimEnd('/').substringBeforeLast('/', "")
        val sameRemoteDir = dirEntry.sourceType == destSourceType &&
            dirEntry.connectionId == destConnectionId &&
            srcParent == destParentPath.trimEnd('/')
        if (sameRemoteDir && isCut) {
            return Result.success(false)
        }

        val srcKey = if (dirEntry.sourceType == StorageSourceType.SAF_TREE || dirEntry.sourceType == StorageSourceType.CLOUD_SAF) {
            dirEntry.uriString ?: dirEntry.path
        } else {
            dirEntry.path
        }
        val (existingMatch, destChildren) = findExistingInDestination(
            destSourceType = destSourceType,
            destDirPath = destParentPath,
            destConnectionId = destConnectionId,
            targetName = safeName
        )

        var mergeIntoExisting = false
        val targetFolderName: String = if (existingMatch != null) {
            val isSameFolder = dirEntry.sourceType == destSourceType &&
                dirEntry.connectionId == destConnectionId &&
                srcKey.trimEnd('/') == existingMatch.pathOrUri.trimEnd('/')
            val decision = conflictCoordinator.resolve(
                sourceName = safeName,
                sourceSizeBytes = 0L,
                sourceLastModifiedMs = dirEntry.lastModifiedMs,
                existingSizeBytes = existingMatch.sizeBytes,
                existingLastModifiedMs = existingMatch.lastModifiedMs,
                isDirectory = true,
                isSameFile = isSameFolder,
                remainingItems = remainingItems
            )
            when (decision) {
                ConflictResolution.SKIP -> return Result.success(false)
                ConflictResolution.KEEP_BOTH -> {
                    resolveUniqueDestName(destSourceType, destParentPath, destConnectionId, safeName, destChildren)
                }
                ConflictResolution.REPLACE -> {
                    if (!existingMatch.isDirectory) {
                        return Result.failure(
                            IllegalStateException("Cannot replace file '${existingMatch.name}' with folder '$safeName'.")
                        )
                    }
                    mergeIntoExisting = true
                    existingMatch.name
                }
            }
        } else {
            safeName
        }

        val createdDestPath: String = when (destSourceType) {
            StorageSourceType.LOCAL_PATH -> {
                val destDir = File(destParentPath).canonicalFile
                val target = File(destDir, targetFolderName).canonicalFile
                if (!target.exists() && !target.mkdirs()) {
                    return Result.failure(
                        SecurityException("Could not create folder '${target.name}'. Check Full Internal Storage Access permission.")
                    )
                }
                target.absolutePath
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                val res = localEngine.createSafDirectoryReturningUri(destParentPath, targetFolderName)
                if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
                res.getOrThrow()
            }
            else -> {
                if (!mergeIntoExisting) {
                    val res = createDirectory(destSourceType, destParentPath, targetFolderName, destConnectionId)
                    if (res.isFailure) {
                        val existing = listDirectory(destSourceType, destParentPath, destConnectionId)
                            .getOrNull()?.firstOrNull { it.isDirectory && it.name == targetFolderName }
                        if (existing == null) return Result.failure(res.exceptionOrNull()!!)
                    }
                }
                val cleanParent = destParentPath.trimEnd('/')
                if (cleanParent.isEmpty()) "/$targetFolderName" else "$cleanParent/$targetFolderName"
            }
        }

        val srcPath = dirEntry.uriString.takeIf {
            dirEntry.sourceType == StorageSourceType.SAF_TREE || dirEntry.sourceType == StorageSourceType.CLOUD_SAF
        } ?: dirEntry.path

        val childrenResult = listDirectory(dirEntry.sourceType, srcPath, dirEntry.connectionId)
        if (childrenResult.isFailure) {
            return Result.failure(childrenResult.exceptionOrNull()!!)
        }
        val children = childrenResult.getOrDefault(emptyList())
        var anyChildSkipped = false
        for ((cIdx, child) in children.withIndex()) {
            tracker.control.checkCancelled()
            val childRes = copyOrMoveEntry(
                entry = child,
                destSourceType = destSourceType,
                destDirPath = createdDestPath,
                destConnectionId = destConnectionId,
                isCut = false,
                tracker = tracker,
                conflictCoordinator = conflictCoordinator,
                remainingItems = remainingItems + (children.size - cIdx - 1)
            )
            if (childRes.isFailure) return Result.failure(childRes.exceptionOrNull()!!)
            if (!childRes.getOrDefault(true)) anyChildSkipped = true
        }

        if (isCut && !anyChildSkipped) {
            tracker.control.checkCancelled()
            val delRes = deleteEntry(dirEntry)
            if (delRes.isFailure) return Result.failure(delRes.exceptionOrNull()!!)
        }
        return Result.success(true)
    }

    private suspend fun copyOrMoveFileCrossSource(
        entry: FileEntry,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        isCut: Boolean,
        tracker: TransferProgressTracker,
        conflictCoordinator: PasteConflictCoordinator,
        remainingItems: Int
    ): Result<Boolean> {
        tracker.control.checkCancelled()
        tracker.onFileStarted(entry.name)

        val safeName = FileUtils.sanitizeSingleName(entry.name)
            ?: return Result.failure(IllegalArgumentException("Invalid file name: ${entry.name}"))

        val srcParent = entry.path.trimEnd('/').substringBeforeLast('/', "")
        val sameFolder = entry.sourceType == destSourceType &&
            entry.connectionId == destConnectionId &&
            srcParent == destDirPath.trimEnd('/')
        if (sameFolder && isCut) {
            tracker.onFileFinished()
            return Result.success(false)
        }

        val (existingMatch, destChildren) = findExistingInDestination(
            destSourceType = destSourceType,
            destDirPath = destDirPath,
            destConnectionId = destConnectionId,
            targetName = safeName
        )

        val srcKey = if (entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF) {
            entry.uriString ?: entry.path
        } else {
            entry.path
        }
        val destFileName: String = if (existingMatch != null) {
            val isSameFile = entry.sourceType == destSourceType &&
                entry.connectionId == destConnectionId &&
                srcKey.trimEnd('/') == existingMatch.pathOrUri.trimEnd('/')
            val decision = conflictCoordinator.resolve(
                sourceName = safeName,
                sourceSizeBytes = entry.sizeBytes,
                sourceLastModifiedMs = entry.lastModifiedMs,
                existingSizeBytes = existingMatch.sizeBytes,
                existingLastModifiedMs = existingMatch.lastModifiedMs,
                isDirectory = false,
                isSameFile = isSameFile,
                remainingItems = remainingItems
            )
            when (decision) {
                ConflictResolution.SKIP -> return Result.success(false)
                ConflictResolution.KEEP_BOTH -> {
                    resolveUniqueDestName(destSourceType, destDirPath, destConnectionId, safeName, destChildren)
                }
                ConflictResolution.REPLACE -> {
                    if (existingMatch.isDirectory) {
                        return Result.failure(
                            IllegalStateException("Cannot replace folder '${existingMatch.name}' with file '$safeName'.")
                        )
                    }
                    existingMatch.name
                }
            }
        } else {
            safeName
        }

        val tempDir = File(context.cacheDir, "skyfiles_transfer").apply { mkdirs() }
        var tempFile: File? = null

        try {
            val transferResult: Result<Unit> = when (entry.sourceType) {
                StorageSourceType.LOCAL_PATH -> {
                    val srcFile = File(entry.path)
                    if (!srcFile.exists() || !srcFile.canRead()) {
                        Result.failure(IllegalStateException("Cannot read local file '${entry.name}'."))
                    } else {
                        writeFromLocalFileToDest(
                            srcFile = srcFile,
                            fileName = destFileName,
                            mimeType = entry.mimeType,
                            destSourceType = destSourceType,
                            destDirPath = destDirPath,
                            destConnectionId = destConnectionId,
                            tracker = tracker,
                            overwrite = true
                        )
                    }
                }
                StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                    val uriStr = entry.uriString ?: entry.path
                    when (destSourceType) {
                        StorageSourceType.LOCAL_PATH -> {
                            val stream = localEngine.openSafInputStream(uriStr)
                                ?: return Result.failure(IllegalStateException("Cannot open '${entry.name}'."))
                            stream.use { input ->
                                localEngine.writeStreamToLocalDir(
                                    destDirPath = destDirPath,
                                    fileName = destFileName,
                                    inputStream = input,
                                    control = tracker.control,
                                    onBytesDelta = { tracker.onBytesDelta(it) },
                                    overwrite = true
                                ).map { }
                            }
                        }
                        StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                            val stream = localEngine.openSafInputStream(uriStr)
                                ?: return Result.failure(IllegalStateException("Cannot open '${entry.name}'."))
                            stream.use { input ->
                                localEngine.writeStreamToSafDir(
                                    destTreeUriString = destDirPath,
                                    fileName = destFileName,
                                    mimeType = entry.mimeType,
                                    inputStream = input,
                                    control = tracker.control,
                                    onBytesDelta = { tracker.onBytesDelta(it) },
                                    overwrite = true
                                )
                            }
                        }
                        else -> {
                            val conn = destConnectionId?.let { getNetworkConnection(it) }
                                ?: return Result.failure(IllegalStateException("Destination connection not found."))
                            val stream = localEngine.openSafInputStream(uriStr)
                                ?: return Result.failure(IllegalStateException("Cannot open '${entry.name}'."))
                            stream.use { input ->
                                uploadStreamToRemote(
                                    destSourceType = destSourceType,
                                    conn = conn,
                                    destDirPath = destDirPath,
                                    fileName = destFileName,
                                    inputStream = input,
                                    control = tracker.control,
                                    onBytesDelta = { tracker.onBytesDelta(it) },
                                    uniqueIfExists = false
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (destSourceType == StorageSourceType.LOCAL_PATH && !isCut) {
                        val destDir = File(destDirPath).canonicalFile
                        if (!destDir.exists() && !destDir.mkdirs()) {
                            return Result.failure(
                                SecurityException("Cannot create folder '${destDir.name}'. Check Full Internal Storage Access permission.")
                            )
                        }
                        val targetFile = File(destDir, destFileName).canonicalFile
                        downloadRemoteToFile(
                            entry = entry,
                            destFile = targetFile,
                            control = tracker.control,
                            onBytesDelta = { tracker.onBytesDelta(it) }
                        ).map { }
                    } else {
                        val staging = File.createTempFile("xfer_", "_$safeName", tempDir)
                        tempFile = staging
                        val dlRes = downloadRemoteToFile(
                            entry = entry,
                            destFile = staging,
                            control = tracker.control,
                            onBytesDelta = { tracker.onBytesDelta(it) }
                        )
                        if (dlRes.isFailure) {
                            Result.failure(dlRes.exceptionOrNull()!!)
                        } else {
                            writeFromLocalFileToDest(
                                srcFile = staging,
                                fileName = destFileName,
                                mimeType = entry.mimeType,
                                destSourceType = destSourceType,
                                destDirPath = destDirPath,
                                destConnectionId = destConnectionId,
                                tracker = tracker,
                                overwrite = true
                            )
                        }
                    }
                }
            }

            if (transferResult.isFailure) return Result.failure(transferResult.exceptionOrNull()!!)
            tracker.onFileFinished()
            if (isCut) {
                tracker.control.checkCancelled()
                val delRes = deleteEntry(entry)
                if (delRes.isFailure) return Result.failure(delRes.exceptionOrNull()!!)
            }
            return Result.success(true)
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    private suspend fun writeFromLocalFileToDest(
        srcFile: File,
        fileName: String,
        mimeType: String,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        tracker: TransferProgressTracker,
        overwrite: Boolean
    ): Result<Unit> {
        return when (destSourceType) {
            StorageSourceType.LOCAL_PATH -> {
                srcFile.inputStream().use { input ->
                    localEngine.writeStreamToLocalDir(
                        destDirPath = destDirPath,
                        fileName = fileName,
                        inputStream = input,
                        control = tracker.control,
                        onBytesDelta = { tracker.onBytesDelta(it) },
                        overwrite = overwrite
                    ).map { }
                }
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                srcFile.inputStream().use { input ->
                    localEngine.writeStreamToSafDir(
                        destTreeUriString = destDirPath,
                        fileName = fileName,
                        mimeType = mimeType,
                        inputStream = input,
                        control = tracker.control,
                        onBytesDelta = { tracker.onBytesDelta(it) },
                        overwrite = overwrite
                    )
                }
            }
            else -> {
                val conn = destConnectionId?.let { getNetworkConnection(it) }
                    ?: return Result.failure(IllegalStateException("Destination connection not found."))
                srcFile.inputStream().use { input ->
                    uploadStreamToRemote(
                        destSourceType = destSourceType,
                        conn = conn,
                        destDirPath = destDirPath,
                        fileName = fileName,
                        inputStream = input,
                        control = tracker.control,
                        onBytesDelta = { tracker.onBytesDelta(it) },
                        uniqueIfExists = false
                    )
                }
            }
        }
    }

    // =========================================================================
    // ZIP & 7Z Archive Handling (Inspect, Extract, Compress)
    // =========================================================================

    suspend fun prepareLocalArchiveFile(
        entry: FileEntry,
        control: TransferControl? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        when (entry.sourceType) {
            StorageSourceType.LOCAL_PATH -> {
                val file = File(entry.path)
                if (file.exists() && file.canRead()) Result.success(file)
                else Result.failure(IllegalStateException("Cannot read '${entry.name}'."))
            }
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> runCatching {
                control?.checkCancelled()
                val cacheDir = File(context.cacheDir, "skyfiles_archive_cache").apply { mkdirs() }
                val safeName = FileUtils.sanitizeSingleName(entry.name) ?: "archive.zip"
                val key = "${entry.id.hashCode().toUInt()}_${entry.sizeBytes}_${entry.lastModifiedMs}_$safeName"
                val cached = File(cacheDir, key)
                if (!cached.exists() || (entry.sizeBytes > 0L && cached.length() != entry.sizeBytes)) {
                    val uriStr = entry.uriString ?: entry.path
                    val input = localEngine.openSafInputStream(uriStr)
                        ?: throw IllegalStateException("Cannot open '${entry.name}'.")
                    input.use { stream ->
                        cached.outputStream().use { out ->
                            TransferStreamHelper.copyWithProgress(stream, out, control, null)
                        }
                    }
                }
                cached
            }
            else -> downloadRemoteToCache(entry, control)
        }
    }

    suspend fun inspectArchiveEntry(
        entry: FileEntry,
        password: String? = null,
        control: TransferControl? = null
    ): Result<Pair<File, ArchiveInspection>> = withContext(Dispatchers.IO) {
        val localRes = prepareLocalArchiveFile(entry, control)
        if (localRes.isFailure) return@withContext Result.failure(localRes.exceptionOrNull()!!)
        val localFile = localRes.getOrThrow()
        ArchiveEngine.inspectArchive(localFile, password).map { localFile to it }
    }

    suspend fun extractArchiveSingleEntryToCache(
        archiveLocalFile: File,
        entryFullPath: String,
        entryName: String,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "skyfiles_archive_preview").apply { mkdirs() }
        val safeName = FileUtils.sanitizeSingleName(entryName) ?: "extracted_${System.currentTimeMillis()}"
        val destFile = File(outDir, "${archiveLocalFile.name.hashCode().toUInt()}_${entryFullPath.hashCode().toUInt()}_$safeName")
        ArchiveEngine.extractSingleEntryToFile(archiveLocalFile, entryFullPath, destFile, password)
    }

    fun startExtractArchive(
        archiveEntry: FileEntry,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?,
        extractIntoSubfolder: Boolean,
        password: String? = null
    ) {
        if (activeTransferJob?.isActive == true) {
            _transferEvents.tryEmit(TransferFinishedEvent("A transfer is already in progress", false, false))
            return
        }
        val control = TransferControl()
        activeTransferControl = control

        activeTransferJob = transferScope.launch {
            val notifId = notificationManager.nextNotificationId()
            activeNotificationId = notifId
            var wasCancelled = false
            var errorMsg: String? = null
            var extractedCount = 0
            var tempStageDir: File? = null

            val initProgress = TransferProgress(
                title = "Extracting ${archiveEntry.name}",
                detail = "Preparing archive...",
                isIndeterminate = true
            )
            _transferProgressFlow.value = initProgress
            notificationManager.notifyProgress(notifId, initProgress)

            try {
                val localFile = prepareLocalArchiveFile(archiveEntry, control).getOrThrow()
                val inspection = ArchiveEngine.inspectArchive(localFile, password).getOrThrow()
                val totalWorkBytes = inspection.totalUncompressedBytes.coerceAtLeast(1L)
                val totalFiles = inspection.entries.count { !it.isDirectory }.coerceAtLeast(1)
                val doneBytes = AtomicLong(0L)
                val doneFiles = AtomicInteger(0)
                var currentName = archiveEntry.name
                var lastEmit = 0L

                fun emitProgress(force: Boolean) {
                    if (control.isCancelled.get()) return
                    val now = SystemClock.elapsedRealtime()
                    if (!force && now - lastEmit < 120L) return
                    lastEmit = now
                    val bytes = doneBytes.get().coerceAtMost(totalWorkBytes)
                    val pct = ((bytes.toFloat() / totalWorkBytes.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    val p = TransferProgress(
                        title = "Extracting (${doneFiles.get()}/$totalFiles) • $pct%",
                        detail = currentName,
                        bytesTransferred = bytes,
                        totalBytes = totalWorkBytes,
                        completedItems = doneFiles.get(),
                        totalItems = totalFiles
                    )
                    _transferProgressFlow.value = p
                    notificationManager.notifyProgress(notifId, p)
                }

                val folderBaseName = archiveEntry.name.substringBeforeLast('.', archiveEntry.name).ifBlank { "Extracted" }

                val directLocalTarget: File? = if (destSourceType == StorageSourceType.LOCAL_PATH) {
                    val baseDir = File(destDirPath).canonicalFile
                    if (!baseDir.exists() && !baseDir.mkdirs()) {
                        throw SecurityException("Cannot write to '${baseDir.name}'. Check Full Internal Storage Access permission.")
                    }
                    if (extractIntoSubfolder) {
                        val subName = FileUtils.nextAvailableName(folderBaseName) { File(baseDir, it).exists() }
                        File(baseDir, subName).apply { mkdirs() }
                    } else {
                        baseDir
                    }
                } else null

                val extractDir = directLocalTarget ?: File(
                    context.cacheDir,
                    "skyfiles_extract_${System.currentTimeMillis()}"
                ).also {
                    it.mkdirs()
                    tempStageDir = it
                }

                extractedCount = ArchiveEngine.extractAll(
                    archiveFile = localFile,
                    destDir = extractDir,
                    password = password,
                    control = control,
                    onEntryStart = { name ->
                        currentName = name
                        emitProgress(true)
                    },
                    onBytesDelta = { delta ->
                        doneBytes.addAndGet(delta)
                        emitProgress(false)
                    },
                    onEntryFinished = {
                        doneFiles.incrementAndGet()
                        emitProgress(true)
                    }
                ).getOrThrow()

                if (directLocalTarget == null) {
                    // Upload extracted tree into SAF or Remote destination
                    val targetParentForChildren = if (extractIntoSubfolder) {
                        val uniqueFolderName = resolveUniqueDestName(
                            destSourceType = destSourceType,
                            destDirPath = destDirPath,
                            destConnectionId = destConnectionId,
                            rawName = folderBaseName,
                            cachedDestChildren = null
                        )
                        when (destSourceType) {
                            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                                localEngine.createSafDirectoryReturningUri(destDirPath, uniqueFolderName).getOrThrow()
                            }
                            else -> {
                                createDirectory(destSourceType, destDirPath, uniqueFolderName, destConnectionId).getOrThrow()
                                val cleanParent = destDirPath.trimEnd('/')
                                if (cleanParent.isEmpty()) "/$uniqueFolderName" else "$cleanParent/$uniqueFolderName"
                            }
                        }
                    } else {
                        destDirPath
                    }

                    val children = extractDir.listFiles().orEmpty()
                    val dummyTracker = object : TransferProgressTracker {
                        override val control: TransferControl = control
                        override fun onFileStarted(name: String) {
                            currentName = "Uploading $name"
                            emitProgress(true)
                        }
                        override fun onBytesDelta(delta: Long) = Unit
                        override fun onFileFinished() = Unit
                    }
                    for (child in children) {
                        control.checkCancelled()
                        uploadLocalTreeForArchive(
                            localNode = child,
                            destSourceType = destSourceType,
                            destParentPath = targetParentForChildren,
                            destConnectionId = destConnectionId,
                            tracker = dummyTracker
                        )
                    }
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } catch (t: Throwable) {
                errorMsg = t.message ?: "Extraction failed"
            } finally {
                runCatching { tempStageDir?.deleteRecursively() }
                _transferProgressFlow.value = null
                activeTransferControl = null
                activeNotificationId = null
                activeTransferJob = null

                if (wasCancelled) {
                    notificationManager.cancel(notifId)
                    _transferEvents.tryEmit(TransferFinishedEvent("Extraction cancelled", false, true))
                } else if (errorMsg == null) {
                    val msg = "Extracted $extractedCount file(s) from ${archiveEntry.name}"
                    notificationManager.notifyComplete(notifId, msg, "Extraction complete", true)
                    _transferEvents.tryEmit(TransferFinishedEvent(msg, true, false))
                } else {
                    notificationManager.notifyComplete(notifId, "Extraction failed", errorMsg!!, false)
                    _transferEvents.tryEmit(TransferFinishedEvent(errorMsg!!, false, false))
                }
            }
        }
    }

    private suspend fun uploadLocalTreeForArchive(
        localNode: File,
        destSourceType: StorageSourceType,
        destParentPath: String,
        destConnectionId: Long?,
        tracker: TransferProgressTracker
    ) {
        tracker.control.checkCancelled()
        if (localNode.isDirectory) {
            val createdDest = when (destSourceType) {
                StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                    localEngine.createSafDirectoryReturningUri(destParentPath, localNode.name).getOrThrow()
                }
                else -> {
                    val res = createDirectory(destSourceType, destParentPath, localNode.name, destConnectionId)
                    if (res.isFailure) {
                        val existing = listDirectory(destSourceType, destParentPath, destConnectionId)
                            .getOrNull()?.firstOrNull { it.isDirectory && it.name == localNode.name }
                        if (existing == null) throw res.exceptionOrNull()!!
                    }
                    val cleanParent = destParentPath.trimEnd('/')
                    if (cleanParent.isEmpty()) "/${localNode.name}" else "$cleanParent/${localNode.name}"
                }
            }
            for (child in localNode.listFiles().orEmpty()) {
                uploadLocalTreeForArchive(child, destSourceType, createdDest, destConnectionId, tracker)
            }
        } else {
            tracker.onFileStarted(localNode.name)
            writeFromLocalFileToDest(
                srcFile = localNode,
                fileName = localNode.name,
                mimeType = FileUtils.inferMimeType(localNode.name, false),
                destSourceType = destSourceType,
                destDirPath = destParentPath,
                destConnectionId = destConnectionId,
                tracker = tracker,
                overwrite = false
            ).getOrThrow()
            tracker.onFileFinished()
        }
    }

    fun startCompressEntries(
        entries: List<FileEntry>,
        archiveBaseName: String,
        format: ArchiveFormat,
        destSourceType: StorageSourceType,
        destDirPath: String,
        destConnectionId: Long?
    ) {
        if (entries.isEmpty()) return
        if (activeTransferJob?.isActive == true) {
            _transferEvents.tryEmit(TransferFinishedEvent("A transfer is already in progress", false, false))
            return
        }

        val control = TransferControl()
        activeTransferControl = control

        activeTransferJob = transferScope.launch {
            val notifId = notificationManager.nextNotificationId()
            activeNotificationId = notifId
            val cleanBase = FileUtils.sanitizeSingleName(archiveBaseName.removeSuffix(".zip").removeSuffix(".7z"))
                ?: "Archive_${System.currentTimeMillis()}"
            val rawArchiveName = "$cleanBase.${format.extension}"

            val initProgress = TransferProgress(
                title = "Creating $rawArchiveName",
                detail = "Collecting files...",
                isIndeterminate = true
            )
            _transferProgressFlow.value = initProgress
            notificationManager.notifyProgress(notifId, initProgress)

            var tempStageDir: File? = null
            var tempArchiveFile: File? = null
            var finalArchiveName = rawArchiveName
            var wasCancelled = false
            var errorMsg: String? = null

            try {
                var totalWorkBytes = 0L
                var totalFiles = 0
                for (entry in entries) {
                    control.checkCancelled()
                    val (b, c) = computeEntryStats(entry, control)
                    totalWorkBytes += b
                    totalFiles += c
                }
                val safeTotalBytes = totalWorkBytes.coerceAtLeast(1L)
                val safeTotalFiles = totalFiles.coerceAtLeast(1)

                val stageDir = File(context.cacheDir, "skyfiles_compress_src_${System.currentTimeMillis()}").apply {
                    mkdirs()
                }
                tempStageDir = stageDir

                val localSources = ArrayList<Pair<String, File>>()
                for (entry in entries) {
                    control.checkCancelled()
                    if (entry.sourceType == StorageSourceType.LOCAL_PATH) {
                        localSources += entry.name to File(entry.path)
                    } else {
                        val target = File(stageDir, FileUtils.sanitizeSingleName(entry.name) ?: "item")
                        when (entry.sourceType) {
                            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                                val uriStr = entry.uriString ?: entry.path
                                localEngine.downloadSafToLocalTarget(uriStr, target).getOrThrow()
                            }
                            else -> {
                                downloadRemoteEntryRecursiveToLocal(entry, target).getOrThrow()
                            }
                        }
                        localSources += entry.name to target
                    }
                }

                finalArchiveName = resolveUniqueDestName(
                    destSourceType = destSourceType,
                    destDirPath = destDirPath,
                    destConnectionId = destConnectionId,
                    rawName = rawArchiveName,
                    cachedDestChildren = null
                )

                val targetArchiveFile: File = if (destSourceType == StorageSourceType.LOCAL_PATH) {
                    val destDir = File(destDirPath).canonicalFile
                    if (!destDir.exists() && !destDir.mkdirs()) {
                        throw SecurityException("Cannot write to '${destDir.name}'. Check Full Internal Storage Access permission.")
                    }
                    File(destDir, finalArchiveName).canonicalFile
                } else {
                    File(context.cacheDir, "skyfiles_out_${System.currentTimeMillis()}.$rawArchiveName").also {
                        tempArchiveFile = it
                    }
                }

                val doneBytes = AtomicLong(0L)
                val doneFiles = AtomicInteger(0)
                var currentName = finalArchiveName
                var lastEmit = 0L

                fun emitProgress(force: Boolean) {
                    if (control.isCancelled.get()) return
                    val now = SystemClock.elapsedRealtime()
                    if (!force && now - lastEmit < 120L) return
                    lastEmit = now
                    val bytes = doneBytes.get().coerceAtMost(safeTotalBytes)
                    val pct = ((bytes.toFloat() / safeTotalBytes.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    val p = TransferProgress(
                        title = "Compressing (${doneFiles.get()}/$safeTotalFiles) • $pct%",
                        detail = currentName,
                        bytesTransferred = bytes,
                        totalBytes = safeTotalBytes,
                        completedItems = doneFiles.get(),
                        totalItems = safeTotalFiles
                    )
                    _transferProgressFlow.value = p
                    notificationManager.notifyProgress(notifId, p)
                }

                emitProgress(true)

                ArchiveEngine.compressSources(
                    sources = localSources,
                    destArchiveFile = targetArchiveFile,
                    format = format,
                    control = control,
                    onEntryStart = { name ->
                        currentName = name
                        emitProgress(true)
                    },
                    onBytesDelta = { delta ->
                        doneBytes.addAndGet(delta)
                        emitProgress(false)
                    },
                    onEntryFinished = {
                        doneFiles.incrementAndGet()
                        emitProgress(true)
                    }
                ).getOrThrow()

                if (destSourceType != StorageSourceType.LOCAL_PATH) {
                    val dummyTracker = object : TransferProgressTracker {
                        override val control: TransferControl = control
                        override fun onFileStarted(name: String) = Unit
                        override fun onBytesDelta(delta: Long) = Unit
                        override fun onFileFinished() = Unit
                    }
                    writeFromLocalFileToDest(
                        srcFile = targetArchiveFile,
                        fileName = finalArchiveName,
                        mimeType = FileUtils.inferMimeType(finalArchiveName, false),
                        destSourceType = destSourceType,
                        destDirPath = destDirPath,
                        destConnectionId = destConnectionId,
                        tracker = dummyTracker,
                        overwrite = false
                    ).getOrThrow()
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } catch (t: Throwable) {
                errorMsg = t.message ?: "Compression failed"
            } finally {
                runCatching { tempStageDir?.deleteRecursively() }
                runCatching { tempArchiveFile?.delete() }
                _transferProgressFlow.value = null
                activeTransferControl = null
                activeNotificationId = null
                activeTransferJob = null

                if (wasCancelled) {
                    notificationManager.cancel(notifId)
                    _transferEvents.tryEmit(TransferFinishedEvent("Compression cancelled", false, true))
                } else if (errorMsg == null) {
                    val msg = "Created $finalArchiveName"
                    notificationManager.notifyComplete(notifId, msg, "Archive ready", true)
                    _transferEvents.tryEmit(TransferFinishedEvent(msg, true, false))
                } else {
                    notificationManager.notifyComplete(notifId, "Compression failed", errorMsg!!, false)
                    _transferEvents.tryEmit(TransferFinishedEvent(errorMsg!!, false, false))
                }
            }
        }
    }

    private fun BookmarkEntity.toDomain(): BookmarkShortcut = BookmarkShortcut(
        id = id,
        title = title,
        subtitle = subtitle,
        targetPath = targetPath,
        uriString = uriString,
        sourceType = runCatching { StorageSourceType.valueOf(sourceType) }.getOrDefault(StorageSourceType.LOCAL_PATH),
        connectionId = connectionId,
        createdAt = createdAt
    )

    private fun VaultFolderEntity.toDomain(): VaultFolder = VaultFolder(
        id = id,
        title = title,
        targetPath = targetPath,
        uriString = uriString,
        sourceType = runCatching { StorageSourceType.valueOf(sourceType) }.getOrDefault(StorageSourceType.LOCAL_PATH),
        connectionId = connectionId,
        hiddenAt = hiddenAt
    )

    private fun NetworkConnectionEntity.toDomain(): NetworkConnection = NetworkConnection(
        id = id,
        name = name,
        protocol = runCatching { NetworkProtocol.valueOf(protocol) }.getOrDefault(NetworkProtocol.SMB),
        host = host,
        port = port,
        shareOrPath = shareOrPath,
        username = username,
        password = CredentialCipher.decrypt(encryptedPassword),
        useTls = useTls,
        isAnonymous = isAnonymous,
        cloudProviderName = cloudProviderName
    )

    private fun TrashItemEntity.toDomain(): TrashItem = TrashItem(
        id = id,
        name = name,
        originalPath = originalPath,
        originalParentPath = originalParentPath,
        originalUriString = originalUriString,
        sourceType = runCatching { StorageSourceType.valueOf(sourceType) }.getOrDefault(StorageSourceType.LOCAL_PATH),
        connectionId = connectionId,
        isDirectory = isDirectory,
        sizeBytes = sizeBytes,
        mimeType = mimeType,
        trashLocalPath = trashLocalPath,
        deletedAtMs = deletedAtMs
    )
}
