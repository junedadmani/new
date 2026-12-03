package com.example.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import com.example.model.FolderAnimationSpeed
import com.example.model.FolderAnimationStyle
import kotlin.math.roundToInt

private val FluidOutEasing = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)

internal data class LayerTransformValues(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val alpha: Float = 1f,
    val originX: Float = 0.5f,
    val originY: Float = 0.5f,
    val zIndex: Float = 0f
)

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun computeFolderLayerTransform(
    style: FolderAnimationStyle,
    forward: Boolean,
    isIncoming: Boolean,
    progress: Float,
    widthPx: Float,
    heightPx: Float
): LayerTransformValues {
    val p = progress
    val inv = 1f - p
    val dir = if (forward) 1f else -1f

    return when (style) {
        FolderAnimationStyle.DECK_SWAP -> {
            if (isIncoming) {
                val alpha = (p / 0.65f).coerceIn(0f, 1f)
                if (forward) {
                    val scale = lerp(0.94f, 1f, p)
                    LayerTransformValues(
                        translationX = widthPx * 0.50f * inv,
                        scaleX = scale,
                        scaleY = scale,
                        alpha = alpha,
                        zIndex = 1f
                    )
                } else {
                    val scale = lerp(0.90f, 1f, p)
                    LayerTransformValues(
                        translationX = -widthPx * 0.16f * inv,
                        scaleX = scale,
                        scaleY = scale,
                        alpha = alpha,
                        zIndex = 0f
                    )
                }
            } else {
                val alpha = (1f - (p / 0.78f)).coerceIn(0f, 1f)
                if (forward) {
                    val scale = lerp(1f, 0.90f, p)
                    LayerTransformValues(
                        translationX = -widthPx * 0.16f * p,
                        scaleX = scale,
                        scaleY = scale,
                        alpha = alpha,
                        zIndex = 0f
                    )
                } else {
                    val scale = lerp(1f, 0.94f, p)
                    LayerTransformValues(
                        translationX = widthPx * 0.50f * p,
                        scaleX = scale,
                        scaleY = scale,
                        alpha = alpha,
                        zIndex = 1f
                    )
                }
            }
        }

        FolderAnimationStyle.CUBE_TURN -> {
            if (isIncoming) {
                val scale = lerp(0.92f, 1f, p)
                val alpha = ((p - 0.10f) / 0.55f).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationX = dir * widthPx * 0.24f * inv,
                    scaleX = scale,
                    scaleY = scale,
                    rotationY = dir * 38f * inv,
                    alpha = alpha,
                    originX = if (forward) 0.75f else 0.25f,
                    zIndex = if (forward) 1f else 0f
                )
            } else {
                val scale = lerp(1f, 0.92f, p)
                val alpha = (1f - (p / 0.55f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationX = -dir * widthPx * 0.22f * p,
                    scaleX = scale,
                    scaleY = scale,
                    rotationY = -dir * 38f * p,
                    alpha = alpha,
                    originX = if (forward) 0.25f else 0.75f,
                    zIndex = if (forward) 0f else 1f
                )
            }
        }

        FolderAnimationStyle.BOOK_FLIP -> {
            if (isIncoming) {
                val scale = lerp(0.93f, 1f, p)
                val alpha = ((p - 0.10f) / 0.55f).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationY = dir * heightPx * 0.20f * inv,
                    scaleX = scale,
                    scaleY = scale,
                    rotationX = -dir * 22f * inv,
                    alpha = alpha,
                    originY = if (forward) 0.70f else 0.30f,
                    zIndex = if (forward) 1f else 0f
                )
            } else {
                val scale = lerp(1f, 0.93f, p)
                val alpha = (1f - (p / 0.55f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationY = -dir * heightPx * 0.14f * p,
                    scaleX = scale,
                    scaleY = scale,
                    rotationX = dir * 24f * p,
                    alpha = alpha,
                    originY = if (forward) 0.30f else 0.70f,
                    zIndex = if (forward) 0f else 1f
                )
            }
        }

        FolderAnimationStyle.WARP_ZOOM -> {
            if (isIncoming) {
                val startScale = if (forward) 0.80f else 1.18f
                val scale = lerp(startScale, 1f, p)
                val alpha = ((p - 0.12f) / 0.55f).coerceIn(0f, 1f)
                LayerTransformValues(
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = if (forward) 1f else 0f
                )
            } else {
                val endScale = if (forward) 1.18f else 0.80f
                val scale = lerp(1f, endScale, p)
                val alpha = (1f - (p / 0.52f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = if (forward) 0f else 1f
                )
            }
        }

        FolderAnimationStyle.PARALLAX_GLIDE -> {
            if (isIncoming) {
                val alpha = ((p - 0.14f) / 0.55f).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationX = dir * widthPx * 0.28f * inv,
                    alpha = alpha,
                    zIndex = if (forward) 1f else 0f
                )
            } else {
                val alpha = (1f - (p / 0.48f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationX = -dir * widthPx * 0.28f * p,
                    alpha = alpha,
                    zIndex = if (forward) 0f else 1f
                )
            }
        }

        FolderAnimationStyle.ELASTIC_DROP -> {
            if (isIncoming) {
                val startScale = if (forward) 0.88f else 1.07f
                val scale = lerp(startScale, 1f, p)
                val startY = if (forward) heightPx * 0.10f else -heightPx * 0.06f
                val alpha = (p / 0.48f).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationY = startY * inv,
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = if (forward) 1f else 0f
                )
            } else {
                val endScale = if (forward) 0.94f else 0.90f
                val scale = lerp(1f, endScale, p)
                val endY = if (forward) -heightPx * 0.05f else heightPx * 0.10f
                val alpha = (1f - (p / 0.48f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    translationY = endY * p,
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = if (forward) 0f else 1f
                )
            }
        }

        FolderAnimationStyle.CROSS_DISSOLVE -> {
            if (isIncoming) {
                val scale = lerp(0.985f, 1f, p)
                val alpha = ((p - 0.14f) / 0.70f).coerceIn(0f, 1f)
                LayerTransformValues(
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = 1f
                )
            } else {
                val scale = lerp(1f, 0.985f, p)
                val alpha = (1f - (p / 0.50f)).coerceIn(0f, 1f)
                LayerTransformValues(
                    scaleX = scale,
                    scaleY = scale,
                    alpha = alpha,
                    zIndex = 0f
                )
            }
        }

        FolderAnimationStyle.INSTANT -> LayerTransformValues(
            alpha = if (isIncoming) 1f else 0f,
            zIndex = if (isIncoming) 1f else 0f
        )
    }
}

private fun folderAnimationSpec(
    style: FolderAnimationStyle,
    speed: FolderAnimationSpeed
): AnimationSpec<Float> {
    val scale = speed.durationScale.coerceIn(0.4f, 2.5f)
    return if (style == FolderAnimationStyle.ELASTIC_DROP) {
        val stiffness = when (speed) {
            FolderAnimationSpeed.FAST -> 760f
            FolderAnimationSpeed.NORMAL -> 480f
            FolderAnimationSpeed.RELAXED -> 290f
            FolderAnimationSpeed.SLOW -> 170f
        }
        spring(dampingRatio = 0.72f, stiffness = stiffness)
    } else {
        val baseMs = when (style) {
            FolderAnimationStyle.DECK_SWAP -> 255
            FolderAnimationStyle.CUBE_TURN -> 285
            FolderAnimationStyle.BOOK_FLIP -> 275
            FolderAnimationStyle.WARP_ZOOM -> 255
            FolderAnimationStyle.PARALLAX_GLIDE -> 235
            FolderAnimationStyle.CROSS_DISSOLVE -> 230
            FolderAnimationStyle.ELASTIC_DROP -> 260
            FolderAnimationStyle.INSTANT -> 0
        }
        val durationMs = (baseMs * scale).roundToInt().coerceAtLeast(16)
        tween(durationMillis = durationMs, easing = FluidOutEasing)
    }
}

private fun GraphicsLayerScope.applyLayerTransform(
    t: LayerTransformValues
) {
    translationX = t.translationX
    translationY = t.translationY
    scaleX = t.scaleX
    scaleY = t.scaleY
    rotationX = t.rotationX
    rotationY = t.rotationY
    alpha = t.alpha
    transformOrigin = TransformOrigin(t.originX, t.originY)
    cameraDistance = 14f * density
}

@Composable
fun <T> FolderTransitionHost(
    targetState: T,
    contentKey: (T) -> Any,
    forward: Boolean,
    style: FolderAnimationStyle,
    speed: FolderAnimationSpeed,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val targetKey = contentKey(targetState)

    var currentState by remember { mutableStateOf(targetState) }
    var currentKey by remember { mutableStateOf(targetKey) }
    var outgoingState by remember { mutableStateOf<T?>(null) }
    var outgoingKey by remember { mutableStateOf<Any?>(null) }
    var activeForward by remember { mutableStateOf(forward) }
    var activeStyle by remember { mutableStateOf(style) }
    var isReadyToAnimate by remember { mutableStateOf(true) }
    val progress = remember { Animatable(1f) }

    if (targetKey != currentKey) {
        if (style == FolderAnimationStyle.INSTANT) {
            outgoingState = null
            outgoingKey = null
            currentState = targetState
            currentKey = targetKey
            activeForward = forward
            activeStyle = style
            isReadyToAnimate = true
        } else {
            outgoingState = currentState
            outgoingKey = currentKey
            currentState = targetState
            currentKey = targetKey
            activeForward = forward
            activeStyle = style
            isReadyToAnimate = false
        }
    } else {
        currentState = targetState
    }

    LaunchedEffect(currentKey) {
        if (outgoingKey != null && activeStyle != FolderAnimationStyle.INSTANT) {
            progress.snapTo(0f)
            isReadyToAnimate = true
            // Allow incoming folder content one full measure & layout frame while alpha == 0f
            withFrameNanos { }
            progress.animateTo(
                targetValue = 1f,
                animationSpec = folderAnimationSpec(activeStyle, speed)
            )
            outgoingState = null
            outgoingKey = null
        } else {
            progress.snapTo(1f)
            isReadyToAnimate = true
            outgoingState = null
            outgoingKey = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val prev = outgoingState
        val prevKey = outgoingKey
        if (prev != null && prevKey != null) {
            key(prevKey) {
                val outZ = if (activeForward) 0f else 1f
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(outZ)
                        .graphicsLayer {
                            val p = if (isReadyToAnimate) progress.value else 0f
                            val t = computeFolderLayerTransform(
                                style = activeStyle,
                                forward = activeForward,
                                isIncoming = false,
                                progress = p,
                                widthPx = size.width,
                                heightPx = size.height
                            )
                            applyLayerTransform(t)
                        }
                ) {
                    content(prev)
                }
            }
        }

        key(currentKey) {
            val inZ = if (prevKey == null) 0f else if (activeForward) 1f else 0f
            val isAnimating = prevKey != null
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(inZ)
                    .graphicsLayer {
                        if (isAnimating) {
                            val p = if (isReadyToAnimate) progress.value else 0f
                            val t = computeFolderLayerTransform(
                                style = activeStyle,
                                forward = activeForward,
                                isIncoming = true,
                                progress = p,
                                widthPx = size.width,
                                heightPx = size.height
                            )
                            applyLayerTransform(t)
                        }
                    }
            ) {
                content(currentState)
            }
        }
    }
}
