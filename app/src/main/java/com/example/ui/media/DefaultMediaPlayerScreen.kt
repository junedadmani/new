package com.example.ui.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.glassSurfaceColor
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DefaultMediaPlayerScreen(
    title: String,
    filePathOrUri: String,
    isVideo: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val initialOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    LaunchedEffect(activity) {
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
    }

    val uri = remember(filePathOrUri) {
        if (
            filePathOrUri.startsWith("content://") ||
            filePathOrUri.startsWith("file://") ||
            filePathOrUri.startsWith("http://") ||
            filePathOrUri.startsWith("https://")
        ) {
            Uri.parse(filePathOrUri)
        } else {
            Uri.fromFile(File(filePathOrUri))
        }
    }

    var savedResumePositionMs by rememberSaveable(filePathOrUri) { mutableIntStateOf(0) }
    var isLooping by rememberSaveable(filePathOrUri) { mutableStateOf(false) }
    var isFillScreen by rememberSaveable(filePathOrUri) { mutableStateOf(false) }
    var isForcedLandscape by rememberSaveable(filePathOrUri) { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(false) }
    var isPreparing by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var currentPositionMs by remember { mutableIntStateOf(savedResumePositionMs) }
    var durationMs by remember { mutableIntStateOf(1) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var showControls by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var retryCounter by remember { mutableIntStateOf(0) }

    val latestLooping by rememberUpdatedState(isLooping)
    val latestResumePos by rememberUpdatedState(savedResumePositionMs)

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var activeSurfaceRef by remember { mutableStateOf<Surface?>(null) }

    val mediaPlayer = remember(uri, isVideo, retryCounter) {
        runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(
                            if (isVideo) AudioAttributes.CONTENT_TYPE_MOVIE
                            else AudioAttributes.CONTENT_TYPE_MUSIC
                        )
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(context, uri)
                setOnPreparedListener { mp ->
                    isPreparing = false
                    durationMs = mp.duration.coerceAtLeast(1)
                    if (isVideo && mp.videoWidth > 0 && mp.videoHeight > 0) {
                        videoWidth = mp.videoWidth
                        videoHeight = mp.videoHeight
                    }
                    mp.isLooping = latestLooping
                    val resumeAt = latestResumePos.coerceIn(0, durationMs)
                    if (resumeAt > 0) {
                        mp.seekTo(resumeAt)
                        currentPositionMs = resumeAt
                    }
                    mp.start()
                    isPlaying = true
                }
                setOnVideoSizeChangedListener { _, width, height ->
                    if (width > 0 && height > 0) {
                        videoWidth = width
                        videoHeight = height
                    }
                }
                setOnCompletionListener { mp ->
                    if (latestLooping) {
                        runCatching {
                            mp.seekTo(0)
                            mp.start()
                            currentPositionMs = 0
                            isPlaying = true
                        }
                    } else {
                        isPlaying = false
                        currentPositionMs = durationMs
                        savedResumePositionMs = 0
                    }
                }
                setOnErrorListener { _, what, extra ->
                    isPreparing = false
                    isPlaying = false
                    playbackError = "Unable to play this media (code $what/$extra)."
                    true
                }
                if (isVideo) {
                    activeSurfaceRef?.let { surface ->
                        if (surface.isValid) {
                            setSurface(surface)
                        }
                    }
                }
                prepareAsync()
            }
        }.onFailure { err ->
            isPreparing = false
            playbackError = err.message ?: "Unable to open media file."
        }.getOrNull()
    }

    LaunchedEffect(mediaPlayer, isScrubbing) {
        while (true) {
            val mp = mediaPlayer
            if (mp != null && !isPreparing && playbackError == null) {
                runCatching {
                    val dur = mp.duration
                    if (dur > 0) {
                        durationMs = dur
                    }
                    if (!isScrubbing) {
                        val pos = mp.currentPosition.coerceAtLeast(0)
                        currentPositionMs = pos
                        savedResumePositionMs = pos
                    }
                    isPlaying = mp.isPlaying
                }
            }
            delay(200L)
        }
    }

    DisposableEffect(mediaPlayer) {
        onDispose {
            runCatching {
                mediaPlayer?.setSurface(null)
                mediaPlayer?.stop()
            }
            runCatching {
                mediaPlayer?.release()
            }
            if (filePathOrUri.startsWith("http://127.0.0.1")) {
                com.example.data.LocalMediaStreamer.unregisterStream(filePathOrUri)
            }
        }
    }

    DisposableEffect(activity, initialOrientation) {
        onDispose {
            runCatching {
                activeSurfaceRef?.release()
                activeSurfaceRef = null
            }
            if (activity != null && activity.requestedOrientation != initialOrientation) {
                activity.requestedOrientation = initialOrientation
            }
        }
    }

    fun releaseAndExit() {
        runCatching {
            mediaPlayer?.setSurface(null)
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        if (activity != null && activity.requestedOrientation != initialOrientation) {
            activity.requestedOrientation = initialOrientation
        }
        onBack()
    }

    BackHandler {
        releaseAndExit()
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (isPreparing || playbackError != null) return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                isPlaying = false
            } else {
                if (currentPositionMs >= durationMs - 250) {
                    mp.seekTo(0)
                    currentPositionMs = 0
                    savedResumePositionMs = 0
                }
                mp.start()
                isPlaying = true
            }
        }
    }

    fun seekTo(pos: Int) {
        val clamped = pos.coerceIn(0, durationMs.coerceAtLeast(1))
        currentPositionMs = clamped
        savedResumePositionMs = clamped
        runCatching {
            mediaPlayer?.seekTo(clamped)
        }
    }

    fun skipBy(deltaMs: Int) {
        seekTo(currentPositionMs + deltaMs)
    }

    fun restart() {
        seekTo(0)
        runCatching {
            val mp = mediaPlayer ?: return
            if (!isPreparing && playbackError == null) {
                mp.start()
                isPlaying = true
            }
        }
    }

    fun toggleLoop() {
        isLooping = !isLooping
        runCatching {
            mediaPlayer?.isLooping = isLooping
        }
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isCurrentlyLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    fun toggleOrientation() {
        val act = activity ?: return
        val nextLandscape = !isCurrentlyLandscape
        isForcedLandscape = nextLandscape
        act.requestedOrientation = if (nextLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    if (isVideo) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    showControls = !showControls
                }
                .testTag("default_media_player_screen")
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                val aspectRatio = if (videoWidth > 0 && videoHeight > 0) {
                    videoWidth.toFloat() / videoHeight.toFloat()
                } else {
                    16f / 9f
                }
                val containerAspect = if (maxHeight > 0.dp) {
                    maxWidth.value / maxHeight.value
                } else {
                    1f
                }

                val videoModifier = if (videoWidth <= 0 || videoHeight <= 0) {
                    Modifier.fillMaxSize()
                } else if (isFillScreen) {
                    if (aspectRatio > containerAspect) {
                        Modifier.requiredSize(width = maxHeight * aspectRatio, height = maxHeight)
                    } else {
                        Modifier.requiredSize(width = maxWidth, height = maxWidth / aspectRatio)
                    }
                } else {
                    if (aspectRatio > containerAspect) {
                        Modifier.requiredSize(width = maxWidth, height = maxWidth / aspectRatio)
                    } else {
                        Modifier.requiredSize(width = maxHeight * aspectRatio, height = maxHeight)
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            isOpaque = false
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {
                                    activeSurfaceRef?.release()
                                    val newSurface = Surface(surfaceTexture)
                                    activeSurfaceRef = newSurface
                                    runCatching {
                                        mediaPlayer?.setSurface(newSurface)
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) = Unit

                                override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                    runCatching {
                                        mediaPlayer?.setSurface(null)
                                    }
                                    activeSurfaceRef?.release()
                                    activeSurfaceRef = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                            }
                            textureViewRef = this
                        }
                    },
                    update = { view ->
                        textureViewRef = view
                        val mp = mediaPlayer
                        if (mp != null && view.isAvailable) {
                            val currentSurface = activeSurfaceRef
                            if (currentSurface == null || !currentSurface.isValid) {
                                view.surfaceTexture?.let { st ->
                                    val newSurface = Surface(st)
                                    activeSurfaceRef = newSurface
                                    runCatching { mp.setSurface(newSurface) }
                                }
                            } else {
                                runCatching { mp.setSurface(currentSurface) }
                            }
                        }
                    },
                    modifier = videoModifier
                )
            }

            if (isPreparing && playbackError == null) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (playbackError != null) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = Color.Black.copy(alpha = 0.85f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .widthIn(max = 360.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = playbackError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Button(onClick = {
                            isPreparing = true
                            playbackError = null
                            retryCounter++
                        }) {
                            Text("Retry")
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showControls || playbackError != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.78f),
                                    Color.Black.copy(alpha = 0.4f),
                                    Color.Transparent
                                )
                            )
                        )
                        .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { releaseAndExit() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("media_player_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "SkyFiles Video Player",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }

                    IconButton(
                        onClick = { isFillScreen = !isFillScreen },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("media_fit_fill_btn")
                    ) {
                        Icon(
                            imageVector = if (isFillScreen) Icons.Rounded.FitScreen else Icons.Rounded.AspectRatio,
                            contentDescription = if (isFillScreen) "Fit to screen" else "Fill screen",
                            tint = Color.White
                        )
                    }

                    if (activity != null) {
                        IconButton(
                            onClick = { toggleOrientation() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("media_rotate_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenRotation,
                                contentDescription = if (isCurrentlyLandscape) "Portrait" else "Rotate landscape",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showControls && playbackError == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.88f)
                                )
                            )
                        )
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Slider(
                        value = currentPositionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = { pos ->
                            isScrubbing = true
                            currentPositionMs = pos.toInt()
                        },
                        onValueChangeFinished = {
                            seekTo(currentPositionMs)
                            isScrubbing = false
                        },
                        valueRange = 0f..(durationMs.toFloat().coerceAtLeast(1f)),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.32f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("media_seek_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMs(currentPositionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                        Text(
                            text = formatMs(durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { toggleLoop() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("media_loop_btn")
                        ) {
                            Icon(
                                imageVector = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = "Loop",
                                tint = if (isLooping) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f)
                            )
                        }

                        IconButton(
                            onClick = { skipBy(-10_000) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                tint = Color.White
                            )
                        }

                        FilledIconButton(
                            onClick = { togglePlayPause() },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("media_play_pause_btn")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        IconButton(
                            onClick = { skipBy(10_000) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = { restart() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("media_restart_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = "Restart",
                                tint = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }
    } else {
        LiquidGlassBackdrop {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "SkyFiles Audio Player",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { releaseAndExit() },
                                modifier = Modifier.testTag("media_player_back_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface)
                        )
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp)
                        .testTag("default_media_player_screen"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.size(180.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isPreparing) {
                                    CircularProgressIndicator()
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.MusicNote else Icons.Rounded.Pause,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(72.dp)
                                    )
                                }
                            }
                        }

                        if (playbackError != null) {
                            Text(
                                text = playbackError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Slider(
                                value = currentPositionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                                onValueChange = { pos ->
                                    isScrubbing = true
                                    currentPositionMs = pos.toInt()
                                },
                                onValueChangeFinished = {
                                    seekTo(currentPositionMs)
                                    isScrubbing = false
                                },
                                valueRange = 0f..(durationMs.toFloat().coerceAtLeast(1f)),
                                modifier = Modifier.testTag("media_seek_slider")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatMs(currentPositionMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatMs(durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { toggleLoop() },
                                modifier = Modifier.testTag("media_loop_btn")
                            ) {
                                Icon(
                                    imageVector = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    contentDescription = "Loop",
                                    tint = if (isLooping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(onClick = { skipBy(-10_000) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            FilledIconButton(
                                onClick = { togglePlayPause() },
                                modifier = Modifier
                                    .size(64.dp)
                                    .testTag("media_play_pause_btn")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            IconButton(onClick = { skipBy(10_000) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = { restart() },
                                modifier = Modifier.testTag("media_restart_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay,
                                    contentDescription = "Restart",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatMs(ms: Int): String {
    val totalSecs = (ms / 1000).coerceAtLeast(0)
    val hrs = totalSecs / 3600
    val mins = (totalSecs % 3600) / 60
    val secs = totalSecs % 60
    return if (hrs > 0) {
        String.format("%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format("%d:%02d", mins, secs)
    }
}
