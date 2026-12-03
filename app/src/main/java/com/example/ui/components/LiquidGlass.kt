package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.AppThemeMode
import com.example.ui.theme.LocalSkyFilesSettings

/**
 * Renders an Apple-inspired blurred ambient liquid glass mesh behind app screens
 * when Liquid Glass White or Liquid Glass Black is active, controlled live by settings.glassBlurDp.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    settings: AppSettings = LocalSkyFilesSettings.current,
    content: @Composable BoxScope.() -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val background = MaterialTheme.colorScheme.background
    val onSurface = MaterialTheme.colorScheme.onSurface

    CompositionLocalProvider(LocalContentColor provides onSurface) {
        Box(modifier = modifier.fillMaxSize().background(background)) {
        if (settings.isLiquidGlass) {
            val isBlackGlass = settings.themeMode == AppThemeMode.LIQUID_GLASS_BLACK
            val blurRadius = settings.glassBlurDp.coerceIn(0f, 32.dp.value).dp

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .let { base ->
                        if (blurRadius > 0.dp) {
                            base.blur(blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                        } else {
                            base
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                if (isBlackGlass) {
                    // Deep obsidian luminous glow with subtle jewel accents (no hot white glare washing out text)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.20f), primary.copy(alpha = 0.06f), Color.Transparent),
                            center = Offset(w * 0.85f, h * 0.14f),
                            radius = w * 0.65f
                        ),
                        radius = w * 0.65f,
                        center = Offset(w * 0.85f, h * 0.14f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = 0.18f), secondary.copy(alpha = 0.05f), Color.Transparent),
                            center = Offset(w * 0.12f, h * 0.48f),
                            radius = w * 0.60f
                        ),
                        radius = w * 0.60f,
                        center = Offset(w * 0.12f, h * 0.48f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(w * 0.72f, h * 0.86f),
                            radius = w * 0.55f
                        ),
                        radius = w * 0.55f,
                        center = Offset(w * 0.72f, h * 0.86f)
                    )
                } else {
                    // Luminous frosted porcelain / crystalline white liquid glass waves
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.34f), Color(0x66C7E8FF), Color.Transparent),
                            center = Offset(w * 0.82f, h * 0.10f),
                            radius = w * 0.75f
                        ),
                        radius = w * 0.75f,
                        center = Offset(w * 0.82f, h * 0.10f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = 0.24f), Color(0x55E2ECFF), Color.Transparent),
                            center = Offset(w * 0.10f, h * 0.52f),
                            radius = w * 0.68f
                        ),
                        radius = w * 0.68f,
                        center = Offset(w * 0.10f, h * 0.52f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x80FFFFFF), primary.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset(w * 0.78f, h * 0.85f),
                            radius = w * 0.62f
                        ),
                        radius = w * 0.62f,
                        center = Offset(w * 0.78f, h * 0.85f)
                    )
                }
            }
        }
        content()
    }
}
}

/**
 * Adds a crisp Apple-style specular glass rim border when a Liquid Glass theme is active.
 */
@Composable
fun Modifier.glassSpecularBorder(
    shape: Shape,
    settings: AppSettings = LocalSkyFilesSettings.current
): Modifier {
    if (!settings.isLiquidGlass) {
        return this.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    }
    val isBlackGlass = settings.themeMode == AppThemeMode.LIQUID_GLASS_BLACK
    val brush = if (isBlackGlass) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.20f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                Color.White.copy(alpha = 0.45f),
                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            )
        )
    }
    return this.border(1.1.dp, brush, shape)
}

@Composable
fun glassSurfaceColor(
    base: Color = MaterialTheme.colorScheme.surface,
    settings: AppSettings = LocalSkyFilesSettings.current
): Color {
    if (!settings.isLiquidGlass) return base
    val blurFactor = (settings.glassBlurDp / 32f).coerceIn(0f, 1f)
    return if (settings.themeMode == AppThemeMode.LIQUID_GLASS_BLACK) {
        // High opacity dark smoked obsidian glass with pristine contrast
        Color(0xFF0F1522).copy(alpha = 0.88f + blurFactor * 0.10f)
    } else {
        Color(0xFFFFFFFF).copy(alpha = 0.75f + blurFactor * 0.18f)
    }
}
