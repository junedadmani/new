package com.example.data

import com.example.model.AppSettings
import com.example.model.FileEntry
import com.example.model.StorageSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.text.Normalizer
import java.util.Locale

enum class SearchCategory(val label: String) {
    ALL("All"),
    FOLDERS("Folders"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Docs"),
    ARCHIVES("Archives"),
    APKS("APKs")
}

data class SearchResultItem(
    val entry: FileEntry,
    val relativeFolderPath: String,
    val score: Int
)

data class SearchProgressState(
    val results: List<SearchResultItem> = emptyList(),
    val isSearching: Boolean = false,
    val scannedDirs: Int = 0,
    val scannedItems: Int = 0,
    val errorMessage: String? = null
)

object FileSearchEngine {

    private val docExtensions = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "txt", "md", "csv", "json", "xml", "rtf", "odt", "ods", "odp"
    )

    data class ParsedQuery(
        val rawLower: String,
        val tokens: List<String>
    )

    fun parseQuery(rawQuery: String): ParsedQuery {
        val normalized = normalizeText(rawQuery).trim()
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        return ParsedQuery(rawLower = normalized, tokens = tokens)
    }

    fun matchesCategory(entry: FileEntry, category: SearchCategory): Boolean {
        return when (category) {
            SearchCategory.ALL -> true
            SearchCategory.FOLDERS -> entry.isDirectory
            SearchCategory.IMAGES -> !entry.isDirectory && entry.isImage
            SearchCategory.VIDEOS -> !entry.isDirectory && FileUtils.isVideoFile(entry.name, entry.mimeType)
            SearchCategory.AUDIO -> !entry.isDirectory && FileUtils.isAudioFile(entry.name, entry.mimeType)
            SearchCategory.DOCUMENTS -> {
                if (entry.isDirectory) return false
                val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                ext in docExtensions || FileUtils.isTextPreviewable(entry.name, entry.mimeType)
            }
            SearchCategory.ARCHIVES -> !entry.isDirectory && FileUtils.isArchiveFile(entry.name)
            SearchCategory.APKS -> !entry.isDirectory && FileUtils.isAppInstallerFile(entry.name, entry.mimeType)
        }
    }

    fun scoreEntry(
        entry: FileEntry,
        relativeFolderPath: String,
        parsedQuery: ParsedQuery,
        category: SearchCategory
    ): Int? {
        if (!matchesCategory(entry, category)) return null
        if (parsedQuery.tokens.isEmpty()) {
            // Empty query with an active category or subfolder filter returns matches sorted neatly
            return if (entry.isDirectory) 10 else 5
        }

        val nameNorm = normalizeText(entry.name)
        val stemNorm = nameNorm.substringBeforeLast('.', nameNorm)
        val extNorm = nameNorm.substringAfterLast('.', "")
        val relPathNorm = normalizeText(relativeFolderPath)

        var totalScore = 0
        for (token in parsedQuery.tokens) {
            val cleanExtToken = token.removePrefix(".")
            val tokenScore = when {
                nameNorm == token || stemNorm == token -> 1000
                nameNorm.startsWith(token) -> 760
                hasWordBoundaryMatch(nameNorm, token) -> 560
                nameNorm.contains(token) -> 360
                cleanExtToken.isNotEmpty() && extNorm == cleanExtToken -> 260
                relPathNorm.isNotEmpty() && relPathNorm.contains(token) -> 140
                token.length >= 3 && isOrderedSubsequence(nameNorm, token) -> 45
                else -> return null
            }
            totalScore += tokenScore
        }

        if (parsedQuery.tokens.size > 1 && nameNorm.contains(parsedQuery.rawLower)) {
            totalScore += 300
        }
        if (entry.isDirectory) {
            totalScore += 12
        }
        return totalScore
    }

