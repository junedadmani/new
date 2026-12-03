package com.example.data.network

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.example.data.FileUtils
import com.example.model.ConflictResolution
import com.example.model.FileEntry
import com.example.model.LocalStorageVolume
import com.example.model.StorageSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

data class LocalRecursiveStats(
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val subfolderCount: Int = 0
)

class LocalFileEngine(private val context: Context) {

    fun getAppWorkspaceDir(): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        ensureWorkspaceScaffold(dir)
        return dir
    }

    private fun ensureWorkspaceScaffold(root: File) {
        val existing = root.listFiles()
        if (existing.isNullOrEmpty()) {
            File(root, "Documents").mkdirs()
            File(root, "Downloads").mkdirs()
            File(root, "Pictures").mkdirs()
            val readme = File(root, "Documents/Welcome_to_SkyFiles.txt")
            if (!readme.exists()) {
                runCatching {
                    readme.writeText(
                        "Welcome to SkyFiles 1.0 (alpha)!\n\n" +
                            "- Bookmark your favorite folders to pin them on the Home screen.\n" +
                            "- Swipe the bottom section between Local Storage and Network & Cloud.\n" +
                            "- Mount any device folder, SD card, or Cloud Drive via Storage Access Framework.\n" +
                            "- Connect to SMB, WebDAV, FTP, SFTP servers or scan your local Wi-Fi network.\n"
                    )
                }
            }
        }
    }

    suspend fun getBuiltInVolumes(): List<LocalStorageVolume> = withContext(Dispatchers.IO) {
        val volumes = mutableListOf<LocalStorageVolume>()

        val externalRoot = Environment.getExternalStorageDirectory()
        if (externalRoot != null && externalRoot.exists()) {
            val extStat = readStatFs(externalRoot)
            volumes.add(
                LocalStorageVolume(
                    id = "internal_storage",
                    title = "Internal Storage",
                    subtitle = externalRoot.absolutePath,
                    path = externalRoot.absolutePath,
                    sourceType = StorageSourceType.LOCAL_PATH,
                    totalBytes = extStat.first,
                    usedBytes = extStat.second,
                    freeBytes = extStat.third
                )
            )
        } else {
            val fallback = getAppWorkspaceDir()
            val stat = readStatFs(fallback)
            volumes.add(
                LocalStorageVolume(
                    id = "internal_storage",
                    title = "Internal Storage",
                    subtitle = fallback.absolutePath,
                    path = fallback.absolutePath,
                    sourceType = StorageSourceType.LOCAL_PATH,
                    totalBytes = stat.first,
                    usedBytes = stat.second,
                    freeBytes = stat.third
                )
            )
        }

        // Also detect removable external SD cards / USB OTG paths if mounted
        val primaryPath = externalRoot?.absolutePath
        runCatching {
            context.getExternalFilesDirs(null).drop(1).forEachIndexed { idx, appDir ->
                val path = appDir?.absolutePath ?: return@forEachIndexed
                val androidIdx = path.indexOf("/Android/")
                if (androidIdx > 0) {
                    val rootPath = path.substring(0, androidIdx)
                    if (rootPath != primaryPath) {
                        val rootFile = File(rootPath)
                        if (rootFile.exists() && rootFile.isDirectory) {
                            val stat = readStatFs(rootFile)
                            volumes.add(
                                LocalStorageVolume(
                                    id = "removable_${rootFile.name}_$idx",
                                    title = "SD Card (${rootFile.name})",
                                    subtitle = rootFile.absolutePath,
                                    path = rootFile.absolutePath,
                                    sourceType = StorageSourceType.LOCAL_PATH,
                                    totalBytes = stat.first,
                                    usedBytes = stat.second,
                                    freeBytes = stat.third,
                                    isRemovable = true
                                )
                            )
                        }
                    }
                }
            }
        }

        volumes
    }

    private fun readStatFs(dir: File): Triple<Long, Long, Long> {
        return try {
            val stat = StatFs(dir.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val used = (total - free).coerceAtLeast(0L)
            Triple(total, used, free)
        } catch (_: Exception) {
            Triple(0L, 0L, 0L)
        }
    }

    suspend fun listLocalDirectory(path: String): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(path).canonicalFile
            if (!dir.exists() || !dir.isDirectory) {
                throw IllegalArgumentException("Folder does not exist or cannot be opened.")
            }
            val files = dir.listFiles()
                ?: throw SecurityException(
                    "Android scoped storage restricts direct listing of this system folder. Tap \"Mount Device / Cloud Folder\" on Home to grant secure folder access."
                )
            val hasNoMedia = files.any { it.name.equals(".nomedia", ignoreCase = true) }

            files.map { file ->
                val isDir = file.isDirectory
                val mime = FileUtils.inferMimeType(file.name, isDir)
                val isImg = !isDir && FileUtils.isImageFile(file.name, mime)
                FileEntry(
                    id = file.absolutePath,
                    name = file.name,
                    path = file.absolutePath,
                    uriString = Uri.fromFile(file).toString(),
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else file.length(),
                    lastModifiedMs = file.lastModified(),
                    mimeType = mime,
                    isHidden = file.isHidden || file.name.startsWith("."),
                    isImage = isImg,
                    isInsideHiddenMediaDir = hasNoMedia || dir.name.startsWith("."),
                    childCount = if (isDir) file.list()?.size else null,
                    sourceType = StorageSourceType.LOCAL_PATH
                )
            }
        }
    }

    suspend fun listSafDirectory(
        treeUriString: String,
        sourceType: StorageSourceType
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(treeUriString)
            val rootDoc = DocumentFile.fromTreeUri(context, uri)
                ?: DocumentFile.fromSingleUri(context, uri)
                ?: throw IllegalArgumentException("Unable to access mounted folder. Try remounting it.")

            val children = rootDoc.listFiles()
            val hasNoMedia = children.any { it.name.equals(".nomedia", ignoreCase = true) }
            children.mapNotNull { doc ->
                val name = doc.name ?: return@mapNotNull null
                val isDir = doc.isDirectory
                val mime = doc.type ?: FileUtils.inferMimeType(name, isDir)
                val isImg = !isDir && FileUtils.isImageFile(name, mime)
                FileEntry(
                    id = doc.uri.toString(),
                    name = name,
                    path = doc.uri.toString(),
                    uriString = doc.uri.toString(),
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else doc.length(),
                    lastModifiedMs = doc.lastModified(),
                    mimeType = mime,
                    isHidden = name.startsWith("."),
                    isImage = isImg,
                    isInsideHiddenMediaDir = hasNoMedia,
                    childCount = null,
                    sourceType = sourceType
                )
            }
        }
    }

    suspend fun createLocalDirectory(parentPath: String, rawName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = FileUtils.sanitizeSingleName(rawName)
                ?: throw IllegalArgumentException("Invalid folder name.")
            val parent = File(parentPath).canonicalFile
            val target = File(parent, safeName).canonicalFile
            require(target.path.startsWith(parent.path + File.separator)) { "Invalid destination path." }
            if (target.exists()) throw IllegalStateException("A folder with this name already exists.")
            if (!target.mkdirs()) throw IllegalStateException("Could not create folder here.")
            target
        }
    }

    suspend fun createLocalFile(parentPath: String, rawName: String, initialContent: String = ""): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = FileUtils.sanitizeSingleName(rawName)
                    ?: throw IllegalArgumentException("Invalid file name.")
                val parent = File(parentPath).canonicalFile
                val target = File(parent, safeName).canonicalFile
                require(target.path.startsWith(parent.path + File.separator)) { "Invalid destination path." }
                if (target.exists()) throw IllegalStateException("A file with this name already exists.")
                if (!target.createNewFile()) throw IllegalStateException("Could not create file here.")
                if (initialContent.isNotEmpty()) {
                    target.writeText(initialContent)
                }
                target
            }
        }

    suspend fun createSafDirectory(parentUriString: String, rawName: String): Result<Unit> =
        createSafDirectoryReturningUri(parentUriString, rawName).map { }

    suspend fun createSafDirectoryReturningUri(parentUriString: String, rawName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = FileUtils.sanitizeSingleName(rawName)
                    ?: throw IllegalArgumentException("Invalid folder name.")
                val uri = Uri.parse(parentUriString)
                val parent = DocumentFile.fromTreeUri(context, uri)
                    ?: DocumentFile.fromSingleUri(context, uri)
                    ?: throw IllegalArgumentException("Cannot access parent folder.")
                val existing = findSafChild(parentUriString, safeName)?.takeIf { it.isDirectory }
                val dir = existing ?: parent.createDirectory(safeName)
                    ?: throw IllegalStateException("Could not create folder in mounted location.")
                dir.uri.toString()
            }
        }

    suspend fun createSafFile(parentUriString: String, rawName: String, content: String = ""): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = FileUtils.sanitizeSingleName(rawName)
                    ?: throw IllegalArgumentException("Invalid file name.")
                val parent = DocumentFile.fromTreeUri(context, Uri.parse(parentUriString))
                    ?: throw IllegalArgumentException("Cannot access parent folder.")
                val mime = FileUtils.inferMimeType(safeName, false)
                val created = parent.createFile(mime, safeName)
                    ?: throw IllegalStateException("Could not create file in mounted location.")
                if (content.isNotEmpty()) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                Unit
            }
        }

    suspend fun renameLocal(entryPath: String, rawNewName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = FileUtils.sanitizeSingleName(rawNewName)
                ?: throw IllegalArgumentException("Invalid name.")
            val source = File(entryPath).canonicalFile
            if (!source.exists()) {
                throw IllegalStateException("Source '${source.name}' no longer exists.")
            }
            val parent = source.parentFile ?: throw IllegalStateException("Cannot resolve parent directory.")
            val dest = File(parent, safeName).canonicalFile
            require(dest.path.startsWith(parent.path + File.separator)) { "Invalid destination path." }
            if (safeName == source.name) return@runCatching Unit

            val siblings = parent.listFiles().orEmpty()
            val conflictingSibling = siblings.firstOrNull { sibling ->
                sibling.name != source.name &&
                    (sibling.name == safeName || sibling.name.equals(safeName, ignoreCase = true))
            }
            if (conflictingSibling != null || (!source.name.equals(safeName, ignoreCase = true) && dest.exists())) {
                throw IllegalStateException(
                    "An item named '${conflictingSibling?.name ?: safeName}' already exists in this folder."
                )
            }
            if (!source.renameTo(dest)) throw IllegalStateException("Rename failed.")
            Unit
        }
    }

    suspend fun renameSaf(
        uriString: String,
        rawNewName: String,
        parentUriString: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = FileUtils.sanitizeSingleName(rawNewName)
                ?: throw IllegalArgumentException("Invalid name.")
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(uriString))
                ?: DocumentFile.fromSingleUri(context, Uri.parse(uriString))
                ?: throw IllegalArgumentException("Cannot resolve item.")
            val currentName = doc.name.orEmpty()
            if (safeName == currentName) return@runCatching Unit
            val siblings = if (!parentUriString.isNullOrBlank()) {
                listSafChildDocuments(parentUriString)
            } else {
                doc.parentFile?.listFiles()?.toList().orEmpty()
            }
            val conflictingSibling = siblings.firstOrNull { sibling ->
                sibling.uri.toString() != uriString &&
                    sibling.name != null &&
                    (sibling.name == safeName || sibling.name.equals(safeName, ignoreCase = true))
            }
            if (conflictingSibling != null) {
                throw IllegalStateException(
                    "An item named '${conflictingSibling.name}' already exists in this folder."
                )
            }
            if (!doc.renameTo(safeName)) throw IllegalStateException("Rename failed.")
            Unit
        }
    }

    suspend fun deleteLocal(entryPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(entryPath).canonicalFile
            val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
            if (!ok) throw IllegalStateException("Failed to delete ${file.name}.")
            Unit
        }
    }

    suspend fun deleteSaf(uriString: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(uriString))
                ?: DocumentFile.fromSingleUri(context, Uri.parse(uriString))
                ?: throw IllegalArgumentException("Cannot resolve item.")
            if (!doc.delete()) throw IllegalStateException("Failed to delete item.")
            Unit
        }
    }

    suspend fun computeLocalStats(path: String, control: com.example.data.TransferControl?): Pair<Long, Int> =
        withContext(Dispatchers.IO) {
            val root = File(path)
            if (!root.exists()) return@withContext 0L to 0
            if (!root.isDirectory) return@withContext root.length() to 1
            var totalBytes = 0L
            var fileCount = 0
            val stack = ArrayDeque<File>()
            stack.addLast(root)
            while (stack.isNotEmpty()) {
                control?.checkCancelled()
                val dir = stack.removeLast()
                val children = dir.listFiles() ?: continue
                for (child in children) {
                    control?.checkCancelled()
                    if (child.isDirectory) {
                        stack.addLast(child)
                    } else {
                        totalBytes += child.length()
                        fileCount++
                    }
                }
            }
            totalBytes to fileCount.coerceAtLeast(1)
        }

    suspend fun computeSafStats(uriString: String, control: com.example.data.TransferControl?): Pair<Long, Int> =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            val root = DocumentFile.fromTreeUri(context, uri)
                ?: DocumentFile.fromSingleUri(context, uri)
                ?: return@withContext 0L to 1
            if (!root.isDirectory) return@withContext root.length() to 1
            var totalBytes = 0L
            var fileCount = 0
            val stack = ArrayDeque<DocumentFile>()
            stack.addLast(root)
            while (stack.isNotEmpty()) {
                control?.checkCancelled()
                val dir = stack.removeLast()
                for (child in dir.listFiles()) {
                    control?.checkCancelled()
                    if (child.isDirectory) {
                        stack.addLast(child)
                    } else {
                        totalBytes += child.length()
                        fileCount++
                    }
                }
            }
            totalBytes to fileCount.coerceAtLeast(1)
        }

    suspend fun computeLocalRecursiveStats(
        path: String,
        onProgress: ((deltaBytes: Long, deltaFiles: Int, deltaSubfolders: Int) -> Unit)? = null
    ): LocalRecursiveStats = withContext(Dispatchers.IO) {
        val root = File(path)
        if (!root.exists()) return@withContext LocalRecursiveStats()
        if (!root.isDirectory) {
            val size = root.length().coerceAtLeast(0L)
            onProgress?.invoke(size, 1, 0)
            return@withContext LocalRecursiveStats(totalBytes = size, fileCount = 1, subfolderCount = 0)
        }

        var totalBytes = 0L
        var fileCount = 0
        var subfolderCount = 0
        val visitedDirs = HashSet<String>()
        val stack = ArrayDeque<File>()
        val rootCanonical = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
        visitedDirs.add(rootCanonical)
        stack.addLast(root)

        var batchBytes = 0L
        var batchFiles = 0
        var batchFolders = 0
        var lastEmitMs = System.currentTimeMillis()

        fun flushProgress(force: Boolean) {
            if (batchBytes == 0L && batchFiles == 0 && batchFolders == 0) return
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMs < 80L) return
            lastEmitMs = now
            onProgress?.invoke(batchBytes, batchFiles, batchFolders)
            batchBytes = 0L
            batchFiles = 0
            batchFolders = 0
        }

        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                coroutineContext.ensureActive()
                if (child.isDirectory) {
                    val canonical = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                    if (visitedDirs.add(canonical)) {
                        subfolderCount++
                        batchFolders++
                        stack.addLast(child)
                    }
                } else {
                    val len = child.length().coerceAtLeast(0L)
                    totalBytes += len
                    fileCount++
                    batchBytes += len
                    batchFiles++
                }
                flushProgress(force = false)
            }
        }
        flushProgress(force = true)
        LocalRecursiveStats(
            totalBytes = totalBytes,
            fileCount = fileCount,
            subfolderCount = subfolderCount
        )
    }

    suspend fun computeSafRecursiveStats(
        uriString: String,
        onProgress: ((deltaBytes: Long, deltaFiles: Int, deltaSubfolders: Int) -> Unit)? = null
    ): LocalRecursiveStats = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: return@withContext LocalRecursiveStats()
        if (!root.isDirectory) {
            val size = root.length().coerceAtLeast(0L)
            onProgress?.invoke(size, 1, 0)
            return@withContext LocalRecursiveStats(totalBytes = size, fileCount = 1, subfolderCount = 0)
        }

        var totalBytes = 0L
        var fileCount = 0
        var subfolderCount = 0
        val visitedUris = HashSet<String>()
        val stack = ArrayDeque<DocumentFile>()
        visitedUris.add(root.uri.toString())
        stack.addLast(root)

        var batchBytes = 0L
        var batchFiles = 0
        var batchFolders = 0
        var lastEmitMs = System.currentTimeMillis()

        fun flushProgress(force: Boolean) {
            if (batchBytes == 0L && batchFiles == 0 && batchFolders == 0) return
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMs < 80L) return
            lastEmitMs = now
            onProgress?.invoke(batchBytes, batchFiles, batchFolders)
            batchBytes = 0L
            batchFiles = 0
            batchFolders = 0
        }

        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val dir = stack.removeLast()
            for (child in dir.listFiles()) {
                coroutineContext.ensureActive()
                if (child.isDirectory) {
                    val childUri = child.uri.toString()
                    if (visitedUris.add(childUri)) {
                        subfolderCount++
                        batchFolders++
                        stack.addLast(child)
                    }
                } else {
                    val len = child.length().coerceAtLeast(0L)
                    totalBytes += len
                    fileCount++
                    batchBytes += len
                    batchFiles++
                }
                flushProgress(force = false)
            }
        }
        flushProgress(force = true)
        LocalRecursiveStats(
            totalBytes = totalBytes,
            fileCount = fileCount,
            subfolderCount = subfolderCount
        )
    }

    fun listSafChildDocuments(parentUriString: String): List<DocumentFile> {
        val uri = Uri.parse(parentUriString)
        val parent = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: return emptyList()
        return parent.listFiles().toList()
    }

    fun findSafChild(parentUriString: String, name: String): DocumentFile? {
        val children = listSafChildDocuments(parentUriString)
        return children.firstOrNull { it.name == name }
            ?: children.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    suspend fun copyOrMoveLocal(
        sourcePath: String,
        destDirPath: String,
        move: Boolean,
        control: com.example.data.TransferControl? = null,
        onConflict: (suspend (src: File, existingDest: File) -> ConflictResolution)? = null,
        onFileStart: ((String) -> Unit)? = null,
        onBytesDelta: ((Long) -> Unit)? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(sourcePath).canonicalFile
            val destDir = File(destDirPath).canonicalFile
            if (!src.exists()) {
                throw IllegalArgumentException("Source '${src.name}' no longer exists.")
            }
            if (src.isDirectory && (destDir.path == src.path || destDir.path.startsWith(src.path + File.separator))) {
                throw IllegalArgumentException("Cannot paste '${src.name}' inside itself.")
            }
            if (move && src.parentFile?.canonicalFile == destDir) {
                return@runCatching false
            }
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw SecurityException("Cannot write to '${destDir.name}'. Check Full Internal Storage Access permission.")
            }

            copyOrMoveLocalItem(
                src = src,
                destDir = destDir,
                move = move,
                control = control,
                onConflict = onConflict,
                onFileStart = onFileStart,
                onBytesDelta = onBytesDelta
            )
        }
    }

    private suspend fun copyOrMoveLocalItem(
        src: File,
        destDir: File,
        move: Boolean,
        control: com.example.data.TransferControl?,
        onConflict: (suspend (src: File, existingDest: File) -> ConflictResolution)?,
        onFileStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?
    ): Boolean {
        control?.checkCancelled()
        val desiredTarget = File(destDir, src.name).canonicalFile
        require(desiredTarget.path.startsWith(destDir.canonicalFile.path + File.separator)) {
            "Invalid destination path."
        }

        if (desiredTarget.exists()) {
            val resolution = onConflict?.invoke(src, desiredTarget) ?: ConflictResolution.KEEP_BOTH
            return when (resolution) {
                ConflictResolution.SKIP -> false
                ConflictResolution.KEEP_BOTH -> {
                    val uniqueTarget = uniqueLocalFile(destDir, src.name)
                    executeFreshCopyOrMoveLocal(
                        src = src,
                        target = uniqueTarget,
                        move = move,
                        control = control,
                        onFileStart = onFileStart,
                        onBytesDelta = onBytesDelta
                    )
                    true
                }
                ConflictResolution.REPLACE -> {
                    if (src == desiredTarget) {
                        return false
                    }
                    if (src.isDirectory) {
                        if (!desiredTarget.isDirectory) {
                            throw IllegalStateException("Cannot replace file '${desiredTarget.name}' with folder '${src.name}'.")
                        }
                        val children = src.listFiles()
                            ?: throw SecurityException("Cannot read contents of '${src.name}'.")
                        var anySkipped = false
                        for (child in children) {
                            control?.checkCancelled()
                            val childDone = copyOrMoveLocalItem(
                                src = child,
                                destDir = desiredTarget,
                                move = move,
                                control = control,
                                onConflict = onConflict,
                                onFileStart = onFileStart,
                                onBytesDelta = onBytesDelta
                            )
                            if (!childDone) anySkipped = true
                        }
                        if (move && !anySkipped && src.listFiles().isNullOrEmpty()) {
                            src.delete()
                        }
                        true
                    } else {
                        if (desiredTarget.isDirectory) {
                            throw IllegalStateException("Cannot replace folder '${desiredTarget.name}' with file '${src.name}'.")
                        }
                        if (move && src.renameTo(desiredTarget)) {
                            val movedBytes = desiredTarget.length()
                            onFileStart?.invoke(desiredTarget.name)
                            if (movedBytes > 0L) onBytesDelta?.invoke(movedBytes)
                            return true
                        }
                        copyLocalFileWithProgress(
                            srcFile = src,
                            destFile = desiredTarget,
                            control = control,
                            onFileStart = onFileStart,
                            onBytesDelta = onBytesDelta,
                            deleteOnFailure = false
                        )
                        if (move) {
                            control?.checkCancelled()
                            if (!src.delete()) {
                                throw IllegalStateException("Copied '${src.name}' but could not remove original file.")
                            }
                        }
                        true
                    }
                }
            }
        } else {
            executeFreshCopyOrMoveLocal(
                src = src,
                target = desiredTarget,
                move = move,
                control = control,
                onFileStart = onFileStart,
                onBytesDelta = onBytesDelta
            )
            return true
        }
    }

    private fun executeFreshCopyOrMoveLocal(
        src: File,
        target: File,
        move: Boolean,
        control: com.example.data.TransferControl?,
        onFileStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?
    ) {
        if (move && src.renameTo(target)) {
            val movedBytes = if (target.isDirectory) 0L else target.length()
            onFileStart?.invoke(target.name)
            if (movedBytes > 0L) onBytesDelta?.invoke(movedBytes)
            return
        }
        if (src.isDirectory) {
            copyLocalDirectoryRecursive(
                srcDir = src,
                destDir = target,
                control = control,
                onFileStart = onFileStart,
                onBytesDelta = onBytesDelta
            )
        } else {
            copyLocalFileWithProgress(
                srcFile = src,
                destFile = target,
                control = control,
                onFileStart = onFileStart,
                onBytesDelta = onBytesDelta
            )
        }
        if (move) {
            control?.checkCancelled()
            val deleted = if (src.isDirectory) src.deleteRecursively() else src.delete()
            if (!deleted) {
                throw IllegalStateException("Copied '${src.name}' but could not remove original file.")
            }
        }
    }

    private fun copyLocalDirectoryRecursive(
        srcDir: File,
        destDir: File,
        control: com.example.data.TransferControl?,
        onFileStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?
    ) {
        control?.checkCancelled()
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw SecurityException("Cannot create folder '${destDir.name}' in destination storage.")
        }
        val children = srcDir.listFiles()
            ?: throw SecurityException("Cannot read contents of '${srcDir.name}'.")
        for (child in children) {
            control?.checkCancelled()
            val childDest = File(destDir, child.name)
            if (child.isDirectory) {
                copyLocalDirectoryRecursive(child, childDest, control, onFileStart, onBytesDelta)
            } else {
                copyLocalFileWithProgress(child, childDest, control, onFileStart, onBytesDelta)
            }
        }
    }

    private fun copyLocalFileWithProgress(
        srcFile: File,
        destFile: File,
        control: com.example.data.TransferControl?,
        onFileStart: ((String) -> Unit)?,
        onBytesDelta: ((Long) -> Unit)?,
        deleteOnFailure: Boolean = true
    ) {
        control?.checkCancelled()
        onFileStart?.invoke(srcFile.name)
        var succeeded = false
        try {
            srcFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    com.example.data.TransferStreamHelper.copyWithProgress(
                        input = input,
                        output = output,
                        control = control,
                        onBytesDelta = onBytesDelta
                    )
                }
            }
            succeeded = true
        } finally {
            if (!succeeded && deleteOnFailure) {
                runCatching { destFile.delete() }
            }
        }
    }

    suspend fun importUriToLocalDir(sourceUri: Uri, destDirPath: String, fallbackName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = DocumentFile.fromSingleUri(context, sourceUri)
                val rawName = doc?.name ?: fallbackName
                val safeName = FileUtils.sanitizeSingleName(rawName) ?: "imported_${System.currentTimeMillis()}"
                val destDir = File(destDirPath).canonicalFile
                val target = uniqueLocalFile(destDir, safeName)
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Unable to read selected file.")
                target
            }
        }

    suspend fun importStreamToSafDir(
        sourceUri: Uri,
        destTreeUriString: String,
        fallbackName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val srcDoc = DocumentFile.fromSingleUri(context, sourceUri)
            val rawName = srcDoc?.name ?: fallbackName
            val safeName = FileUtils.sanitizeSingleName(rawName) ?: "imported_${System.currentTimeMillis()}"
            val mime = srcDoc?.type ?: FileUtils.inferMimeType(safeName, false)
            val destDir = DocumentFile.fromTreeUri(context, Uri.parse(destTreeUriString))
                ?: throw IllegalArgumentException("Cannot access destination folder.")
            val created = destDir.createFile(mime, safeName)
                ?: throw IllegalStateException("Failed to create imported file.")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                context.contentResolver.openOutputStream(created.uri)?.use { output ->
                    input.copyTo(output)
                }
            }
            Unit
        }
    }

    fun uniqueLocalFile(destDir: File, rawName: String): File {
        val safeName = FileUtils.sanitizeSingleName(rawName) ?: "file_${System.currentTimeMillis()}"
        val uniqueName = FileUtils.nextAvailableName(safeName) { candidate ->
            File(destDir, candidate).exists()
        }
        val target = File(destDir, uniqueName).canonicalFile
        require(target.path.startsWith(destDir.canonicalFile.path + File.separator)) {
            "Invalid destination path."
        }
        return target
    }

    suspend fun writeStreamToLocalDir(
        destDirPath: String,
        fileName: String,
        inputStream: InputStream,
        control: com.example.data.TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        overwrite: Boolean = false
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = File(destDirPath).canonicalFile
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw SecurityException("Cannot create folder '${destDir.name}'. Check Full Internal Storage Access permission.")
            }
            val safeName = FileUtils.sanitizeSingleName(fileName) ?: "file_${System.currentTimeMillis()}"
            val target = if (overwrite) {
                File(destDir, safeName).canonicalFile.also {
                    require(it.path.startsWith(destDir.path + File.separator)) { "Invalid destination path." }
                }
            } else {
                uniqueLocalFile(destDir, safeName)
            }
            var succeeded = false
            try {
                target.outputStream().use { out ->
                    com.example.data.TransferStreamHelper.copyWithProgress(
                        input = inputStream,
                        output = out,
                        control = control,
                        onBytesDelta = onBytesDelta
                    )
                }
                succeeded = true
                target
            } finally {
                if (!succeeded && !overwrite) runCatching { target.delete() }
            }
        }
    }

    suspend fun writeStreamToSafDir(
        destTreeUriString: String,
        fileName: String,
        mimeType: String,
        inputStream: InputStream,
        control: com.example.data.TransferControl? = null,
        onBytesDelta: ((Long) -> Unit)? = null,
        overwrite: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = FileUtils.sanitizeSingleName(fileName) ?: "file_${System.currentTimeMillis()}"
            val destDir = DocumentFile.fromTreeUri(context, Uri.parse(destTreeUriString))
                ?: throw IllegalArgumentException("Cannot access destination SAF folder.")
            val safChildren = listSafChildDocuments(destTreeUriString)
            val existing = safChildren.firstOrNull { it.name == safeName }
                ?: safChildren.firstOrNull { it.name.equals(safeName, ignoreCase = true) }
            val finalName = if (overwrite) {
                if (existing != null) {
                    if (existing.isDirectory) {
                        throw IllegalStateException("Cannot replace folder '$safeName' with a file.")
                    }
                    existing.delete()
                }
                safeName
            } else {
                val existingNames = safChildren.mapNotNull { it.name }.toSet()
                FileUtils.nextAvailableName(safeName) { candidate ->
                    existingNames.any { it.equals(candidate, ignoreCase = true) }
                }
            }
            val created = destDir.createFile(mimeType.ifBlank { FileUtils.inferMimeType(finalName, false) }, finalName)
                ?: throw IllegalStateException("Failed to create file '$finalName' in mounted folder.")
            var succeeded = false
            try {
                context.contentResolver.openOutputStream(created.uri)?.use { out ->
                    com.example.data.TransferStreamHelper.copyWithProgress(
                        input = inputStream,
                        output = out,
                        control = control,
                        onBytesDelta = onBytesDelta
                    )
                } ?: throw IllegalStateException("Cannot write to '$finalName'.")
                succeeded = true
                Unit
            } finally {
                if (!succeeded) runCatching { created.delete() }
            }
        }
    }

    fun openSafInputStream(uriString: String): InputStream? {
        return context.contentResolver.openInputStream(Uri.parse(uriString))
    }

    suspend fun readTextPreview(entry: FileEntry, maxBytes: Int = 128 * 1024): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                when (entry.sourceType) {
                    StorageSourceType.LOCAL_PATH -> {
                        val file = File(entry.path)
                        file.inputStream().use { readLimitedUtf8(it, maxBytes) }
                    }
                    StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> {
                        val uri = Uri.parse(entry.uriString ?: entry.path)
                        context.contentResolver.openInputStream(uri)?.use {
                            readLimitedUtf8(it, maxBytes)
                        } ?: ""
                    }
                    else -> ""
                }
            }
        }

    private fun readLimitedUtf8(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArray(maxBytes)
        val read = stream.read(buffer)
        if (read <= 0) return ""
        val suffix = if (read == maxBytes) "\n\n... (preview truncated at 128 KB)" else ""
        return String(buffer, 0, read, Charsets.UTF_8) + suffix
    }

    fun moveLocalToTrashTarget(sourcePath: String, trashTarget: File): Result<Long> = runCatching {
        val src = File(sourcePath).canonicalFile
        if (!src.exists()) throw IllegalArgumentException("Source '${src.name}' no longer exists.")
        trashTarget.parentFile?.mkdirs()
        val sizeBytes = computeLocalTreeSize(src)
        if (!src.renameTo(trashTarget)) {
            if (src.isDirectory) {
                copyLocalDirectoryRecursive(src, trashTarget, control = null, onFileStart = null, onBytesDelta = null)
            } else {
                copyLocalFileWithProgress(src, trashTarget, control = null, onFileStart = null, onBytesDelta = null)
            }
            val deleted = if (src.isDirectory) src.deleteRecursively() else src.delete()
            if (!deleted) {
                runCatching { if (trashTarget.isDirectory) trashTarget.deleteRecursively() else trashTarget.delete() }
                throw IllegalStateException("Could not move '${src.name}' to Trash.")
            }
        }
        sizeBytes
    }

    fun restoreLocalFromTrashTarget(trashTarget: File, destParentPath: String, originalName: String): Result<Unit> = runCatching {
        if (!trashTarget.exists()) throw IllegalStateException("Trashed item is missing from disk.")
        val destParent = File(destParentPath).canonicalFile
        if (!destParent.exists() && !destParent.mkdirs()) {
            throw SecurityException("Cannot access destination folder '${destParent.name}'.")
        }
        val safeName = FileUtils.sanitizeSingleName(originalName) ?: trashTarget.name
        val destTarget = uniqueLocalFile(destParent, safeName)
        if (!trashTarget.renameTo(destTarget)) {
            if (trashTarget.isDirectory) {
                copyLocalDirectoryRecursive(trashTarget, destTarget, control = null, onFileStart = null, onBytesDelta = null)
                trashTarget.deleteRecursively()
            } else {
                copyLocalFileWithProgress(trashTarget, destTarget, control = null, onFileStart = null, onBytesDelta = null)
                trashTarget.delete()
            }
        }
        Unit
    }

    fun downloadSafToLocalTarget(uriString: String, localTarget: File): Result<Long> = runCatching {
        val uri = Uri.parse(uriString)
        val doc = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: throw IllegalArgumentException("Cannot access mounted item.")
        if (doc.isDirectory) {
            localTarget.mkdirs()
            var total = 0L
            for (child in doc.listFiles()) {
                val childName = FileUtils.sanitizeSingleName(child.name.orEmpty()) ?: continue
                val childTarget = File(localTarget, childName)
                total += downloadSafDocRecursive(child, childTarget)
            }
            total
        } else {
            localTarget.parentFile?.mkdirs()
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                localTarget.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Cannot read '${doc.name ?: "item"}'.")
            localTarget.length()
        }
    }

    private fun downloadSafDocRecursive(doc: DocumentFile, target: File): Long {
        if (doc.isDirectory) {
            target.mkdirs()
            var total = 0L
            for (child in doc.listFiles()) {
                val childName = FileUtils.sanitizeSingleName(child.name.orEmpty()) ?: continue
                total += downloadSafDocRecursive(child, File(target, childName))
            }
            return total
        }
        context.contentResolver.openInputStream(doc.uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("Cannot read '${doc.name ?: "file"}'.")
        return target.length()
    }

    suspend fun restoreLocalTreeToSafParent(
        trashTarget: File,
        destParentTreeUri: String,
        originalName: String,
        mimeType: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!trashTarget.exists()) throw IllegalStateException("Trashed item is missing from disk.")
            val safeName = FileUtils.sanitizeSingleName(originalName) ?: trashTarget.name
            if (trashTarget.isDirectory) {
                val createdDirUri = createSafDirectoryReturningUri(destParentTreeUri, safeName).getOrThrow()
                val children = trashTarget.listFiles().orEmpty()
                for (child in children) {
                    val childMime = FileUtils.inferMimeType(child.name, child.isDirectory)
                    restoreLocalTreeToSafParent(child, createdDirUri, child.name, childMime).getOrThrow()
                }
            } else {
                trashTarget.inputStream().use { input ->
                    writeStreamToSafDir(
                        destTreeUriString = destParentTreeUri,
                        fileName = safeName,
                        mimeType = mimeType,
                        inputStream = input
                    ).getOrThrow()
                }
            }
            Unit
        }
    }

    fun computeLocalTreeSize(target: File): Long {
        if (!target.exists()) return 0L
        if (!target.isDirectory) return target.length()
        var total = 0L
        target.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        dirSize(context.cacheDir) + (context.externalCacheDir?.let { dirSize(it) } ?: 0L)
    }

    suspend fun clearAppCache(): Long = withContext(Dispatchers.IO) {
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
        getCacheSizeBytes()
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }
}
