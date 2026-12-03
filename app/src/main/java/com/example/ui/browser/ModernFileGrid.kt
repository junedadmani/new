package com.example.ui.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.FileUtils
import com.example.model.FileEntry
import com.example.model.ItemSizePreset
import com.example.model.StorageSourceType
import com.example.ui.components.SkyFolderIcon
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor
import com.example.ui.theme.LocalSkyFilesSettings
import java.io.File

@Composable
internal fun ModernFileGrid(
    entries: List<FileEntry>,
    sizePreset: ItemSizePreset,
    horizontalEdgePad: Dp,
    isSelectionMode: Boolean,
    selectedIds: Set<String>,
    isVaultMode: Boolean,
    showExtensions: Boolean,
    onClick: (FileEntry) -> Unit,
    onLongClick: (FileEntry) -> Unit,
    onOpenWith: (FileEntry) -> Unit,
    onBookmark: (FileEntry) -> Unit,
    onHideInVault: (FileEntry) -> Unit,
    onCopy: (FileEntry) -> Unit,
    onMove: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onRename: (FileEntry) -> Unit,
    onDelete: (FileEntry) -> Unit,
    onInfo: (FileEntry) -> Unit,
    onOpenArchive: (FileEntry) -> Unit = {},
    onExtractHere: (FileEntry) -> Unit = {},
    onCompress: (FileEntry) -> Unit = {},
    relativePathsById: Map<String, String> = emptyMap(),
    otherPaneTitle: String? = null,
    onCopyToOtherPane: ((FileEntry) -> Unit)? = null,
    onMoveToOtherPane: ((FileEntry) -> Unit)? = null,
    thumbnailVersion: Int = 0,
    onEnsureThumbnailCached: (FileEntry) -> Unit = {},
    gridState: LazyGridState = rememberLazyGridState(),
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = when (sizePreset) {
            ItemSizePreset.SMALL -> when {
                maxWidth >= 840.dp -> 5
                maxWidth >= 600.dp -> 4
                else -> 3
            }
            ItemSizePreset.NORMAL -> when {
                maxWidth >= 840.dp -> 4
                maxWidth >= 600.dp -> 3
                else -> 2
            }
            ItemSizePreset.LARGE -> when {
                maxWidth >= 840.dp -> 3
                maxWidth >= 600.dp -> 2
                else -> 2
            }
            ItemSizePreset.EXTRA_LARGE -> when {
                maxWidth >= 840.dp -> 2
                maxWidth >= 600.dp -> 2
                else -> 1
            }
        }

        val gridSpacing = when (sizePreset) {
            ItemSizePreset.SMALL -> 6.dp
            ItemSizePreset.NORMAL -> 7.dp
            ItemSizePreset.LARGE -> 8.dp
            ItemSizePreset.EXTRA_LARGE -> 10.dp
        }

        val settings = LocalSkyFilesSettings.current
        val directionHolder = rememberScrollDirectionHolder(gridState)

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("browser_file_grid"),
            contentPadding = PaddingValues(
                start = horizontalEdgePad,
                end = horizontalEdgePad,
                top = 8.dp,
                bottom = 96.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalArrangement = Arrangement.spacedBy(gridSpacing)
        ) {
            itemsIndexed(entries, key = { _, e -> e.id }) { index, entry ->
                val isSelected = entry.id in selectedIds
                val relPath = relativePathsById[entry.id]
                Box(
                    modifier = Modifier.animateScrollItem(
                        style = settings.scrollAnimationStyle,
                        itemKey = entry.id,
                        index = index,
                        directionHolder = directionHolder,
                        speedScale = settings.folderAnimationSpeed.durationScale
                    )
                ) {
                    if (sizePreset == ItemSizePreset.EXTRA_LARGE) {
                        ShowcaseGridCard(
                            entry = entry,
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            isVaultMode = isVaultMode,
                            showExtensions = showExtensions,
                            relativeFolderPath = relPath,
                            otherPaneTitle = otherPaneTitle,
                            onCopyToOtherPane = onCopyToOtherPane?.let { cb -> { cb(entry) } },
                            onMoveToOtherPane = onMoveToOtherPane?.let { cb -> { cb(entry) } },
                            thumbnailVersion = thumbnailVersion,
                            onEnsureThumbnailCached = onEnsureThumbnailCached,
                            onClick = { onClick(entry) },
                            onLongClick = { onLongClick(entry) },
                            onOpenWith = { onOpenWith(entry) },
                            onOpenArchive = { onOpenArchive(entry) },
                            onExtractHere = { onExtractHere(entry) },
                            onCompress = { onCompress(entry) },
                            onBookmark = { onBookmark(entry) },
                            onHideInVault = { onHideInVault(entry) },
                            onCopy = { onCopy(entry) },
                            onMove = { onMove(entry) },
                            onShare = { onShare(entry) },
                            onRename = { onRename(entry) },
                            onDelete = { onDelete(entry) },
                            onInfo = { onInfo(entry) }
                        )
                    } else {
                        BentoGridTile(
                            entry = entry,
                            sizePreset = sizePreset,
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            isVaultMode = isVaultMode,
                            showExtensions = showExtensions,
                            relativeFolderPath = relPath,
                            otherPaneTitle = otherPaneTitle,
                            onCopyToOtherPane = onCopyToOtherPane?.let { cb -> { cb(entry) } },
                            onMoveToOtherPane = onMoveToOtherPane?.let { cb -> { cb(entry) } },
                            thumbnailVersion = thumbnailVersion,
                            onEnsureThumbnailCached = onEnsureThumbnailCached,
                            onClick = { onClick(entry) },
                            onLongClick = { onLongClick(entry) },
                            onOpenWith = { onOpenWith(entry) },
                            onOpenArchive = { onOpenArchive(entry) },
                            onExtractHere = { onExtractHere(entry) },
                            onCompress = { onCompress(entry) },
                            onBookmark = { onBookmark(entry) },
                            onHideInVault = { onHideInVault(entry) },
                            onCopy = { onCopy(entry) },
                            onMove = { onMove(entry) },
                            onShare = { onShare(entry) },
                            onRename = { onRename(entry) },
                            onDelete = { onDelete(entry) },
                            onInfo = { onInfo(entry) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BentoGridTile(
    entry: FileEntry,
    sizePreset: ItemSizePreset,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isVaultMode: Boolean,
    showExtensions: Boolean,
    relativeFolderPath: String? = null,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    thumbnailVersion: Int,
    onEnsureThumbnailCached: (FileEntry) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenWith: () -> Unit,
    onOpenArchive: () -> Unit,
    onExtractHere: () -> Unit,
    onCompress: () -> Unit,
    onBookmark: () -> Unit,
    onHideInVault: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onInfo: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    val cardShape = when (sizePreset) {
        ItemSizePreset.SMALL -> RoundedCornerShape(14.dp)
        ItemSizePreset.NORMAL -> RoundedCornerShape(17.dp)
        else -> RoundedCornerShape(20.dp)
    }
    val stageShape = when (sizePreset) {
        ItemSizePreset.SMALL -> RoundedCornerShape(11.dp)
        ItemSizePreset.NORMAL -> RoundedCornerShape(13.dp)
        else -> RoundedCornerShape(15.dp)
    }
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow)
        },
        animationSpec = spring(),
        label = "grid_tile_bg"
    )
    val outerPadding = when (sizePreset) {
        ItemSizePreset.SMALL -> 5.dp
        ItemSizePreset.NORMAL -> 7.dp
        else -> 8.dp
    }
    val stageAspect = when (sizePreset) {
        ItemSizePreset.SMALL -> 1.12f
        ItemSizePreset.NORMAL -> 1.24f
        else -> 0.98f
    }

    Surface(
        shape = cardShape,
        color = containerColor,
        tonalElevation = if (isSelected) 3.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .let { mod ->
                if (isSelected) {
                    mod.border(1.5.dp, MaterialTheme.colorScheme.primary, cardShape)
                } else {
                    mod.glassSpecularBorder(cardShape)
                }
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .alpha(if (entry.isHidden) 0.84f else 1f)
            .testTag("file_grid_tile_${entry.name}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(outerPadding),
            verticalArrangement = Arrangement.spacedBy(if (sizePreset == ItemSizePreset.SMALL) 5.dp else 6.dp)
        ) {
            // Visual Stage Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(stageAspect)
                    .clip(stageShape)
            ) {
                GridVisualStage(
                    entry = entry,
                    iconSize = when (sizePreset) {
                        ItemSizePreset.SMALL -> 44.dp
                        ItemSizePreset.NORMAL -> 56.dp
                        else -> 72.dp
                    },
                    showPlayIndicator = true,
                    showTypePill = sizePreset != ItemSizePreset.SMALL,
                    thumbnailVersion = thumbnailVersion,
                    onEnsureThumbnailCached = onEnsureThumbnailCached,
                    modifier = Modifier.fillMaxSize()
                )

                if (isSelectionMode) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(22.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (isSelected) "Selected" else "Not selected",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else if (sizePreset != ItemSizePreset.LARGE) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
                            modifier = Modifier.size(28.dp)
                        ) {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.cd_more_options),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        FileGridItemMenu(
                            expanded = menuOpen,
                            entry = entry,
                            isVaultMode = isVaultMode,
                            otherPaneTitle = otherPaneTitle,
                            onCopyToOtherPane = onCopyToOtherPane,
                            onMoveToOtherPane = onMoveToOtherPane,
                            onDismiss = { menuOpen = false },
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

            // Metadata Footer
            if (sizePreset == ItemSizePreset.LARGE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = FileUtils.displayName(entry, showExtensions),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val baseSub = if (entry.isDirectory) {
                            entry.childCount?.let { "$it items" } ?: "Folder"
                        } else {
                            FileUtils.formatBytes(entry.sizeBytes)
                        }
                        val subtitle = if (!relativeFolderPath.isNullOrEmpty()) "$baseSub • $relativeFolderPath" else baseSub
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!isSelectionMode) {
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.cd_more_options),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            FileGridItemMenu(
                                expanded = menuOpen,
                                entry = entry,
                                isVaultMode = isVaultMode,
                                otherPaneTitle = otherPaneTitle,
                                onCopyToOtherPane = onCopyToOtherPane,
                                onMoveToOtherPane = onMoveToOtherPane,
                                onDismiss = { menuOpen = false },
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
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = FileUtils.displayName(entry, showExtensions),
                        style = if (sizePreset == ItemSizePreset.SMALL) {
                            MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                        } else {
                            MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (sizePreset != ItemSizePreset.SMALL) {
                        val baseSub = if (entry.isDirectory) {
                            entry.childCount?.let { "$it items" } ?: "Folder"
                        } else {
                            FileUtils.formatBytes(entry.sizeBytes)
                        }
                        val subtitle = if (!relativeFolderPath.isNullOrEmpty()) "$baseSub • $relativeFolderPath" else baseSub
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShowcaseGridCard(
    entry: FileEntry,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isVaultMode: Boolean,
    showExtensions: Boolean,
    relativeFolderPath: String? = null,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    thumbnailVersion: Int,
    onEnsureThumbnailCached: (FileEntry) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenWith: () -> Unit,
    onOpenArchive: () -> Unit,
    onExtractHere: () -> Unit,
    onCompress: () -> Unit,
    onBookmark: () -> Unit,
    onHideInVault: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onInfo: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(22.dp)
    val stageShape = RoundedCornerShape(16.dp)
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            glassSurfaceColor(MaterialTheme.colorScheme.surfaceContainerLow)
        },
        animationSpec = spring(),
        label = "showcase_bg"
    )

    Surface(
        shape = cardShape,
        color = containerColor,
        tonalElevation = if (isSelected) 4.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .let { mod ->
                if (isSelected) {
                    mod.border(2.dp, MaterialTheme.colorScheme.primary, cardShape)
                } else {
                    mod.glassSpecularBorder(cardShape)
                }
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .alpha(if (entry.isHidden) 0.84f else 1f)
            .testTag("file_showcase_card_${entry.name}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Wide & Tall Showcase Stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.18f)
                    .clip(stageShape)
            ) {
                GridVisualStage(
                    entry = entry,
                    iconSize = 96.dp,
                    showPlayIndicator = true,
                    showTypePill = true,
                    thumbnailVersion = thumbnailVersion,
                    onEnsureThumbnailCached = onEnsureThumbnailCached,
                    modifier = Modifier.fillMaxSize()
                )

                if (isSelectionMode) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (isSelected) "Selected" else "Not selected",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Editorial Metadata & Action Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = FileUtils.displayName(entry, showExtensions),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val baseMeta = if (entry.isDirectory) {
                        val count = entry.childCount?.let { "$it items • " } ?: "Folder • "
                        "$count${FileUtils.formatDate(entry.lastModifiedMs)}"
                    } else {
                        "${FileUtils.formatBytes(entry.sizeBytes)} • ${FileUtils.formatDate(entry.lastModifiedMs)}"
                    }
                    val meta = if (!relativeFolderPath.isNullOrEmpty()) "$relativeFolderPath • $baseMeta" else baseMeta
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!isSelectionMode) {
                    val isVideoOrAudio = !entry.isDirectory &&
                        (FileUtils.isVideoFile(entry.name, entry.mimeType) ||
                            FileUtils.isAudioFile(entry.name, entry.mimeType))
                    val isPdf = !entry.isDirectory && FileUtils.isPdfFile(entry.name, entry.mimeType)
                    if (isVideoOrAudio || isPdf) {
                        FilledTonalButton(
                            onClick = onOpenWith,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isVideoOrAudio) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isVideoOrAudio) "Play" else "Open",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FileGridItemMenu(
                            expanded = menuOpen,
                            entry = entry,
                            isVaultMode = isVaultMode,
                            otherPaneTitle = otherPaneTitle,
                            onCopyToOtherPane = onCopyToOtherPane,
                            onMoveToOtherPane = onMoveToOtherPane,
                            onDismiss = { menuOpen = false },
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
}

@Composable
private fun GridVisualStage(
    entry: FileEntry,
    iconSize: Dp,
    showPlayIndicator: Boolean,
    showTypePill: Boolean,
    thumbnailVersion: Int,
    onEnsureThumbnailCached: (FileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = LocalSkyFilesSettings.current
    val isVideo = !entry.isDirectory && FileUtils.isVideoFile(entry.name, entry.mimeType)
    val isAudio = !entry.isDirectory && FileUtils.isAudioFile(entry.name, entry.mimeType)
    val isPdf = !entry.isDirectory && FileUtils.isPdfFile(entry.name, entry.mimeType)

    val canShowThumb = !entry.isDirectory &&
        settings.showImageThumbnails &&
        entry.isImage

    if (canShowThumb) {
        val context = LocalContext.current
        val cacheDir = remember(context) { File(context.cacheDir, "skyfiles_preview") }
        val safeName = remember(entry.name) { FileUtils.sanitizeSingleName(entry.name) ?: "preview" }
        val cacheKey = remember(entry.id, entry.sizeBytes, entry.lastModifiedMs) {
            "${entry.id.hashCode().toUInt()}_${entry.sizeBytes}_${entry.lastModifiedMs}_$safeName"
        }
        val cachedFile = remember(cacheKey, thumbnailVersion) { File(cacheDir, cacheKey) }
        val isCached = remember(cachedFile, thumbnailVersion) { cachedFile.exists() }

        val model: Any? = when {
            entry.sourceType == StorageSourceType.LOCAL_PATH -> File(entry.path)
            entry.sourceType == StorageSourceType.SAF_TREE || entry.sourceType == StorageSourceType.CLOUD_SAF -> entry.uriString ?: entry.path
            isCached -> cachedFile
            else -> null
        }

        if (model != null) {
            Box(
                modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(model)
                        .crossfade(true)
                        .build(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (showTypePill) {
                    StageTypeBadge(
                        label = FileUtils.fileExtensionLabel(entry.name),
                        containerColor = Color.Black.copy(alpha = 0.56f),
                        contentColor = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    )
                }
            }
            return
        } else {
            LaunchedEffect(entry.id, thumbnailVersion) {
                onEnsureThumbnailCached(entry)
            }
        }
    }

    val stageStyle: Pair<Color, ImageVector?> = when {
        entry.isDirectory -> MaterialTheme.colorScheme.primary to null
        entry.isImage -> Color(0xFF0EA5E9) to Icons.Rounded.Image
        isVideo -> Color(0xFFEC4899) to Icons.Rounded.VideoFile
        isAudio -> Color(0xFF8B5CF6) to Icons.Rounded.AudioFile
        isPdf -> Color(0xFFEF4444) to Icons.Rounded.PictureAsPdf
        FileUtils.isArchiveFile(entry.name) -> Color(0xFFF59E0B) to Icons.Rounded.FolderZip
        FileUtils.isTextPreviewable(entry.name, entry.mimeType) -> {
            val isCode = entry.name.substringAfterLast('.', "").lowercase() in setOf(
                "kt", "java", "py", "js", "ts", "json", "xml", "html", "css", "sh", "gradle"
            )
            if (isCode) Color(0xFF10B981) to Icons.Rounded.Code
            else Color(0xFF3B82F6) to Icons.Rounded.Description
        }
        else -> MaterialTheme.colorScheme.secondary to Icons.Rounded.InsertDriveFile
    }
    val (stageTint, iconVector) = stageStyle

    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    stageTint.copy(alpha = 0.16f),
                    stageTint.copy(alpha = 0.06f)
                )
            )
        )
    ) {
        if (entry.isDirectory) {
            SkyFolderIcon(
                size = iconSize,
                style = settings.folderIconStyle,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (iconVector != null) {
            Icon(
                imageVector = iconVector,
                contentDescription = entry.name,
                tint = stageTint,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(iconSize)
            )
        }

        if (isVideo && showPlayIndicator) {
            Surface(
                shape = CircleShape,
                color = stageTint.copy(alpha = 0.88f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(iconSize * 0.56f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(iconSize * 0.34f)
                    )
                }
            }
        }

        if (showTypePill) {
            val badgeText = if (entry.isDirectory) {
                entry.childCount?.let { "$it" } ?: "DIR"
            } else {
                FileUtils.fileExtensionLabel(entry.name)
            }
            StageTypeBadge(
                label = badgeText,
                containerColor = stageTint.copy(alpha = 0.18f),
                contentColor = stageTint,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(7.dp)
            )
        }
    }
}

@Composable
private fun StageTypeBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun FileGridItemMenu(
    expanded: Boolean,
    entry: FileEntry,
    isVaultMode: Boolean,
    otherPaneTitle: String? = null,
    onCopyToOtherPane: (() -> Unit)? = null,
    onMoveToOtherPane: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onOpenWith: () -> Unit,
    onOpenArchive: () -> Unit,
    onExtractHere: () -> Unit,
    onCompress: () -> Unit,
    onBookmark: () -> Unit,
    onHideInVault: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onInfo: () -> Unit
) {
    if (expanded) {
        FileActionsBottomSheet(
            entry = entry,
            isVaultMode = isVaultMode,
            otherPaneTitle = otherPaneTitle,
            onCopyToOtherPane = onCopyToOtherPane,
            onMoveToOtherPane = onMoveToOtherPane,
            onOpenWith = {
                onDismiss()
                onOpenWith()
            },
            onOpenArchive = {
                onDismiss()
                onOpenArchive()
            },
            onExtractHere = {
                onDismiss()
                onExtractHere()
            },
            onCompress = {
                onDismiss()
                onCompress()
            },
            onCopy = {
                onDismiss()
                onCopy()
            },
            onMove = {
                onDismiss()
                onMove()
            },
            onShare = {
                onDismiss()
                onShare()
            },
            onRename = {
                onDismiss()
                onRename()
            },
            onDetails = {
                onDismiss()
                onInfo()
            },
            onBookmark = {
                onDismiss()
                onBookmark()
            },
            onHideInVault = {
                onDismiss()
                onHideInVault()
            },
            onDelete = {
                onDismiss()
                onDelete()
            },
            onDismiss = onDismiss
        )
    }
}
