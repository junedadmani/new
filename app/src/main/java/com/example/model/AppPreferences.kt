package com.example.model

enum class AppThemeMode(val displayName: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    WARM_PAPER("Warm Paper"),
    DARK("Dark"),
    MIDNIGHT_SLATE("Midnight Slate"),
    AMOLED("AMOLED Black"),
    LIQUID_GLASS_WHITE("Liquid Glass White"),
    LIQUID_GLASS_BLACK("Liquid Glass Black")
}

enum class AppColorPalette(val displayName: String) {
    SKY_HORIZON("Sky Horizon"),
    EMERALD_CANOPY("Emerald Canopy"),
    SUNSET_CORAL("Sunset Coral"),
    COBALT_INDIGO("Cobalt Indigo"),
    AMETHYST_VIOLET("Amethyst Violet"),
    TEAL_GLACIER("Teal Glacier"),
    ROSE_QUARTZ("Rose Quartz"),
    CRIMSON_RUBY("Crimson Ruby"),
    GOLDEN_OCHRE("Golden Ochre"),
    MONOCHROME_GRAPHITE("Graphite Mono"),
    DYNAMIC("Material You")
}

enum class AppFontChoice(val displayName: String, val subtitle: String) {
    PLUS_JAKARTA_SANS("Plus Jakarta Sans", "Clean geometric modern"),
    SPACE_GROTESK("Space Grotesk", "Editorial technical edge"),
    INTER("Inter", "Crisp Swiss neutrality"),
    OUTFIT("Outfit", "Soft contemporary curves"),
    JETBRAINS_MONO("JetBrains Mono", "Precision developer mono")
}

enum class FolderIconStyle(val displayName: String) {
    SKY_GLASS("Sky Glass"),
    CLASSIC_FILLED("Classic"),
    MINIMAL_OUTLINE("Minimal"),
    TAB_ACCENT("Two-Tone"),
    ROUNDED_SQUIRCLE("Squircle"),
    NEON_CYBER("Cyber Glow"),
    MAC_AQUA("Aqua Layered"),
    PAPER_FOLIO("Paper Folio"),
    DUOTONE_SOFT("Soft Pastel"),
    PIXEL_RETRO("Crisp Pixel")
}

enum class AppIconColor(
    val displayName: String,
    val resourceKey: String,
    val aliasClassName: String,
    val startHex: Long,
    val centerHex: Long,
    val endHex: Long,
    val flapHex: Long
) {
    SKY_HORIZON("Sky Horizon", "sky_horizon", "com.example.LauncherSkyHorizon", 0xFF00B6FF, 0xFF0F82F5, 0xFF1D4AE0, 0xFF9CD8FF),
    EMERALD_AURORA("Emerald Mint", "emerald_aurora", "com.example.LauncherEmeraldAurora", 0xFF00E6A8, 0xFF05B881, 0xFF047857, 0xFFA7F8DF),
    ROYAL_VIOLET("Royal Violet", "royal_violet", "com.example.LauncherRoyalViolet", 0xFFA855F7, 0xFF7C3AED, 0xFF4C1D95, 0xFFDFBFFF),
    SUNSET_CORAL("Sunset Coral", "sunset_coral", "com.example.LauncherSunsetCoral", 0xFFFF8A4C, 0xFFF43F5E, 0xFFBE123C, 0xFFFFC4CF),
    AMBER_GOLD("Solar Amber", "amber_gold", "com.example.LauncherAmberGold", 0xFFFFD43B, 0xFFF59E0B, 0xFFD95300, 0xFFFFEBA6),
    CRIMSON_RUBY("Crimson Flare", "crimson_ruby", "com.example.LauncherCrimsonRuby", 0xFFFF5277, 0xFFE11D48, 0xFF881337, 0xFFFFB8C8),
    ARCTIC_TEAL("Ocean Teal", "arctic_teal", "com.example.LauncherArcticTeal", 0xFF22D3EE, 0xFF0891B2, 0xFF0E4D7B, 0xFFA5F3FC),
    MIDNIGHT_OBSIDIAN("Midnight Slate", "midnight_obsidian", "com.example.LauncherMidnightObsidian", 0xFF475569, 0xFF1E293B, 0xFF0B1120, 0xFFB8C7DC)
}

