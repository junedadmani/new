package com.example.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.ExternalAppLauncher
import com.example.data.FileUtils
import com.example.data.PermissionHelper
import com.example.data.SettingsRepository
import com.example.data.SkyFilesRepository
import com.example.model.AppSettings
import com.example.model.SortBy
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.SkyFilesAppLogo
import com.example.ui.components.glassSpecularBorder
import com.example.ui.components.glassSurfaceColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepository: SettingsRepository,
    repository: SkyFilesRepository,
    onOpenMenu: () -> Unit = {},
    onOpenCustomization: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var showVideoPicker by remember { mutableStateOf(false) }
    var showPdfPicker by remember { mutableStateOf(false) }
    var hasFullStorageAccess by remember { mutableStateOf(PermissionHelper.hasFullStorageAccess(context)) }
    var hasNotificationPermission by remember { mutableStateOf(PermissionHelper.hasNotificationPermission(context)) }
    var canInstallUnknownApps by remember { mutableStateOf(PermissionHelper.canRequestPackageInstalls(context)) }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || PermissionHelper.hasNotificationPermission(context)
        if (!hasNotificationPermission) {
            runCatching {
                context.startActivity(PermissionHelper.buildNotificationSettingsIntent(context))
            }
        }
    }

    val settingsIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
        hasNotificationPermission = PermissionHelper.hasNotificationPermission(context)
        canInstallUnknownApps = PermissionHelper.canRequestPackageInstalls(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasFullStorageAccess = PermissionHelper.hasFullStorageAccess(context)
                hasNotificationPermission = PermissionHelper.hasNotificationPermission(context)
                canInstallUnknownApps = PermissionHelper.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        cacheBytes = repository.localEngine.getCacheSizeBytes()
    }

    BackHandler { onBack() }

    LiquidGlassBackdrop {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.action_settings)) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onOpenMenu,
                            modifier = Modifier.testTag("settings_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.cd_open_menu)
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("settings_screen"),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Appearance shortcut card
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(onClick = onOpenCustomization)
                        .testTag("settings_open_customization")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                MaterialTheme.shapes.medium
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        SkyFilesAppLogo(
                            iconColor = settings.appIconColor,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Appearance & Customization",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${settings.appIconColor.displayName} Icon • ${settings.colorPalette.displayName} • ${settings.folderIconStyle.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }

            // Default Apps
            item {
                SettingsGroupCard(title = "Default Apps") {
                    val videoLabel = remember(settings.defaultVideoAppPackage) {
                        ExternalAppLauncher.getAppLabel(context, settings.defaultVideoAppPackage)
                    }
                    val pdfLabel = remember(settings.defaultPdfAppPackage) {
                        ExternalAppLauncher.getAppLabel(context, settings.defaultPdfAppPackage)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showVideoPicker = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_default_video_app_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Default Video Player",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = videoLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPdfPicker = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_default_pdf_app_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Default PDF Viewer",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = pdfLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    val hasAnyDefault = settings.defaultVideoAppPackage.isNotBlank() || settings.defaultPdfAppPackage.isNotBlank()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = hasAnyDefault) {
                                scope.launch {
                                    settingsRepository.clearDefaultApps()
                                    snackbarHostState.showSnackbar("Default apps cleared")
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_clear_default_apps_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = if (hasAnyDefault) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column {
                                Text(
                                    text = "Clear default apps",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (hasAnyDefault) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (hasAnyDefault) {
                                        "Reset all file associations to prompt each time"
                                    } else {
                                        "No default apps set"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hasAnyDefault) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // Visibility & Media Settings
            item {
                SettingsGroupCard(title = "Files & Hidden Media") {
                    SettingToggleRow(
                        title = "Show hidden files & folders",
                        subtitle = "Display dotfiles and system folders starting with '.'",
                        checked = settings.showHiddenFiles,
                        testTag = "toggle_hidden_files",
                        onCheckedChange = { scope.launch { settingsRepository.setShowHiddenFiles(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingToggleRow(
                        title = "Show hidden images & .nomedia photos",
                        subtitle = "Reveal hidden image files and images inside .nomedia folders",
                        checked = settings.showHiddenImages,
                        testTag = "toggle_hidden_images",
                        onCheckedChange = { scope.launch { settingsRepository.setShowHiddenImages(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingToggleRow(
                        title = "Show file extensions",
                        subtitle = "Display suffixes such as .jpg, .pdf, .zip",
                        checked = settings.showFileExtensions,
                        testTag = "toggle_file_extensions",
                        onCheckedChange = { scope.launch { settingsRepository.setShowFileExtensions(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingToggleRow(
                        title = "Show image thumbnails",
                        subtitle = "Render live image previews while browsing folders",
                        checked = settings.showImageThumbnails,
                        testTag = "toggle_image_thumbnails",
                        onCheckedChange = { scope.launch { settingsRepository.setShowImageThumbnails(it) } }
                    )
                }
            }

            // Browsing & Layout Settings
            item {
                SettingsGroupCard(title = "Browsing & Sorting") {
                    SettingToggleRow(
                        title = "Folders first",
                        subtitle = "Keep directories grouped above files",
                        checked = settings.foldersFirst,
                        testTag = "toggle_folders_first",
                        onCheckedChange = { scope.launch { settingsRepository.setFoldersFirst(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Default Sort Order", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SortBy.entries.forEach { sort ->
                                val selected = settings.defaultSortBy == sort
                                FilterChip(
                                    selected = selected,
                                    onClick = { scope.launch { settingsRepository.setDefaultSortBy(sort) } },
                                    label = {
                                        Text(
                                            text = sort.displayName,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = glassSurfaceColor(MaterialTheme.colorScheme.surface),
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingToggleRow(
                        title = "Sort ascending",
                        subtitle = if (settings.sortAscending) "A → Z / Smallest → Largest" else "Z → A / Largest → Smallest",
                        checked = settings.sortAscending,
                        testTag = "toggle_sort_ascending",
                        onCheckedChange = { scope.launch { settingsRepository.setSortAscending(it) } }
                    )
                }
            }

            // Safety & Storage
            item {
                SettingsGroupCard(title = "Safety & Storage") {
                    SettingToggleRow(
                        title = "Confirm before deleting",
                        subtitle = "Ask before moving device items to Trash (network servers always confirm permanent delete)",
                        checked = settings.confirmBeforeDelete,
                        testTag = "toggle_confirm_delete",
                        onCheckedChange = { scope.launch { settingsRepository.setConfirmBeforeDelete(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingToggleRow(
                        title = "Show storage bar details",
                        subtitle = "Display used and available capacity bars on Home",
                        checked = settings.showStorageDetails,
                        testTag = "toggle_storage_details",
                        onCheckedChange = { scope.launch { settingsRepository.setShowStorageDetails(it) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    cacheBytes = repository.localEngine.clearAppCache()
                                    snackbarHostState.showSnackbar("Preview & app cache cleared")
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("clear_cache_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text("Clear preview & thumbnail cache", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Currently using ${FileUtils.formatBytes(cacheBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Permissions & Access (Shifted to bottom above app info)
            item {
                SettingsGroupCard(title = "Permissions & Access") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (PermissionHelper.requiresAllFilesSettingsScreen()) {
                                    settingsIntentLauncher.launch(
                                        PermissionHelper.buildManageAllFilesIntent(context)
                                    )
                                } else {
                                    legacyStorageLauncher.launch(
                                        PermissionHelper.legacyStoragePermissions()
                                    )
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_storage_permission_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (hasFullStorageAccess) Icons.Rounded.CheckCircle else Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.perm_storage_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (hasFullStorageAccess) {
                                    "Granted — full control of internal storage"
                                } else {
                                    "Restricted — tap to allow All Files Access"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasFullStorageAccess) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = if (hasFullStorageAccess) "Manage" else "Grant",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (PermissionHelper.requiresRuntimeNotificationPermission() && !hasNotificationPermission) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                } else {
                                    settingsIntentLauncher.launch(
                                        PermissionHelper.buildNotificationSettingsIntent(context)
                                    )
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_notification_permission_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (hasNotificationPermission) Icons.Rounded.CheckCircle else Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.perm_notifications_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (hasNotificationPermission) {
                                    "Allowed — transfer alerts enabled"
                                } else {
                                    "Disabled — tap to allow transfer notifications"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasNotificationPermission) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = if (hasNotificationPermission) "Manage" else "Allow",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                settingsIntentLauncher.launch(
                                    PermissionHelper.buildManageUnknownSourcesIntent(context)
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_unknown_sources_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (canInstallUnknownApps) Icons.Rounded.CheckCircle else Icons.Rounded.InstallMobile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.perm_unknown_sources_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (canInstallUnknownApps) {
                                    stringResource(R.string.perm_unknown_sources_granted)
                                } else {
                                    stringResource(R.string.perm_unknown_sources_restricted)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (canInstallUnknownApps) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = if (canInstallUnknownApps) "Manage" else "Allow",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // About SkyFiles
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.app_version_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "SMB • WebDAV • FTP/FTPS • SFTP • LAN Scanner • Cloud SAF",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    }

    if (showVideoPicker) {
        val installedVideoApps = remember {
            ExternalAppLauncher.queryInstalledAppsForMime(context, "video/*")
        }
        AlertDialog(
            onDismissRequest = { showVideoPicker = false },
            title = { Text("Choose Default Video Player") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        settingsRepository.setDefaultVideoAppPackage("")
                                        showVideoPicker = false
                                        snackbarHostState.showSnackbar("Video files will prompt for app")
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = settings.defaultVideoAppPackage.isBlank(),
                                onClick = null
                            )
                            Column {
                                Text("Always ask (no default)", style = MaterialTheme.typography.bodyLarge)
                                Text("Prompt with app chooser when opening videos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        settingsRepository.setDefaultVideoAppPackage("internal_player")
                                        showVideoPicker = false
                                        snackbarHostState.showSnackbar("Default video player set to SkyFiles Player")
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = settings.defaultVideoAppPackage == "internal_player",
                                onClick = null
                            )
                            Column {
                                Text("SkyFiles Player (Built-in)", style = MaterialTheme.typography.bodyLarge)
                                Text("Instant SMB streaming with PIP and orientation lock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(installedVideoApps.size) { idx ->
                        val app = installedVideoApps[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        settingsRepository.setDefaultVideoAppPackage(app.packageName)
                                        showVideoPicker = false
                                        snackbarHostState.showSnackbar("Default video player set to ${app.label}")
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = settings.defaultVideoAppPackage == app.packageName,
                                onClick = null
                            )
                            Column {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVideoPicker = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showPdfPicker) {
        val installedPdfApps = remember {
            ExternalAppLauncher.queryInstalledAppsForMime(context, "application/pdf")
        }
        AlertDialog(
            onDismissRequest = { showPdfPicker = false },
            title = { Text("Choose Default PDF Viewer") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        settingsRepository.setDefaultPdfAppPackage("")
                                        showPdfPicker = false
                                        snackbarHostState.showSnackbar("PDF files will prompt for app")
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = settings.defaultPdfAppPackage.isBlank(),
                                onClick = null
                            )
                            Column {
                                Text("Always ask (no default)", style = MaterialTheme.typography.bodyLarge)
                                Text("Prompt with app chooser when opening PDF files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(installedPdfApps.size) { idx ->
                        val app = installedPdfApps[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        settingsRepository.setDefaultPdfAppPackage(app.packageName)
                                        showPdfPicker = false
                                        snackbarHostState.showSnackbar("Default PDF viewer set to ${app.label}")
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = settings.defaultPdfAppPackage == app.packageName,
                                onClick = null
                            )
                            Column {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPdfPicker = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = glassSurfaceColor(MaterialTheme.colorScheme.surface),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSpecularBorder(MaterialTheme.shapes.medium)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
