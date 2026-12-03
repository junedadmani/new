package com.example.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import com.example.model.ScrollAnimationStyle
import kotlin.math.roundToInt

private val ScrollFluidOutEasing = CubicBezierEasing(0.18f, 1.0f, 0.32f, 1.0f)

@Stable
internal class ScrollDirectionHolder {
    var scrollingDown: Boolean = true
    private var prevIndex: Int = 0
    private var prevOffset: Int = 0

    fun update(index: Int, offset: Int) {
        if (index != prevIndex) {
            scrollingDown = index > prevIndex
        } else if (offset != prevOffset) {
            scrollingDown = offset > prevOffset
        }
        prevIndex = index
        prevOffset = offset
    }
}

@Composable
internal fun rememberScrollDirectionHolder(listState: LazyListState): ScrollDirectionHolder {
    val holder = remember(listState) {
        ScrollDirectionHolder().apply {
            update(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            holder.update(index, offset)
        }
    }
    return holder
}

@Composable
internal fun rememberScrollDirectionHolder(gridState: LazyGridState): ScrollDirectionHolder {
    val holder = remember(gridState) {
        ScrollDirectionHolder().apply {
            update(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(gridState) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            holder.update(index, offset)
        }
    }
    return holder
}

private fun lerpScroll(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun computeScrollItemTransform(
    style: ScrollAnimationStyle,
    progress: Float,
    index: Int,
    scrollingDown: Boolean,
    density: Float
): LayerTransformValues {
    if (style == ScrollAnimationStyle.NONE) return LayerTransformValues()

    val p = progress
    val inv = 1f - p
    val dir = if (scrollingDown) 1f else -1f

    return when (style) {
        ScrollAnimationStyle.NONE -> LayerTransformValues()

        ScrollAnimationStyle.SILK_FADE -> {
            val scale = lerpScroll(0.965f, 1f, p)
            val alpha = (0.18f + 0.82f * p).coerceIn(0f, 1f)
            LayerTransformValues(
                translationY = dir * 24f * density * inv,
                scaleX = scale,
                scaleY = scale,
                alpha = alpha
            )
        }

        ScrollAnimationStyle.SPRING_POP -> {
            val scale = lerpScroll(0.84f, 1f, p).coerceAtLeast(0.75f)
            val alpha = (p / 0.55f).coerceIn(0.15f, 1f)
            LayerTransformValues(
                translationY = dir * 16f * density * inv,
                scaleX = scale,
                scaleY = scale,
                alpha = alpha
            )
        }

        ScrollAnimationStyle.CASCADE_SLIDE -> {
            val sideSign = if (index % 2 == 0) -1f else 1f
            val scale = lerpScroll(0.95f, 1f, p)
            val alpha = (0.12f + 0.88f * p).coerceIn(0f, 1f)
            LayerTransformValues(
                translationX = sideSign * 22f * density * inv,
                translationY = dir * 20f * density * inv,
                scaleX = scale,
                scaleY = scale,
                alpha = alpha
            )
        }

        ScrollAnimationStyle.TILT_DECK -> {
            val scale = lerpScroll(0.91f, 1f, p)
            val alpha = (0.20f + 0.80f * p).coerceIn(0f, 1f)
            LayerTransformValues(
                translationY = dir * 26f * density * inv,
                scaleX = scale,
                scaleY = scale,
                rotationX = dir * 18f * inv,
                alpha = alpha,
                originX = 0.5f,
                originY = if (scrollingDown) 0.85f else 0.15f
            )
        }

        ScrollAnimationStyle.FAN_SWEEP -> {
            val scale = lerpScroll(0.96f, 1f, p)
            val alpha = (0.15f + 0.85f * p).coerceIn(0f, 1f)
            LayerTransformValues(
                translationX = 32f * density * inv,
                translationY = dir * 8f * density * inv,
                scaleX = scale,
                scaleY = scale,
                rotationY = -6f * inv,
                alpha = alpha,
                originX = 0.15f,
                originY = 0.5f
            )
        }

        ScrollAnimationStyle.ZOOM_FOCUS -> {
            val scale = lerpScroll(0.88f, 1f, p)
            val alpha = (0.10f + 0.90f * p).coerceIn(0f, 1f)
            LayerTransformValues(
                translationY = dir * 10f * density * inv,
                scaleX = scale,
                scaleY = scale,
                alpha = alpha
            )
        }
    }
}

internal fun Modifier.animateScrollItem(
    style: ScrollAnimationStyle,
    itemKey: Any,
    index: Int,
    directionHolder: ScrollDirectionHolder?,
    speedScale: Float = 1f,
    replayTrigger: Int = 0
): Modifier {
    if (style == ScrollAnimationStyle.NONE) return this
    return composed {
        val density = LocalDensity.current.density
        val animatable = remember(itemKey, style, replayTrigger) { Animatable(0f) }
        val capturedDown = remember(itemKey, style, replayTrigger) {
            directionHolder?.scrollingDown ?: true
        }

        LaunchedEffect(itemKey, style, speedScale, replayTrigger) {
            animatable.snapTo(0f)
            val clampedScale = speedScale.coerceIn(0.6f, 1.8f)
            if (style == ScrollAnimationStyle.SPRING_POP) {
                animatable.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = (460f / clampedScale).coerceIn(220f, 750f)
                    )
                )
            } else {
                val baseMs = when (style) {
                    ScrollAnimationStyle.SILK_FADE -> 220
                    ScrollAnimationStyle.CASCADE_SLIDE -> 250
                    ScrollAnimationStyle.TILT_DECK -> 270
                    ScrollAnimationStyle.FAN_SWEEP -> 250
                    ScrollAnimationStyle.ZOOM_FOCUS -> 230
                    else -> 220
                }
                val durationMs = (baseMs * clampedScale).roundToInt().coerceIn(130, 520)
                animatable.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = ScrollFluidOutEasing)
                )
            }
        }

        this.graphicsLayer {
            val t = computeScrollItemTransform(
                style = style,
                progress = animatable.value,
                index = index,
                scrollingDown = capturedDown,
                density = density
            )
            translationX = t.translationX
            translationY = t.translationY
            scaleX = t.scaleX
            scaleY = t.scaleY
            rotationX = t.rotationX
            rotationY = t.rotationY
            alpha = t.alpha
            transformOrigin = TransformOrigin(t.originX, t.originY)
            if (t.rotationX != 0f || t.rotationY != 0f) {
                cameraDistance = 14f * density
            }
        }
    }
}
