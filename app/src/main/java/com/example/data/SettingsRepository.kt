package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppColorPalette
import com.example.model.AppFontChoice
import com.example.model.AppFontSize
import com.example.model.AppIconColor
import com.example.model.AppSettings
import com.example.model.AppThemeMode
import com.example.model.FolderAnimationSpeed
import com.example.model.FolderAnimationStyle
import com.example.model.FolderIconStyle
import com.example.model.ItemSizePreset
import com.example.model.ScrollAnimationStyle
import com.example.model.SortBy
import com.example.model.ViewMode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.skyFilesDataStore: DataStore<Preferences> by preferencesDataStore(name = "skyfiles_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val COLOR_PALETTE = stringPreferencesKey("color_palette")
        val APP_ICON_COLOR = stringPreferencesKey("app_icon_color")
        val FONT_CHOICE = stringPreferencesKey("font_choice")
        val FONT_SIZE = stringPreferencesKey("font_size")
        val FOLDER_ICON_STYLE = stringPreferencesKey("folder_icon_style")
        val GLASS_BLUR_DP = floatPreferencesKey("glass_blur_dp")
        val FOLDER_ANIMATION_STYLE = stringPreferencesKey("folder_animation_style")
        val FOLDER_ANIMATION_SPEED = stringPreferencesKey("folder_animation_speed")
        val SCROLL_ANIMATION_STYLE = stringPreferencesKey("scroll_animation_style")
        val DEFAULT_ITEM_SIZE = stringPreferencesKey("default_item_size")
        val SHOW_HIDDEN_FILES = booleanPreferencesKey("show_hidden_files")
        val SHOW_HIDDEN_IMAGES = booleanPreferencesKey("show_hidden_images")
        val SHOW_FILE_EXTENSIONS = booleanPreferencesKey("show_file_extensions")
        val SHOW_IMAGE_THUMBNAILS = booleanPreferencesKey("show_image_thumbnails")
        val FOLDERS_FIRST = booleanPreferencesKey("folders_first")
        val CONFIRM_BEFORE_DELETE = booleanPreferencesKey("confirm_before_delete")
        val SHOW_STORAGE_DETAILS = booleanPreferencesKey("show_storage_details")
        val DEFAULT_VIEW_MODE = stringPreferencesKey("default_view_mode")
        val DEFAULT_SORT_BY = stringPreferencesKey("default_sort_by")
        val SORT_ASCENDING = booleanPreferencesKey("sort_ascending")
        val HAS_PROMPTED_NOTIFICATIONS = booleanPreferencesKey("has_prompted_notifications")
        val DEFAULT_VIDEO_APP_PACKAGE = stringPreferencesKey("default_video_app_package")
        val DEFAULT_PDF_APP_PACKAGE = stringPreferencesKey("default_pdf_app_package")
    }

    val settingsFlow: Flow<AppSettings> = context.skyFilesDataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.SYSTEM,
            colorPalette = prefs[Keys.COLOR_PALETTE]?.let { runCatching { AppColorPalette.valueOf(it) }.getOrNull() }
                ?: AppColorPalette.SKY_HORIZON,
            appIconColor = prefs[Keys.APP_ICON_COLOR]?.let { runCatching { AppIconColor.valueOf(it) }.getOrNull() }
                ?: AppIconColor.SKY_HORIZON,
            fontChoice = prefs[Keys.FONT_CHOICE]?.let { runCatching { AppFontChoice.valueOf(it) }.getOrNull() }
                ?: AppFontChoice.PLUS_JAKARTA_SANS,
            fontSize = prefs[Keys.FONT_SIZE]?.let { runCatching { AppFontSize.valueOf(it) }.getOrNull() }
                ?: AppFontSize.MEDIUM,
            folderIconStyle = prefs[Keys.FOLDER_ICON_STYLE]?.let { runCatching { FolderIconStyle.valueOf(it) }.getOrNull() }
                ?: FolderIconStyle.SKY_GLASS,
            glassBlurDp = (prefs[Keys.GLASS_BLUR_DP] ?: 18f).coerceIn(0f, 32f),
            folderAnimationStyle = prefs[Keys.FOLDER_ANIMATION_STYLE]?.let {
                runCatching { FolderAnimationStyle.valueOf(it) }.getOrNull()
            } ?: FolderAnimationStyle.DECK_SWAP,
            folderAnimationSpeed = prefs[Keys.FOLDER_ANIMATION_SPEED]?.let {
                runCatching { FolderAnimationSpeed.valueOf(it) }.getOrNull()
            } ?: FolderAnimationSpeed.NORMAL,
            scrollAnimationStyle = prefs[Keys.SCROLL_ANIMATION_STYLE]?.let {
                runCatching { ScrollAnimationStyle.valueOf(it) }.getOrNull()
            } ?: ScrollAnimationStyle.SILK_FADE,
            defaultItemSize = prefs[Keys.DEFAULT_ITEM_SIZE]?.let {
                runCatching { ItemSizePreset.valueOf(it) }.getOrNull()
            } ?: ItemSizePreset.NORMAL,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false,
            showHiddenImages = prefs[Keys.SHOW_HIDDEN_IMAGES] ?: false,
            showFileExtensions = prefs[Keys.SHOW_FILE_EXTENSIONS] ?: true,
            showImageThumbnails = prefs[Keys.SHOW_IMAGE_THUMBNAILS] ?: true,
            foldersFirst = prefs[Keys.FOLDERS_FIRST] ?: true,
            confirmBeforeDelete = prefs[Keys.CONFIRM_BEFORE_DELETE] ?: true,
            showStorageDetails = prefs[Keys.SHOW_STORAGE_DETAILS] ?: true,
            defaultViewMode = prefs[Keys.DEFAULT_VIEW_MODE]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
                ?: ViewMode.LIST,
            defaultSortBy = prefs[Keys.DEFAULT_SORT_BY]?.let { runCatching { SortBy.valueOf(it) }.getOrNull() }
                ?: SortBy.NAME,
            sortAscending = prefs[Keys.SORT_ASCENDING] ?: true,
            hasPromptedNotifications = prefs[Keys.HAS_PROMPTED_NOTIFICATIONS] ?: false,
            defaultVideoAppPackage = prefs[Keys.DEFAULT_VIDEO_APP_PACKAGE] ?: "",
            defaultPdfAppPackage = prefs[Keys.DEFAULT_PDF_APP_PACKAGE] ?: ""
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setColorPalette(palette: AppColorPalette) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.COLOR_PALETTE] = palette.name }
    }

    suspend fun setAppIconColor(color: AppIconColor) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.APP_ICON_COLOR] = color.name }
    }

    suspend fun setFontChoice(font: AppFontChoice) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FONT_CHOICE] = font.name }
    }

    suspend fun setFontSize(fontSize: AppFontSize) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FONT_SIZE] = fontSize.name }
    }

    suspend fun setFolderIconStyle(style: FolderIconStyle) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FOLDER_ICON_STYLE] = style.name }
    }

    suspend fun setShowHiddenFiles(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SHOW_HIDDEN_FILES] = enabled }
    }

    suspend fun setShowHiddenImages(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SHOW_HIDDEN_IMAGES] = enabled }
    }

    suspend fun setShowFileExtensions(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SHOW_FILE_EXTENSIONS] = enabled }
    }

    suspend fun setShowImageThumbnails(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SHOW_IMAGE_THUMBNAILS] = enabled }
    }

    suspend fun setFoldersFirst(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FOLDERS_FIRST] = enabled }
    }

    suspend fun setConfirmBeforeDelete(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.CONFIRM_BEFORE_DELETE] = enabled }
    }

    suspend fun setShowStorageDetails(enabled: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SHOW_STORAGE_DETAILS] = enabled }
    }

    suspend fun setDefaultViewMode(mode: ViewMode) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.DEFAULT_VIEW_MODE] = mode.name }
    }

    suspend fun setDefaultSortBy(sortBy: SortBy) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.DEFAULT_SORT_BY] = sortBy.name }
    }

    suspend fun setSortAscending(ascending: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SORT_ASCENDING] = ascending }
    }

    suspend fun setGlassBlurDp(blurDp: Float) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.GLASS_BLUR_DP] = blurDp.coerceIn(0f, 32f) }
    }

    suspend fun setFolderAnimationStyle(style: FolderAnimationStyle) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FOLDER_ANIMATION_STYLE] = style.name }
    }

    suspend fun setFolderAnimationSpeed(speed: FolderAnimationSpeed) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.FOLDER_ANIMATION_SPEED] = speed.name }
    }

    suspend fun setScrollAnimationStyle(style: ScrollAnimationStyle) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.SCROLL_ANIMATION_STYLE] = style.name }
    }

    suspend fun setDefaultItemSize(size: ItemSizePreset) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.DEFAULT_ITEM_SIZE] = size.name }
    }

    suspend fun setHasPromptedNotifications(prompted: Boolean) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.HAS_PROMPTED_NOTIFICATIONS] = prompted }
    }

    suspend fun setDefaultVideoAppPackage(pkg: String) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.DEFAULT_VIDEO_APP_PACKAGE] = pkg }
    }

    suspend fun setDefaultPdfAppPackage(pkg: String) = withContext(NonCancellable) {
        context.skyFilesDataStore.edit { it[Keys.DEFAULT_PDF_APP_PACKAGE] = pkg }
    }

    suspend fun clearDefaultApps() = withContext(NonCancellable) {
        context.skyFilesDataStore.edit {
            it[Keys.DEFAULT_VIDEO_APP_PACKAGE] = ""
            it[Keys.DEFAULT_PDF_APP_PACKAGE] = ""
        }
    }
}
