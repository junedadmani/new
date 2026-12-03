package com.example.data

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.model.FileEntry
import java.io.File

data class InstalledAppTarget(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: Drawable?
)

object ExternalAppLauncher {

    fun effectiveMimeType(entry: FileEntry): String {
        val inferred = FileUtils.inferMimeType(entry.name, entry.isDirectory)
        return when {
            entry.mimeType.isBlank() || entry.mimeType == "application/octet-stream" -> inferred
            entry.mimeType.equals("*/*", ignoreCase = true) -> inferred
            else -> entry.mimeType
        }
    }

    fun queryInstalledAppsForEntry(context: Context, entry: FileEntry): List<InstalledAppTarget> {
        val mime = effectiveMimeType(entry)
        val placeholderUri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.fileprovider")
            .appendPath("preview")
            .appendPath(entry.name.ifBlank { "file" })
            .build()

        val probeIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(placeholderUri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val pm = context.packageManager
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())

        val seen = HashSet<String>()
        return resolved
            .asSequence()
            .filter { info ->
                val pkg = info.activityInfo?.packageName ?: return@filter false
                pkg != context.packageName && info.activityInfo.exported
            }
            .mapNotNull { info ->
                val act = info.activityInfo ?: return@mapNotNull null
                val key = "${act.packageName}/${act.name}"
                if (!seen.add(key)) return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: act.packageName
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                InstalledAppTarget(
                    label = label,
                    packageName = act.packageName,
                    activityName = act.name,
                    icon = icon
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun resolveLocalFileUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
        is android.app.Activity -> this
        is android.content.ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun launchViewWithApp(
        context: Context,
        uri: Uri,
        mimeType: String,
        displayName: String,
        target: InstalledAppTarget?
    ): Result<Unit> = runCatching {
        val hasActivityContext = context.findActivity() != null
        val isApk = mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)

        fun buildBaseIntent(includeNewTask: Boolean): Intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            clipData = ClipData.newRawUri(displayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (includeNewTask) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        val needNewTask = !hasActivityContext

        if (target != null) {
            val explicitIntent = buildBaseIntent(needNewTask).apply {
                component = ComponentName(target.packageName, target.activityName)
            }
            val launchedExplicit = runCatching {
                context.startActivity(explicitIntent)
                true
            }.getOrDefault(false)

            if (!launchedExplicit) {
                val packageIntent = buildBaseIntent(needNewTask).apply {
                    `package` = target.packageName
                }
                val launchedPkg = runCatching {
                    context.startActivity(packageIntent)
                    true
                }.getOrDefault(false)

                if (!launchedPkg) {
                    val fallback = if (isApk && buildBaseIntent(needNewTask).resolveActivity(context.packageManager) != null) {
                        buildBaseIntent(needNewTask)
                    } else {
                        Intent.createChooser(buildBaseIntent(false), "Open $displayName with").apply {
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if (needNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                    context.startActivity(fallback)
                }
            }
        } else {
            val directIntent = buildBaseIntent(needNewTask)
            val finalIntent = if (isApk && directIntent.resolveActivity(context.packageManager) != null) {
                directIntent
            } else {
                Intent.createChooser(buildBaseIntent(false), "Open $displayName with").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (needNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(finalIntent)
        }
    }

    fun combinedMimeType(entries: List<FileEntry>): String {
        val mimes = entries.map { effectiveMimeType(it).lowercase() }.distinct()
        if (mimes.isEmpty()) return "*/*"
        if (mimes.size == 1) return mimes.first()
        val families = mimes.map { it.substringBefore('/') }.distinct()
        return if (families.size == 1 && families.first() != "*") {
            "${families.first()}/*"
        } else {
            "*/*"
        }
    }

    fun launchShareUri(
        context: Context,
        uri: Uri,
        mimeType: String,
        displayName: String
    ): Result<Unit> = launchShareUris(
        context = context,
        uris = listOf(uri),
        mimeType = mimeType,
        title = displayName
    )

    fun launchShareUris(
        context: Context,
        uris: List<Uri>,
        mimeType: String,
        title: String
    ): Result<Unit> = runCatching {
        require(uris.isNotEmpty()) { "No files to share" }
        val sendIntent = if (uris.size == 1) {
            val single = uris.first()
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, single)
                putExtra(Intent.EXTRA_SUBJECT, title)
                clipData = ClipData.newRawUri(title, single)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val clip = ClipData.newRawUri(title, uris.first()).apply {
                uris.drop(1).forEach { extraUri ->
                    addItem(ClipData.Item(extraUri))
                }
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                putExtra(Intent.EXTRA_SUBJECT, title)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooserTitle = if (uris.size == 1) "Share $title" else "Share ${uris.size} files"
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    fun queryInstalledAppsForMime(context: Context, mimeType: String): List<InstalledAppTarget> {
        val placeholderUri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.fileprovider")
            .appendPath("preview")
            .appendPath("sample")
            .build()

        val probeIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(placeholderUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val pm = context.packageManager
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())

        val seen = HashSet<String>()
        return resolved
            .asSequence()
            .filter { info ->
                val pkg = info.activityInfo?.packageName ?: return@filter false
                pkg != context.packageName && info.activityInfo.exported
            }
            .mapNotNull { info ->
                val act = info.activityInfo ?: return@mapNotNull null
                val key = "${act.packageName}/${act.name}"
                if (!seen.add(key)) return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: act.packageName
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                InstalledAppTarget(
                    label = label,
                    packageName = act.packageName,
                    activityName = act.name,
                    icon = icon
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun getAppLabel(context: Context, packageName: String): String {
        if (packageName == "internal_player") return "SkyFiles Player (Built-in)"
        if (packageName.isBlank()) return "Always ask (no default)"
        return runCatching {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)
    }
}

