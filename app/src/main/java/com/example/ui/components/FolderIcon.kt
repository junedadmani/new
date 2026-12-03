package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.FileUtils
import com.example.model.FileEntry
import com.example.model.FolderIconStyle
import com.example.model.StorageSourceType
import com.example.ui.theme.LocalSkyFilesSettings
import java.io.File

@Composable
fun SkyFolderIcon(
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    style: FolderIconStyle = LocalSkyFilesSettings.current.folderIconStyle,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val secondaryTint = MaterialTheme.colorScheme.secondary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    when (style) {
        FolderIconStyle.SKY_GLASS -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                // Back folder tab
                val backPath = Path().apply {
                    moveTo(w * 0.08f, h * 0.24f)
                    lineTo(w * 0.08f, h * 0.78f)
                    lineTo(w * 0.92f, h * 0.78f)
                    lineTo(w * 0.92f, h * 0.30f)
                    lineTo(w * 0.50f, h * 0.30f)
                    lineTo(w * 0.41f, h * 0.18f)
                    lineTo(w * 0.14f, h * 0.18f)
                    close()
                }
                drawPath(
                    path = backPath,
                    brush = Brush.linearGradient(
                        colors = listOf(tint.copy(alpha = 0.65f), secondaryTint.copy(alpha = 0.8f)),
                        start = Offset(0f, 0f),
                        end = Offset(w, h)
                    )
                )
                // Inner glowing sheet
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(w * 0.15f, h * 0.28f),
                    size = Size(w * 0.70f, h * 0.20f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                )
                // Front frosted glass body
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(tint.copy(alpha = 0.96f), tint.copy(alpha = 0.74f)),
                        start = Offset(0f, h * 0.32f),
                        end = Offset(w, h * 0.92f)
                    ),
                    topLeft = Offset(w * 0.06f, h * 0.34f),
                    size = Size(w * 0.88f, h * 0.54f),
                    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f)
                )
                // Top specular highlight
                drawLine(
                    color = Color.White.copy(alpha = 0.45f),
                    start = Offset(w * 0.16f, h * 0.37f),
                    end = Offset(w * 0.84f, h * 0.37f),
                    strokeWidth = w * 0.035f,
                    cap = StrokeCap.Round
                )
            }
        }

        FolderIconStyle.CLASSIC_FILLED -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.08f, h * 0.22f)
                    quadraticTo(w * 0.08f, h * 0.16f, w * 0.15f, h * 0.16f)
                    lineTo(w * 0.40f, h * 0.16f)
                    lineTo(w * 0.49f, h * 0.27f)
                    lineTo(w * 0.85f, h * 0.27f)
                    quadraticTo(w * 0.92f, h * 0.27f, w * 0.92f, h * 0.34f)
                    lineTo(w * 0.92f, h * 0.79f)
                    quadraticTo(w * 0.92f, h * 0.86f, w * 0.85f, h * 0.86f)
                    lineTo(w * 0.15f, h * 0.86f)
                    quadraticTo(w * 0.08f, h * 0.86f, w * 0.08f, h * 0.79f)
                    close()
                }
                drawPath(path = path, color = tint)
            }
        }

        FolderIconStyle.MINIMAL_OUTLINE -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.10f, h * 0.24f)
                    quadraticTo(w * 0.10f, h * 0.18f, w * 0.17f, h * 0.18f)
                    lineTo(w * 0.40f, h * 0.18f)
                    lineTo(w * 0.49f, h * 0.29f)
                    lineTo(w * 0.83f, h * 0.29f)
                    quadraticTo(w * 0.90f, h * 0.29f, w * 0.90f, h * 0.36f)
                    lineTo(w * 0.90f, h * 0.78f)
                    quadraticTo(w * 0.90f, h * 0.85f, w * 0.83f, h * 0.85f)
                    lineTo(w * 0.17f, h * 0.85f)
                    quadraticTo(w * 0.10f, h * 0.85f, w * 0.10f, h * 0.78f)
                    close()
                }
                drawPath(path = path, color = tint.copy(alpha = 0.10f))
                drawPath(
                    path = path,
                    color = tint,
                    style = Stroke(width = w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        FolderIconStyle.TAB_ACCENT -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                // Distinct top tab in secondary color
                drawRoundRect(
                    color = secondaryTint,
                    topLeft = Offset(w * 0.08f, h * 0.16f),
                    size = Size(w * 0.42f, h * 0.26f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
                )
                // Main body in primary color
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.08f, h * 0.30f),
                    size = Size(w * 0.84f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.13f, w * 0.13f)
                )
                // Accent pill stripe
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.32f),
                    topLeft = Offset(w * 0.18f, h * 0.68f),
                    size = Size(w * 0.30f, h * 0.07f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                )
            }
        }

        FolderIconStyle.ROUNDED_SQUIRCLE -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(RoundedCornerShape(size * 0.30f))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                SkyFolderIcon(
                    size = size * 0.64f,
                    style = FolderIconStyle.CLASSIC_FILLED,
                    tint = tint
                )
            }
        }

        FolderIconStyle.NEON_CYBER -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.09f, h * 0.22f)
                    lineTo(w * 0.38f, h * 0.22f)
                    lineTo(w * 0.48f, h * 0.32f)
                    lineTo(w * 0.91f, h * 0.32f)
                    lineTo(w * 0.91f, h * 0.82f)
                    lineTo(w * 0.09f, h * 0.82f)
                    close()
                }
                // Dark core
                drawPath(path = path, color = surfaceColor.copy(alpha = 0.92f))
                // Outer soft glow
                drawPath(
                    path = path,
                    color = tint.copy(alpha = 0.30f),
                    style = Stroke(width = w * 0.12f, join = StrokeJoin.Miter)
                )
                // Crisp neon rim
                drawPath(
                    path = path,
                    brush = Brush.linearGradient(listOf(tint, secondaryTint)),
                    style = Stroke(width = w * 0.055f, join = StrokeJoin.Round)
                )
                // Corner telemetry dot
                drawCircle(
                    color = secondaryTint.copy(alpha = 0.95f),
                    radius = w * 0.055f,
                    center = Offset(w * 0.77f, h * 0.67f)
                )
                // Subtle accent line
                drawLine(
                    color = onSurfaceColor.copy(alpha = 0.35f),
                    start = Offset(w * 0.20f, h * 0.67f),
                    end = Offset(w * 0.55f, h * 0.67f),
                    strokeWidth = w * 0.045f,
                    cap = StrokeCap.Round
                )
            }
        }

        FolderIconStyle.MAC_AQUA -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                // Back folder silhouette
                val backPath = Path().apply {
                    moveTo(w * 0.07f, h * 0.22f)
                    quadraticTo(w * 0.07f, h * 0.16f, w * 0.14f, h * 0.16f)
                    lineTo(w * 0.39f, h * 0.16f)
                    lineTo(w * 0.48f, h * 0.26f)
                    lineTo(w * 0.86f, h * 0.26f)
                    quadraticTo(w * 0.93f, h * 0.26f, w * 0.93f, h * 0.33f)
                    lineTo(w * 0.93f, h * 0.80f)
                    quadraticTo(w * 0.93f, h * 0.86f, w * 0.86f, h * 0.86f)
                    lineTo(w * 0.14f, h * 0.86f)
                    quadraticTo(w * 0.07f, h * 0.86f, w * 0.07f, h * 0.80f)
                    close()
                }
                drawPath(
                    path = backPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(tint.copy(alpha = 0.72f), tint.copy(alpha = 0.95f))
                    )
                )
                // Layered front aqua cover
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            tint.copy(alpha = 0.92f),
                            secondaryTint.copy(alpha = 0.85f)
                        ),
                        startY = h * 0.31f,
                        endY = h * 0.87f
                    ),
                    topLeft = Offset(w * 0.07f, h * 0.31f),
                    size = Size(w * 0.86f, h * 0.55f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                )
                // Gloss ridge
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.30f),
                    topLeft = Offset(w * 0.11f, h * 0.33f),
                    size = Size(w * 0.78f, h * 0.09f),
                    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
                )
            }
        }

        FolderIconStyle.PAPER_FOLIO -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                // Back folder tab
                drawRoundRect(
                    color = tint.copy(alpha = 0.78f),
                    topLeft = Offset(w * 0.09f, h * 0.17f),
                    size = Size(w * 0.42f, h * 0.25f),
                    cornerRadius = CornerRadius(w * 0.09f, w * 0.09f)
                )
                drawRoundRect(
                    color = tint.copy(alpha = 0.82f),
                    topLeft = Offset(w * 0.09f, h * 0.26f),
                    size = Size(w * 0.82f, h * 0.54f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                )
                // Crisp protruding white sheet
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.17f, h * 0.22f),
                    size = Size(w * 0.66f, h * 0.36f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
                // Front pocket
                drawRoundRect(
                    brush = Brush.linearGradient(listOf(tint, secondaryTint)),
                    topLeft = Offset(w * 0.07f, h * 0.38f),
                    size = Size(w * 0.86f, h * 0.48f),
                    cornerRadius = CornerRadius(w * 0.13f, w * 0.13f)
                )
            }
        }

        FolderIconStyle.DUOTONE_SOFT -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.08f, h * 0.24f)
                    quadraticTo(w * 0.08f, h * 0.17f, w * 0.16f, h * 0.17f)
                    lineTo(w * 0.41f, h * 0.17f)
                    lineTo(w * 0.50f, h * 0.28f)
                    lineTo(w * 0.84f, h * 0.28f)
                    quadraticTo(w * 0.92f, h * 0.28f, w * 0.92f, h * 0.36f)
                    lineTo(w * 0.92f, h * 0.78f)
                    quadraticTo(w * 0.92f, h * 0.85f, w * 0.84f, h * 0.85f)
                    lineTo(w * 0.16f, h * 0.85f)
                    quadraticTo(w * 0.08f, h * 0.85f, w * 0.08f, h * 0.78f)
                    close()
                }
                drawPath(path = path, color = tint.copy(alpha = 0.24f))
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.23f),
                    size = Size(w * 0.28f, h * 0.11f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
                drawCircle(
                    color = secondaryTint,
                    radius = w * 0.065f,
                    center = Offset(w * 0.76f, h * 0.67f)
                )
            }
        }

        FolderIconStyle.PIXEL_RETRO -> {
            Canvas(modifier = modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val step = Path().apply {
                    moveTo(w * 0.10f, h * 0.20f)
                    lineTo(w * 0.42f, h * 0.20f)
                    lineTo(w * 0.42f, h * 0.28f)
                    lineTo(w * 0.90f, h * 0.28f)
                    lineTo(w * 0.90f, h * 0.82f)
                    lineTo(w * 0.10f, h * 0.82f)
                    close()
                }
                drawPath(path = step, color = tint)
                drawRect(
                    color = secondaryTint.copy(alpha = 0.85f),
                    topLeft = Offset(w * 0.10f, h * 0.36f),
                    size = Size(w * 0.80f, h * 0.10f)
                )
                drawRect(
                    color = Color.White.copy(alpha = 0.45f),
                    topLeft = Offset(w * 0.18f, h * 0.64f),
                    size = Size(w * 0.26f, h * 0.08f)
                )
            }
        }
    }
}

