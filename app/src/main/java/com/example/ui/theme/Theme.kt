package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.AppColorPalette
import com.example.model.AppSettings
import com.example.model.AppThemeMode

val LocalSkyFilesSettings = compositionLocalOf { AppSettings() }

private val SkyFilesShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun SkyFilesTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (settings.themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT, AppThemeMode.WARM_PAPER, AppThemeMode.LIQUID_GLASS_WHITE -> false
        AppThemeMode.DARK, AppThemeMode.MIDNIGHT_SLATE, AppThemeMode.AMOLED, AppThemeMode.LIQUID_GLASS_BLACK -> true
    }
    val useAmoled = settings.themeMode == AppThemeMode.AMOLED

    val context = LocalContext.current
    val colorScheme = when (settings.themeMode) {
        AppThemeMode.LIQUID_GLASS_WHITE -> buildLiquidGlassWhiteScheme(settings.colorPalette)
        AppThemeMode.LIQUID_GLASS_BLACK -> buildLiquidGlassBlackScheme(settings.colorPalette)
        AppThemeMode.WARM_PAPER -> buildWarmPaperScheme(settings.colorPalette)
        AppThemeMode.MIDNIGHT_SLATE -> buildMidnightSlateScheme(settings.colorPalette)
        else -> when {
            settings.colorPalette == AppColorPalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val base = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                if (useAmoled) {
                    base.copy(
                        background = Color.Black,
                        surface = Color(0xFF0E141F),
                        surfaceVariant = Color(0xFF172030),
                        surfaceContainerLowest = Color.Black,
                        surfaceContainerLow = Color(0xFF111722),
                        surfaceContainer = Color(0xFF0E141F),
                        surfaceContainerHigh = Color(0xFF172030),
                        surfaceContainerHighest = Color(0xFF243044),
                        onBackground = Color.White,
                        onSurface = Color.White,
                        onSurfaceVariant = Color(0xFFDCE6F2)
                    )
                } else {
                    base
                }
            }
            useDark -> buildDarkScheme(settings.colorPalette, useAmoled)
            else -> buildLightScheme(settings.colorPalette)
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalSkyFilesSettings provides settings) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = skyFilesTypography(settings.fontChoice, settings.fontSize),
            shapes = SkyFilesShapes
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onSurface,
                content = content
            )
        }
    }
}
