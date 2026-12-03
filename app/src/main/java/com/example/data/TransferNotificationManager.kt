package com.example.data

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.R
import com.example.model.AppIconColor
import com.example.model.TransferProgress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class TransferNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_ID_TRANSFERS = "skyfiles_transfers"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val BASE_NOTIFICATION_ID = 4100

        fun cancelNotificationImmediate(context: Context, notificationId: Int) {
            if (notificationId <= 0) return
            runCatching {
                NotificationManagerCompat.from(context).cancel(notificationId)
            }
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(notificationId)
            }
        }

        /**
         * Renders the exact circular SkyFiles app icon bitmap (matching [SkyFilesAppLogo])
         * for notification large-icon display and unit verification.
         */
        fun renderAppLogoBitmap(
            iconColor: AppIconColor = AppIconColor.SKY_HORIZON,
            sizePx: Int = 128
        ): Bitmap {
            val safeSize = sizePx.coerceAtLeast(16)
            val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val w = safeSize.toFloat()
            val h = safeSize.toFloat()
            val cx = w * 0.5f
            val cy = h * 0.5f
            val radius = minOf(w, h) * 0.5f

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        iconColor.startHex.toInt(),
                        iconColor.centerHex.toInt(),
                        iconColor.endHex.toInt()
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, radius, bgPaint)

            val scale = minOf(w, h) / 72f
            fun px(vx: Float): Float = (vx - 54f) * scale + cx
            fun py(vy: Float): Float = (vy - 54f) * scale + cy

            val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            val flapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = iconColor.flapHex.toInt()
                style = Paint.Style.FILL
            }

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
            canvas.drawPath(backFolder, whitePaint)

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
            canvas.drawPath(frontFlap, flapPaint)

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
            canvas.drawPath(cloud, whitePaint)

            return bitmap
        }
    }

    private val nextId = AtomicInteger(BASE_NOTIFICATION_ID)
    private val cancelledIds = ConcurrentHashMap.newKeySet<Int>()

    @Volatile
    private var activeIconColor: AppIconColor = AppIconColor.SKY_HORIZON
    @Volatile
    private var cachedLargeIcon: Pair<AppIconColor, Bitmap>? = null

    init {
        ensureChannel()
    }

    fun setActiveIconColor(iconColor: AppIconColor) {
        activeIconColor = iconColor
    }

    fun nextNotificationId(): Int {
        val id = nextId.incrementAndGet()
        cancelledIds.remove(id)
        if (cancelledIds.size > 128) {
            cancelledIds.clear()
        }
        return id
    }

    fun markCancelled(notificationId: Int) {
        if (notificationId > 0) {
            cancelledIds.add(notificationId)
        }
    }

    fun isCancelled(notificationId: Int): Boolean = notificationId in cancelledIds

    fun cancel(notificationId: Int) {
        markCancelled(notificationId)
        cancelNotificationImmediate(context, notificationId)
    }

    private fun getOrBuildLargeIcon(): Bitmap? {
        val color = activeIconColor
        val cached = cachedLargeIcon
        if (cached != null && cached.first == color && !cached.second.isRecycled) {
            return cached.second
        }
        return runCatching {
            renderAppLogoBitmap(color, 128).also { bmp ->
                cachedLargeIcon = color to bmp
            }
        }.getOrNull()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID_TRANSFERS)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID_TRANSFERS,
                    context.getString(R.string.notif_channel_transfers_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notif_channel_transfers_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun createCancelPendingIntent(notificationId: Int): PendingIntent {
        val intent = Intent(context, TransferCancelReceiver::class.java).apply {
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, notificationId, intent, flags)
    }

    @SuppressLint("MissingPermission")
    fun notifyProgress(notificationId: Int, progress: TransferProgress) {
        if (isCancelled(notificationId)) {
            cancelNotificationImmediate(context, notificationId)
            return
        }
        if (!PermissionHelper.hasNotificationPermission(context)) return
        ensureChannel()

        val speedPart = if (progress.speedBytesPerSec > 0L) {
            " • ${FileUtils.formatBytes(progress.speedBytesPerSec)}/s"
        } else {
            ""
        }
        val contentText = if (progress.totalBytes > 0L) {
            "${progress.detail}$speedPart • ${FileUtils.formatBytes(progress.bytesTransferred)} / ${FileUtils.formatBytes(progress.totalBytes)}"
        } else {
            "${progress.detail}$speedPart"
        }

        val iconColor = activeIconColor
        val builder = NotificationCompat.Builder(context, CHANNEL_ID_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_skyfiles)
            .setColor(iconColor.centerHex.toInt())
            .setContentTitle(progress.title)
            .setContentText(contentText)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                createCancelPendingIntent(notificationId)
            )

        getOrBuildLargeIcon()?.let { builder.setLargeIcon(it) }

        if (progress.isIndeterminate) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, progress.percent, false)
        }

        if (isCancelled(notificationId)) {
            cancelNotificationImmediate(context, notificationId)
            return
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyComplete(
        notificationId: Int,
        title: String,
        detail: String,
        success: Boolean
    ) {
        if (isCancelled(notificationId)) {
            cancelNotificationImmediate(context, notificationId)
            return
        }
        if (!PermissionHelper.hasNotificationPermission(context)) return
        ensureChannel()
        val accent = if (success) activeIconColor.centerHex.toInt() else 0xFFDC2626.toInt()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_skyfiles)
            .setColor(accent)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        getOrBuildLargeIcon()?.let { builder.setLargeIcon(it) }

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }
}
