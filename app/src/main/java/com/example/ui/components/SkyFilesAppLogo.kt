package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.AppIconColor

/**
 * Vector-precision HD SkyFiles app logo that dynamically renders any [AppIconColor] gradient
 * with crisp Bezier geometry matching the adaptive launcher icon.
 */
@Composable
fun SkyFilesAppLogo(
    iconColor: AppIconColor = AppIconColor.SKY_HORIZON,
    size: Dp = 54.dp,
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .size(size)
            .clip(shape)
    ) {
        val w = this.size.width
        val h = this.size.height

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(iconColor.startHex),
                    Color(iconColor.centerHex),
                    Color(iconColor.endHex)
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )

        // Map adaptive icon 108x108 viewport's central 72x72 circle [18..90] onto this canvas
        val scale = minOf(w, h) / 72f
        val cx = w * 0.5f
        val cy = h * 0.5f
        fun px(vx: Float): Float = (vx - 54f) * scale + cx
        fun py(vy: Float): Float = (vy - 54f) * scale + cy

        // Back white folder
        val backFolder = Path().apply {
            moveTo(px(41.8f), py(33.6f))
            cubicTo(px(41.8f), py(31.6f), px(43.2f), py(30.4f), px(45.2f), py(30.4f))
            lineTo(px(48.6f), py(30.4f))
            cubicTo(px(50.2f), py(30.4f), px(51.4f), py(31.2f), px(52.4f), py(32.8f))
            lineTo(px(53.6f), py(34.6f))
            cubicTo(px(54.3f), py(35.7f), px(55.3f), py(36.2f), px(56.6f), py(36.2f))
            lineTo(px(63.8f), py(36.2f))
            cubicTo(px(65.8f), py(36.2f), px(67.2f), py(37.6f), px(67.2f), py(39.6f))
            lineTo(px(67.2f), py(50.8f))
            cubicTo(px(64.4f), py(58.0f), px(59.8f), py(62.3f), px(54.0f), py(62.3f))
            cubicTo(px(47.6f), py(62.3f), px(42.8f), py(57.5f), px(41.8f), py(49.8f))
            close()
        }
        drawPath(path = backFolder, color = Color.White)

        // Front opaque tinted tilted flap
        val frontFlap = Path().apply {
            moveTo(px(44.6f), py(57.0f))
            lineTo(px(49.7f), py(43.8f))
            cubicTo(px(50.4f), py(42.0f), px(51.7f), py(41.2f), px(53.6f), py(41.2f))
            lineTo(px(71.6f), py(41.2f))
            cubicTo(px(73.5f), py(41.2f), px(74.4f), py(42.5f), px(73.7f), py(44.3f))
            lineTo(px(67.4f), py(55.8f))
            cubicTo(px(64.5f), py(60.1f), px(59.8f), py(62.4f), px(54.2f), py(62.4f))
            cubicTo(px(49.8f), py(62.4f), px(46.6f), py(60.3f), px(44.6f), py(57.0f))
            close()
        }
        drawPath(path = frontFlap, color = Color(iconColor.flapHex))

        // Cloud cradle base
        val cloud = Path().apply {
            moveTo(px(35.5f), py(76.0f))
            lineTo(px(72.5f), py(76.0f))
            cubicTo(px(79.6f), py(76.0f), px(83.6f), py(71.0f), px(83.6f), py(64.4f))
            cubicTo(px(83.6f), py(58.0f), px(78.8f), py(53.4f), px(72.6f), py(53.4f))
            cubicTo(px(71.7f), py(53.4f), px(70.9f), py(53.5f), px(70.1f), py(53.8f))
            cubicTo(px(66.8f), py(61.0f), px(60.8f), py(65.3f), px(54.1f), py(65.3f))
            cubicTo(px(47.0f), py(65.3f), px(41.2f), py(60.7f), px(38.4f), py(52.2f))
            cubicTo(px(36.9f), py(51.5f), px(35.3f), py(51.2f), px(33.6f), py(51.2f))
            cubicTo(px(27.4f), py(51.2f), px(24.4f), py(56.4f), px(24.4f), py(63.6f))
            cubicTo(px(24.4f), py(70.8f), px(28.8f), py(76.0f), px(35.5f), py(76.0f))
            close()
        }
        drawPath(path = cloud, color = Color.White)
    }
}