enum class FolderAnimationStyle(val displayName: String, val subtitle: String) {
    DECK_SWAP("Card Deck", "Layered 3D card push & pull"),
    CUBE_TURN("3D Cube Pivot", "Tactile 3D spatial perspective turn"),
    BOOK_FLIP("3D Page Tilt", "Vertical perspective fold & reveal"),
    WARP_ZOOM("Warp Dive", "Deep spatial zoom through folder"),
    PARALLAX_GLIDE("Parallax Glide", "Ultra-clean horizontal sweep"),
    ELASTIC_DROP("Air Drop", "Buoyant physics spring settle"),
    CROSS_DISSOLVE("Silk Dissolve", "Luminous breathing crossfade"),
    INSTANT("Instant", "Zero transition delay")
}

enum class FolderAnimationSpeed(val displayName: String, val subtitle: String, val durationScale: Float) {
    FAST("Fast", "0.6x • Ultra-snappy", 0.6f),
    NORMAL("Normal", "1.0x • Balanced", 1.0f),
    RELAXED("Smooth", "1.45x • Fluid glide", 1.45f),
    SLOW("Slow", "2.0x • Showcase", 2.0f)
}

enum class ScrollAnimationStyle(val displayName: String, val subtitle: String) {
    NONE("Off", "Standard scrolling without item motion"),
    SILK_FADE("Silk Glide", "Soft vertical glide & fade as items enter"),
    SPRING_POP("Spring Scale", "Playful bouncy card pop-in while scrolling"),
    CASCADE_SLIDE("Cascade Flow", "Alternating diagonal flow into alignment"),
    TILT_DECK("3D Card Tilt", "Perspective pitch & lift as items appear"),
    FAN_SWEEP("Lateral Sweep", "Clean horizontal sweep with smooth fade"),
    ZOOM_FOCUS("Depth Zoom", "Crisp depth zoom into sharp focus")
}

enum class ItemSizePreset(val displayName: String) {
    SMALL("Compact"),
    NORMAL("Medium"),
    LARGE("Large"),
    EXTRA_LARGE("Very Large")
}

enum class AppFontSize(val displayName: String, val scaleFactor: Float) {
    SMALL("Small", 0.88f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.14f),
    EXTRA_LARGE("Extra Large", 1.28f)
}

enum class SortBy(val displayName: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Date Modified"),
    TYPE("Type")
}

enum class ViewMode(val displayName: String) {
    LIST("List"),
    GRID("Grid")
}

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val colorPalette: AppColorPalette = AppColorPalette.SKY_HORIZON,
    val appIconColor: AppIconColor = AppIconColor.SKY_HORIZON,
    val fontChoice: AppFontChoice = AppFontChoice.PLUS_JAKARTA_SANS,
    val fontSize: AppFontSize = AppFontSize.MEDIUM,
    val folderIconStyle: FolderIconStyle = FolderIconStyle.SKY_GLASS,
    val glassBlurDp: Float = 18f,
    val folderAnimationStyle: FolderAnimationStyle = FolderAnimationStyle.DECK_SWAP,
    val folderAnimationSpeed: FolderAnimationSpeed = FolderAnimationSpeed.NORMAL,
    val scrollAnimationStyle: ScrollAnimationStyle = ScrollAnimationStyle.SILK_FADE,
    val defaultItemSize: ItemSizePreset = ItemSizePreset.NORMAL,
    val showHiddenFiles: Boolean = false,
    val showHiddenImages: Boolean = false,
    val showFileExtensions: Boolean = true,
    val showImageThumbnails: Boolean = true,
    val foldersFirst: Boolean = true,
    val confirmBeforeDelete: Boolean = true,
    val showStorageDetails: Boolean = true,
    val defaultViewMode: ViewMode = ViewMode.LIST,
    val defaultSortBy: SortBy = SortBy.NAME,
    val sortAscending: Boolean = true,
    val hasPromptedNotifications: Boolean = false,
    val defaultVideoAppPackage: String = "",
    val defaultPdfAppPackage: String = ""
) {
    val isLiquidGlass: Boolean
        get() = themeMode == AppThemeMode.LIQUID_GLASS_WHITE || themeMode == AppThemeMode.LIQUID_GLASS_BLACK
}
