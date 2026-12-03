package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.example.model.AppColorPalette

// Signature Sky Horizon Palette
val SkyPrimaryLight = Color(0xFF0284C7)
val SkyOnPrimaryLight = Color(0xFFFFFFFF)
val SkyPrimaryContainerLight = Color(0xFFD6F0FF)
val SkyOnPrimaryContainerLight = Color(0xFF002F4B)
val SkySecondaryLight = Color(0xFF0F766E)
val SkyTertiaryLight = Color(0xFF0369A1)

val SkyPrimaryDark = Color(0xFF38BDF8)
val SkyOnPrimaryDark = Color(0xFF002438)
val SkyPrimaryContainerDark = Color(0xFF0C3B5E)
val SkyOnPrimaryContainerDark = Color(0xFFBAE6FD)
val SkySecondaryDark = Color(0xFF2DD4BF)
val SkyTertiaryDark = Color(0xFF7DD3FC)

// Emerald Canopy
val EmeraldPrimaryLight = Color(0xFF059669)
val EmeraldPrimaryContainerLight = Color(0xFFD1FAE5)
val EmeraldPrimaryDark = Color(0xFF34D399)
val EmeraldPrimaryContainerDark = Color(0xFF064E3B)

// Sunset Coral
val CoralPrimaryLight = Color(0xFFEA580C)
val CoralPrimaryContainerLight = Color(0xFFFFEDD5)
val CoralPrimaryDark = Color(0xFFFB923C)
val CoralPrimaryContainerDark = Color(0xFF5C2408)

// Cobalt Indigo
val CobaltPrimaryLight = Color(0xFF2563EB)
val CobaltPrimaryContainerLight = Color(0xFFDBEAFE)
val CobaltPrimaryDark = Color(0xFF60A5FA)
val CobaltPrimaryContainerDark = Color(0xFF172D5C)

// Rose Quartz
val RosePrimaryLight = Color(0xFFE11D48)
val RosePrimaryContainerLight = Color(0xFFFFE4E6)
val RosePrimaryDark = Color(0xFFFB7185)
val RosePrimaryContainerDark = Color(0xFF5B1224)

// Golden Ochre
val GoldPrimaryLight = Color(0xFFD97706)
val GoldPrimaryContainerLight = Color(0xFFFEF3C7)
val GoldPrimaryDark = Color(0xFFFBBF24)
val GoldPrimaryContainerDark = Color(0xFF543306)

// Amethyst Violet
val VioletPrimaryLight = Color(0xFF7C3AED)
val VioletPrimaryContainerLight = Color(0xFFEDE9FE)
val VioletPrimaryDark = Color(0xFFA78BFA)
val VioletPrimaryContainerDark = Color(0xFF3B1E78)

// Teal Glacier
val TealPrimaryLight = Color(0xFF0D9488)
val TealPrimaryContainerLight = Color(0xFFCCFBF1)
val TealPrimaryDark = Color(0xFF2DD4BF)
val TealPrimaryContainerDark = Color(0xFF11423E)

// Crimson Ruby
val CrimsonPrimaryLight = Color(0xFFDC2626)
val CrimsonPrimaryContainerLight = Color(0xFFFEE2E2)
val CrimsonPrimaryDark = Color(0xFFF87171)
val CrimsonPrimaryContainerDark = Color(0xFF5F1518)

// Graphite Mono
val GraphitePrimaryLight = Color(0xFF334155)
val GraphitePrimaryContainerLight = Color(0xFFE2E8F0)
val GraphitePrimaryDark = Color(0xFFCBD5E1)
val GraphitePrimaryContainerDark = Color(0xFF273244)

// Neutral Atmospheric Surfaces
private val LightBackground = Color(0xFFF4F7FB)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceVariant = Color(0xFFE9F0F8)
private val LightOutline = Color(0xFFCBD5E1)
private val LightOnSurface = Color(0xFF0F172A)
private val LightOnSurfaceVariant = Color(0xFF475569)