@Composable
fun FileEntryLeadingVisual(
    entry: FileEntry,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    thumbnailVersion: Int = 0,
    onEnsureThumbnailCached: (() -> Unit)? = null
) {
    val settings = LocalSkyFilesSettings.current
    if (entry.isDirectory) {
        SkyFolderIcon(
            modifier = modifier,
            size = size,
            style = settings.folderIconStyle,
            tint = MaterialTheme.colorScheme.primary
        )
        return
    }

    val canShowThumb = settings.showImageThumbnails && entry.isImage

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
                modifier = modifier
                    .size(size)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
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
            }
            return
        } else if (onEnsureThumbnailCached != null) {
            LaunchedEffect(entry.id, thumbnailVersion) {
                onEnsureThumbnailCached()
            }
        }
    }

    val (icon, tint) = when {
        entry.isImage -> Icons.Rounded.Image to Color(0xFF0EA5E9)
        FileUtils.isVideoFile(entry.name, entry.mimeType) -> Icons.Rounded.VideoFile to Color(0xFFEC4899)
        FileUtils.isAudioFile(entry.name, entry.mimeType) -> Icons.Rounded.AudioFile to Color(0xFF8B5CF6)
        entry.mimeType == "application/pdf" || entry.name.endsWith(".pdf", true) ->
            Icons.Rounded.PictureAsPdf to Color(0xFFEF4444)
        FileUtils.isAppInstallerFile(entry.name, entry.mimeType) ->
            Icons.Rounded.InstallMobile to Color(0xFF10B981)
        FileUtils.isArchiveFile(entry.name) -> Icons.Rounded.FolderZip to Color(0xFFF59E0B)
        FileUtils.isTextPreviewable(entry.name, entry.mimeType) -> {
            val isCode = entry.name.substringAfterLast('.', "").lowercase() in setOf(
                "kt", "java", "py", "js", "ts", "json", "xml", "html", "css", "sh", "gradle"
            )
            if (isCode) Icons.Rounded.Code to Color(0xFF10B981)
            else Icons.Rounded.Description to Color(0xFF3B82F6)
        }
        else -> Icons.Rounded.InsertDriveFile to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = entry.name,
            tint = tint,
            modifier = Modifier.size(size * 0.55f)
        )
    }
}