    fun filterSingleFolder(
        entries: List<FileEntry>,
        rawQuery: String,
        category: SearchCategory,
        settings: AppSettings
    ): List<SearchResultItem> {
        val parsed = parseQuery(rawQuery)
        val results = ArrayList<SearchResultItem>()
        for (entry in entries) {
            if (!passesVisibility(entry, settings)) continue
            val score = scoreEntry(entry, "", parsed, category) ?: continue
            results += SearchResultItem(entry = entry, relativeFolderPath = "", score = score)
        }
        return sortSearchResults(results)
    }

    fun searchRecursiveFlow(
        rootPath: String,
        sourceType: StorageSourceType,
        connectionId: Long?,
        rawQuery: String,
        category: SearchCategory,
        settings: AppSettings,
        vaultHiddenPaths: Set<String>,
        isVaultMode: Boolean,
        seedCurrentEntries: List<FileEntry>?,
        listDirectory: suspend (StorageSourceType, String, Long?) -> Result<List<FileEntry>>
    ): Flow<SearchProgressState> = flow {
        val parsed = parseQuery(rawQuery)
        if (parsed.tokens.isEmpty() && category == SearchCategory.ALL) {
            emit(SearchProgressState(results = emptyList(), isSearching = false))
            return@flow
        }

        val maxDirs = when (sourceType) {
            StorageSourceType.LOCAL_PATH -> 2500
            StorageSourceType.SAF_TREE, StorageSourceType.CLOUD_SAF -> 600
            else -> 160
        }
        val maxResults = 600
        val matches = ArrayList<SearchResultItem>()
        val seenIds = HashSet<String>()
        val visitedDirs = HashSet<String>()
        val queue = ArrayDeque<Pair<String, String>>() // (dirPath, relativeFolderLabel)
        var scannedDirs = 0
        var scannedItems = 0
        var lastEmitTime = 0L

        fun collectChildren(children: List<FileEntry>, relFolder: String) {
            for (child in children) {
                scannedItems++
                if (!passesVisibility(child, settings)) continue
                if (child.isDirectory && !isVaultMode && vaultHiddenPaths.isNotEmpty()) {
                    val keyPath = child.uriString.takeIf {
                        child.sourceType == StorageSourceType.SAF_TREE || child.sourceType == StorageSourceType.CLOUD_SAF
                    } ?: child.path
                    if (keyPath in vaultHiddenPaths) continue
                }

                val score = scoreEntry(child, relFolder, parsed, category)
                if (score != null && seenIds.add(child.id)) {
                    matches += SearchResultItem(
                        entry = child,
                        relativeFolderPath = relFolder,
                        score = score
                    )
                }

                if (child.isDirectory && matches.size < maxResults * 2) {
                    val childDirKey = child.uriString.takeIf {
                        child.sourceType == StorageSourceType.SAF_TREE || child.sourceType == StorageSourceType.CLOUD_SAF
                    } ?: child.path
                    queue.addLast(childDirKey to if (relFolder.isEmpty()) child.name else "$relFolder/${child.name}")
                }
            }
        }

        emit(SearchProgressState(isSearching = true))

        if (seedCurrentEntries != null) {
            visitedDirs.add(canonicalDirKey(rootPath, sourceType))
            scannedDirs = 1
            collectChildren(seedCurrentEntries, "")
            val now = System.currentTimeMillis()
            lastEmitTime = now
            emit(
                SearchProgressState(
                    results = sortSearchResults(matches).take(maxResults),
                    isSearching = queue.isNotEmpty(),
                    scannedDirs = scannedDirs,
                    scannedItems = scannedItems
                )
            )
        } else {
            queue.addLast(rootPath to "")
        }

        while (queue.isNotEmpty() && scannedDirs < maxDirs && matches.size < maxResults) {
            currentCoroutineContext().ensureActive()
            val (dirPath, relLabel) = queue.removeFirst()
            val visitKey = canonicalDirKey(dirPath, sourceType)
            if (!visitedDirs.add(visitKey)) continue

            scannedDirs++
            val childrenResult = try {
                listDirectory(sourceType, dirPath, connectionId)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                continue
            }

            val children = childrenResult.getOrNull() ?: continue
            for (child in children) {
                scannedItems++
                if (!passesVisibility(child, settings)) continue
                if (child.isDirectory && !isVaultMode && vaultHiddenPaths.isNotEmpty()) {
                    val keyPath = child.uriString.takeIf {
                        child.sourceType == StorageSourceType.SAF_TREE || child.sourceType == StorageSourceType.CLOUD_SAF
                    } ?: child.path
                    if (keyPath in vaultHiddenPaths) continue
                }

                val score = scoreEntry(child, relLabel, parsed, category)
                if (score != null && seenIds.add(child.id)) {
                    matches += SearchResultItem(
                        entry = child,
                        relativeFolderPath = relLabel,
                        score = score
                    )
                }

                if (child.isDirectory && scannedDirs + queue.size < maxDirs) {
                    val childDirKey = child.uriString.takeIf {
                        child.sourceType == StorageSourceType.SAF_TREE || child.sourceType == StorageSourceType.CLOUD_SAF
                    } ?: child.path
                    val nextRel = if (relLabel.isEmpty()) child.name else "$relLabel/${child.name}"
                    queue.addLast(childDirKey to nextRel)
                }
            }

            val now = System.currentTimeMillis()
            if (now - lastEmitTime >= 160L) {
                lastEmitTime = now
                emit(
                    SearchProgressState(
                        results = sortSearchResults(matches).take(maxResults),
                        isSearching = true,
                        scannedDirs = scannedDirs,
                        scannedItems = scannedItems
                    )
                )
            }
        }

        emit(
            SearchProgressState(
                results = sortSearchResults(matches).take(maxResults),
                isSearching = false,
                scannedDirs = scannedDirs,
                scannedItems = scannedItems
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun relPathJoin(a: String, b: String): String = if (a.isEmpty()) b else "$a/$b"

    private fun canonicalDirKey(path: String, sourceType: StorageSourceType): String {
        return if (sourceType == StorageSourceType.LOCAL_PATH) {
            runCatching { File(path).canonicalPath }.getOrDefault(path)
        } else {
            path
        }
    }

    private fun passesVisibility(entry: FileEntry, settings: AppSettings): Boolean {
        return when {
            !entry.isHidden && !entry.isInsideHiddenMediaDir -> true
            entry.isImage && settings.showHiddenImages -> true
            entry.isHidden && settings.showHiddenFiles -> true
            entry.isInsideHiddenMediaDir && entry.isImage -> settings.showHiddenImages
            else -> settings.showHiddenFiles
        }
    }

    private fun sortSearchResults(list: List<SearchResultItem>): List<SearchResultItem> {
        return list.sortedWith(
            compareByDescending<SearchResultItem> { it.score }
                .thenBy { !it.entry.isDirectory }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.entry.name }
        )
    }

    private fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.US), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun hasWordBoundaryMatch(text: String, token: String): Boolean {
        var index = text.indexOf(token)
        while (index >= 0) {
            if (index == 0) return true
            val prev = text[index - 1]
            if (!prev.isLetterOrDigit()) return true
            index = text.indexOf(token, index + 1)
        }
        return false
    }

    private fun isOrderedSubsequence(haystack: String, needle: String): Boolean {
        if (needle.length > haystack.length) return false
        var hi = 0
        var ni = 0
        var maxGap = 0
        var lastMatch = -1
        while (hi < haystack.length && ni < needle.length) {
            if (haystack[hi] == needle[ni]) {
                if (lastMatch >= 0) {
                    val gap = hi - lastMatch - 1
                    if (gap > maxGap) maxGap = gap
                }
                lastMatch = hi
                ni++
            }
            hi++
        }
        return ni == needle.length && maxGap <= 4
    }
}