private val DarkBackground = Color(0xFF0B1220)
private val DarkSurface = Color(0xFF111B2E)
private val DarkSurfaceVariant = Color(0xFF1D2942)
private val DarkOutline = Color(0xFF334668)
private val DarkOnSurface = Color(0xFFF8FAFC)
private val DarkOnSurfaceVariant = Color(0xFFCBD5E1)

private val AmoledBackground = Color(0xFF000000)
private val AmoledSurface = Color(0xFF0E141F)
private val AmoledSurfaceVariant = Color(0xFF172030)
private val AmoledOutline = Color(0xFF384661)
private val AmoledOnSurface = Color(0xFFFFFFFF)
private val AmoledOnSurfaceVariant = Color(0xFFDCE6F2)

fun paletteSwatchColor(palette: AppColorPalette): Color = when (palette) {
    AppColorPalette.SKY_HORIZON -> SkyPrimaryLight
    AppColorPalette.EMERALD_CANOPY -> EmeraldPrimaryLight
    AppColorPalette.SUNSET_CORAL -> CoralPrimaryLight
    AppColorPalette.COBALT_INDIGO -> CobaltPrimaryLight
    AppColorPalette.AMETHYST_VIOLET -> VioletPrimaryLight
    AppColorPalette.TEAL_GLACIER -> TealPrimaryLight
    AppColorPalette.ROSE_QUARTZ -> RosePrimaryLight
    AppColorPalette.CRIMSON_RUBY -> CrimsonPrimaryLight
    AppColorPalette.GOLDEN_OCHRE -> GoldPrimaryLight
    AppColorPalette.MONOCHROME_GRAPHITE -> GraphitePrimaryLight
    AppColorPalette.DYNAMIC -> Color(0xFF0EA5E9)
}

fun buildLightScheme(palette: AppColorPalette): ColorScheme {
    val (primary, container, secondary, tertiary) = when (palette) {
        AppColorPalette.EMERALD_CANOPY -> Quad(EmeraldPrimaryLight, EmeraldPrimaryContainerLight, Color(0xFF0D9488), Color(0xFF047857))
        AppColorPalette.SUNSET_CORAL -> Quad(CoralPrimaryLight, CoralPrimaryContainerLight, Color(0xFFD97706), Color(0xFFDC2626))
        AppColorPalette.COBALT_INDIGO -> Quad(CobaltPrimaryLight, CobaltPrimaryContainerLight, Color(0xFF0284C7), Color(0xFF4F46E5))
        AppColorPalette.AMETHYST_VIOLET -> Quad(VioletPrimaryLight, VioletPrimaryContainerLight, Color(0xFF6366F1), Color(0xFFC026D3))
        AppColorPalette.TEAL_GLACIER -> Quad(TealPrimaryLight, TealPrimaryContainerLight, Color(0xFF0284C7), Color(0xFF059669))
        AppColorPalette.ROSE_QUARTZ -> Quad(RosePrimaryLight, RosePrimaryContainerLight, Color(0xFFDB2777), Color(0xFFF97316))
        AppColorPalette.CRIMSON_RUBY -> Quad(CrimsonPrimaryLight, CrimsonPrimaryContainerLight, Color(0xFFE11D48), Color(0xFFEA580C))
        AppColorPalette.GOLDEN_OCHRE -> Quad(GoldPrimaryLight, GoldPrimaryContainerLight, Color(0xFFB45309), Color(0xFF0F766E))
        AppColorPalette.MONOCHROME_GRAPHITE -> Quad(GraphitePrimaryLight, GraphitePrimaryContainerLight, Color(0xFF475569), Color(0xFF64748B))
        AppColorPalette.SKY_HORIZON, AppColorPalette.DYNAMIC -> Quad(SkyPrimaryLight, SkyPrimaryContainerLight, SkySecondaryLight, SkyTertiaryLight)
    }

    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = container,
        onPrimaryContainer = Color(0xFF0B1F33),
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = container.copy(alpha = 0.65f),
        onSecondaryContainer = LightOnSurface,
        tertiary = tertiary,
        onTertiary = Color.White,
        background = LightBackground,
        onBackground = LightOnSurface,
        surface = LightSurface,
        onSurface = LightOnSurface,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF8FAFC),
        surfaceContainer = Color(0xFFF1F5F9),
        surfaceContainerHigh = Color(0xFFE7EEF6),
        surfaceContainerHighest = Color(0xFFDCE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0)
    )
}

