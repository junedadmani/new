package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.FileUtils
import com.example.model.FileEntry
import com.example.model.StorageSourceType
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

@Composable
fun ImageGalleryViewerDialog(
    preview: FilePreviewState.ImagePreview,
    confirmBeforeDelete: Boolean = true,
    thumbnailVersion: Int = 0,
    onEnsureThumbnailCached: (FileEntry) -> Unit = {},
    onPageActive: (Int) -> Unit,
    onRetryLoad: (FileEntry) -> Unit,
    onOpenWith: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onDelete: (FileEntry) -> Unit = {},
    onShowDetails: (FileEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val images = preview.images
    if (images.isEmpty()) return

    val context = LocalContext.current
    val safeInitial = preview.initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { images.size }
    )
    val filmstripState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showChrome by remember { mutableStateOf(true) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var pendingDeleteEntry by remember { mutableStateOf<FileEntry?>(null) }

    BackHandler {
        when {
            pendingDeleteEntry != null -> pendingDeleteEntry = null
            showInfoDialog -> showInfoDialog = false
            else -> onDismiss()
        }
    }

    LaunchedEffect(pagerState.currentPage, images.size) {
        val activeIdx = pagerState.currentPage.coerceIn(0, images.lastIndex)
        onPageActive(activeIdx)
        if (images.size > 1) {
            filmstripState.animateScrollToItem(
                index = (activeIdx - 2).coerceAtLeast(0)
            )
        }
    }

    val currentEntry = images.getOrElse(pagerState.currentPage) { images.first() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                // Consume background touches so underlying browser items cannot be tapped
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                }
            }
            .testTag("image_gallery_viewer")
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            key = { idx -> images[idx].id },
            modifier = Modifier
                .fillMaxSize()
                .testTag("image_gallery_pager")
        ) { pageIndex ->
            val item = images[pageIndex]
            val model = preview.resolvedModels[item.id]
            val isLoading = item.id in preview.loadingIds
            val errorMessage = preview.failedMessages[item.id]

            GalleryImagePage(
                entry = item,
                model = model,
                isLoading = isLoading,
                errorMessage = errorMessage,
                isCurrentPage = pagerState.currentPage == pageIndex,
                onTapToggleChrome = { showChrome = !showChrome },
                onRetry = { onRetryLoad(item) }
            )
        }

        // Top Chrome Bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.86f),
                                Color.Black.copy(alpha = 0.50f),
                                Color.Transparent
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("image_preview_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close preview",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentEntry.name,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val counterText = if (images.size > 1) {
                            "${pagerState.currentPage + 1} of ${images.size} • ${FileUtils.formatBytes(currentEntry.sizeBytes)}"
                        } else {
                            FileUtils.formatBytes(currentEntry.sizeBytes)
                        }
                        Text(
                            text = counterText,
                            color = Color.White.copy(alpha = 0.74f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { onOpenWith(currentEntry) },
                        modifier = Modifier.testTag("image_preview_open_with_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = stringResource(R.string.cd_open_with),
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = { onShare(currentEntry) },
                        modifier = Modifier.testTag("image_preview_share_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.cd_share),
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = { showInfoDialog = true },
                        modifier = Modifier.testTag("image_preview_info_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Image details",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Bottom Controls, Handy Delete Action & Modern Thumbnail Filmstrip
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.62f),
                                Color.Black.copy(alpha = 0.90f)
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                    .padding(top = 20.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (images.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = if (pagerState.currentPage > 0) 0.16f else 0.06f),
                            border = BorderStroke(
                                1.dp,
                                Color.White.copy(alpha = if (pagerState.currentPage > 0) 0.20f else 0.08f)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = pagerState.currentPage > 0) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                }
                                .testTag("image_gallery_prev_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronLeft,
                                    contentDescription = "Previous image",
                                    tint = Color.White.copy(alpha = if (pagerState.currentPage > 0) 1f else 0.35f)
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF1A1D26).copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${images.size}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }

                            GalleryDeletePillButton(
                                onClick = {
                                    if (confirmBeforeDelete || currentEntry.sourceType.isRemoteNetwork) {
                                        pendingDeleteEntry = currentEntry
                                    } else {
                                        onDelete(currentEntry)
                                    }
                                }
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = if (pagerState.currentPage < images.lastIndex) 0.16f else 0.06f),
                            border = BorderStroke(
                                1.dp,
                                Color.White.copy(alpha = if (pagerState.currentPage < images.lastIndex) 0.20f else 0.08f)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = pagerState.currentPage < images.lastIndex) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                }
                                .testTag("image_gallery_next_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Next image",
                                    tint = Color.White.copy(alpha = if (pagerState.currentPage < images.lastIndex) 1f else 0.35f)
                                )
                            }
                        }
                    }

                    // Frosted Glass Filmstrip Dock
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xFF141720).copy(alpha = 0.84f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                    ) {
                        LazyRow(
                            state = filmstripState,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("image_gallery_filmstrip")
                        ) {
                            itemsIndexed(images, key = { _, item -> item.id }) { idx, item ->
                                val isSelected = idx == pagerState.currentPage
                                val thumbWidth by animateDpAsState(
                                    targetValue = if (isSelected) 60.dp else 46.dp,
                                    animationSpec = spring(),
                                    label = "thumb_width"
                                )
                                val thumbAlpha by animateFloatAsState(
                                    targetValue = if (isSelected) 1f else 0.78f,
                                    animationSpec = spring(),
                                    label = "thumb_alpha"
                                )

                                val isRemote = item.sourceType != StorageSourceType.LOCAL_PATH &&
                                    item.sourceType != StorageSourceType.SAF_TREE &&
                                    item.sourceType != StorageSourceType.CLOUD_SAF

                                val cachedThumbFile = remember(item.id, thumbnailVersion) {
                                    if (!isRemote) {
                                        null
                                    } else {
                                        val safeName = FileUtils.sanitizeSingleName(item.name)
                                        if (safeName == null) {
                                            null
                                        } else {
                                            val cacheDir = File(context.cacheDir, "skyfiles_preview")
                                            val cacheKey = "${item.id.hashCode().toUInt()}_${item.sizeBytes}_${item.lastModifiedMs}_$safeName"
                                            File(cacheDir, cacheKey).takeIf {
                                                it.exists() && (item.sizeBytes <= 0L || it.length() == item.sizeBytes)
                                            }
                                        }
                                    }
                                }

                                val thumbModel = preview.resolvedModels[item.id] ?: cachedThumbFile

                                LaunchedEffect(item.id) {
                                    if (thumbModel == null && isRemote) {
                                        onEnsureThumbnailCached(item)
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .width(thumbWidth)
                                        .height(58.dp)
                                        .alpha(thumbAlpha)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF232734))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.22f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable {
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        }
                                        .testTag("image_gallery_thumb_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (thumbModel != null) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(thumbModel)
                                                .size(200)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = item.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Image,
                                            contentDescription = item.name,
                                            tint = Color.White.copy(alpha = 0.48f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    GalleryDeletePillButton(
                        onClick = {
                            if (confirmBeforeDelete || currentEntry.sourceType.isRemoteNetwork) {
                                pendingDeleteEntry = currentEntry
                            } else {
                                onDelete(currentEntry)
                            }
                        }
                    )
                }
            }
        }

        if (showInfoDialog) {
            val e = currentEntry
            AlertDialog(
                onDismissRequest = { showInfoDialog = false },
                title = { Text("Image Details") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailRowForGallery("Name", e.name)
                        DetailRowForGallery("Type", e.mimeType)
                        DetailRowForGallery("Size", FileUtils.formatBytes(e.sizeBytes))
                        DetailRowForGallery("Modified", FileUtils.formatDate(e.lastModifiedMs))
                        DetailRowForGallery("Location", e.path)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showInfoDialog = false }) { Text("Close") }
                }
            )
        }

        pendingDeleteEntry?.let { entryToDelete ->
            val isRemote = entryToDelete.sourceType.isRemoteNetwork
            AlertDialog(
                onDismissRequest = { pendingDeleteEntry = null },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = { Text(if (isRemote) "Delete Image Permanently?" else "Move Image to Trash?") },
                text = {
                    Text(
                        if (isRemote) {
                            "Trash is not used on network servers. \"${entryToDelete.name}\" will be permanently deleted right away and cannot be restored."
                        } else {
                            "\"${entryToDelete.name}\" will be moved to Trash where you can restore it or delete it forever."
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            pendingDeleteEntry = null
                            onDelete(entryToDelete)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("image_preview_confirm_delete_btn")
                    ) {
                        Text(if (isRemote) "Delete Permanently" else "Move to Trash")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteEntry = null }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
private fun GalleryDeletePillButton(
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color(0xFF47181D).copy(alpha = 0.88f),
        border = BorderStroke(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.45f)),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("image_preview_delete_btn")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete image",
                tint = Color(0xFFFF8A8A),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Delete",
                color = Color(0xFFFFD8D8),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun GalleryImagePage(
    entry: FileEntry,
    model: Any?,
    isLoading: Boolean,
    errorMessage: String?,
    isCurrentPage: Boolean,
    onTapToggleChrome: () -> Unit,
    onRetry: () -> Unit
) {
    var scale by remember(entry.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(entry.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(entry.id) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && scale != 1f) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(entry.id) {
                detectTapGestures(
                    onTap = { onTapToggleChrome() },
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val targetScale = 2.4f
                            val cx = containerSize.width / 2f
                            val cy = containerSize.height / 2f
                            val maxX = ((containerSize.width * (targetScale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((containerSize.height * (targetScale - 1f)) / 2f).coerceAtLeast(0f)
                            scale = targetScale
                            offsetX = ((cx - tapOffset.x) * (targetScale - 1f)).coerceIn(-maxX, maxX)
                            offsetY = ((cy - tapOffset.y) * (targetScale - 1f)).coerceIn(-maxY, maxY)
                        }
                    }
                )
            }
            .pointerInput(entry.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var didTransform = false
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2 || scale > 1.02f) {
                            didTransform = true
                            val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val maxX = ((containerSize.width * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((containerSize.height * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            val nextX = if (newScale > 1.02f) (offsetX + panChange.x).coerceIn(-maxX, maxX) else 0f
                            val nextY = if (newScale > 1.02f) (offsetY + panChange.y).coerceIn(-maxY, maxY) else 0f

                            // At zoomed edges, yield single-finger horizontal drag to HorizontalPager if panning further out
                            val hittingHorizontalEdge = pointerCount == 1 &&
                                scale > 1.02f &&
                                abs(panChange.x) > abs(panChange.y) &&
                                ((offsetX >= maxX - 1f && panChange.x > 0f) ||
                                    (offsetX <= -maxX + 1f && panChange.x < 0f))

                            scale = newScale
                            offsetX = nextX
                            offsetY = nextY

                            if (!hittingHorizontalEdge) {
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (didTransform && scale <= 1.02f) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            model != null -> {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(model)
                        .crossfade(true)
                        .build(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            }
            errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = errorMessage,
                        color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Retry")
                    }
                }
            }
            else -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (isLoading) "Loading ${entry.name}..." else "Preparing image...",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRowForGallery(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}