fun buildDarkScheme(palette: AppColorPalette, amoled: Boolean): ColorScheme {
    val (primary, container, secondary, tertiary, onContainer) = when (palette) {
        AppColorPalette.EMERALD_CANOPY -> Quint(EmeraldPrimaryDark, EmeraldPrimaryContainerDark, Color(0xFF2DD4BF), Color(0xFF6EE7B7), Color(0xFFD1FAE5))
        AppColorPalette.SUNSET_CORAL -> Quint(CoralPrimaryDark, CoralPrimaryContainerDark, Color(0xFFFBBF24), Color(0xFFFCA5A5), Color(0xFFFFEDD5))
        AppColorPalette.COBALT_INDIGO -> Quint(CobaltPrimaryDark, CobaltPrimaryContainerDark, Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFFDBEAFE))
        AppColorPalette.AMETHYST_VIOLET -> Quint(VioletPrimaryDark, VioletPrimaryContainerDark, Color(0xFF818CF8), Color(0xFFE879F9), Color(0xFFEDE9FE))
        AppColorPalette.TEAL_GLACIER -> Quint(TealPrimaryDark, TealPrimaryContainerDark, Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFCCFBF1))
        AppColorPalette.ROSE_QUARTZ -> Quint(RosePrimaryDark, RosePrimaryContainerDark, Color(0xFFF472B6), Color(0xFFFB923C), Color(0xFFFFE4E6))
        AppColorPalette.CRIMSON_RUBY -> Quint(CrimsonPrimaryDark, CrimsonPrimaryContainerDark, Color(0xFFFB7185), Color(0xFFFB923C), Color(0xFFFEE2E2))
        AppColorPalette.GOLDEN_OCHRE -> Quint(GoldPrimaryDark, GoldPrimaryContainerDark, Color(0xFFFDE047), Color(0xFF34D399), Color(0xFFFEF3C7))
        AppColorPalette.MONOCHROME_GRAPHITE -> Quint(GraphitePrimaryDark, GraphitePrimaryContainerDark, Color(0xFFCBD5E1), Color(0xFF94A3B8), Color(0xFFF1F5F9))
        AppColorPalette.SKY_HORIZON, AppColorPalette.DYNAMIC -> Quint(SkyPrimaryDark, SkyPrimaryContainerDark, SkySecondaryDark, SkyTertiaryDark, Color(0xFFBAE6FD))
    }

    val bg = if (amoled) AmoledBackground else DarkBackground
    val surf = if (amoled) AmoledSurface else DarkSurface
    val surfVar = if (amoled) AmoledSurfaceVariant else DarkSurfaceVariant
    val out = if (amoled) AmoledOutline else DarkOutline
    val onSurf = if (amoled) AmoledOnSurface else DarkOnSurface
    val onSurfVar = if (amoled) AmoledOnSurfaceVariant else DarkOnSurfaceVariant

    return darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF04101A),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = secondary,
        onSecondary = Color(0xFF041412),
        secondaryContainer = container.copy(alpha = 0.75f),
        onSecondaryContainer = Color(0xFFFFFFFF),
        tertiary = tertiary,
        onTertiary = Color(0xFF04121F),
        background = bg,
        onBackground = onSurf,
        surface = surf,
        onSurface = onSurf,
        surfaceVariant = surfVar,
        onSurfaceVariant = onSurfVar,
        surfaceContainerLowest = bg,
        surfaceContainerLow = if (amoled) Color(0xFF111722) else Color(0xFF0E1728),
        surfaceContainer = surf,
        surfaceContainerHigh = surfVar,
        surfaceContainerHighest = if (amoled) Color(0xFF243044) else Color(0xFF253755),
        outline = out,
        outlineVariant = if (amoled) Color(0xFF28344A) else out.copy(alpha = 0.6f)
    )
}

fun buildLiquidGlassWhiteScheme(palette: AppColorPalette): ColorScheme {
    val base = buildLightScheme(palette)
    return base.copy(
        background = Color(0xFFEAF1F8),
        surface = Color(0xCCFFFFFF),
        surfaceVariant = Color(0x99EEF4FB),
        surfaceContainerLowest = Color(0xB8FFFFFF),
        surfaceContainerLow = Color(0xA6FFFFFF),
        surfaceContainer = Color(0xBFFFFFFF),
        surfaceContainerHigh = Color(0xD6FFFFFF),
        surfaceContainerHighest = Color(0xE8F4F8FD),
        onBackground = Color(0xFF0B1320),
        onSurface = Color(0xFF0B1320),
        onSurfaceVariant = Color(0xFF3E4C63),
        outline = Color(0x99FFFFFF),
        outlineVariant = Color(0xA6FFFFFF)
    )
}

fun buildLiquidGlassBlackScheme(palette: AppColorPalette): ColorScheme {
    val base = buildDarkScheme(palette, amoled = true)
    return base.copy(
        background = Color(0xFF05070B),
        surface = Color(0xF2101622),
        surfaceVariant = Color(0xF2182030),
        surfaceContainerLowest = Color(0xFF080C14),
        surfaceContainerLow = Color(0xFF0F1520),
        surfaceContainer = Color(0xFF151C2A),
        surfaceContainerHigh = Color(0xFF1D2638),
        surfaceContainerHighest = Color(0xFF263248),
        onBackground = Color(0xFFFFFFFF),
        onSurface = Color(0xFFFFFFFF),
        onSurfaceVariant = Color(0xFFD6E2F0),
        onPrimaryContainer = Color(0xFFFFFFFF),
        onSecondaryContainer = Color(0xFFFFFFFF),
        outline = Color(0x4D8EA2C6),
        outlineVariant = Color(0x33687D9F)
    )
}

fun buildWarmPaperScheme(palette: AppColorPalette): ColorScheme {
    val base = buildLightScheme(palette)
    return base.copy(
        background = Color(0xFFF9F5ED),
        onBackground = Color(0xFF221E1A),
        surface = Color(0xFFFFFCF6),
        onSurface = Color(0xFF221E1A),
        surfaceVariant = Color(0xFFEDE5D8),
        onSurfaceVariant = Color(0xFF5F564B),
        surfaceContainerLowest = Color(0xFFFFFEFA),
        surfaceContainerLow = Color(0xFFFBF7EE),
        surfaceContainer = Color(0xFFF4EEE2),
        surfaceContainerHigh = Color(0xFFECE4D5),
        surfaceContainerHighest = Color(0xFFE3D9C8),
        outline = Color(0xFFD5CBB8),
        outlineVariant = Color(0xFFE5DDD0)
    )
}

fun buildMidnightSlateScheme(palette: AppColorPalette): ColorScheme {
    val base = buildDarkScheme(palette, amoled = false)
    return base.copy(
        background = Color(0xFF0E131B),
        onBackground = Color(0xFFFFFFFF),
        surface = Color(0xFF151C27),
        onSurface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFF202A38),
        onSurfaceVariant = Color(0xFFCBD5E1),
        surfaceContainerLowest = Color(0xFF0B0F16),
        surfaceContainerLow = Color(0xFF121822),
        surfaceContainer = Color(0xFF18202D),
        surfaceContainerHigh = Color(0xFF202A3B),
        surfaceContainerHighest = Color(0xFF283448),
        outline = Color(0xFF3B485C),
        outlineVariant = Color(0xFF2A3648)
    )
}

private data class Quad(val p: Color, val pc: Color, val s: Color, val t: Color)
private data class Quint(val p: Color, val pc: Color, val s: Color, val t: Color, val onPc: Color)
