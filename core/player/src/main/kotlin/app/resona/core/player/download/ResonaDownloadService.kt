package app.resona.core.player.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import app.resona.core.player.R
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import androidx.core.app.NotificationCompat

/**
 * The foreground service that owns download execution (ADR-002). Media3 starts and stops it with
 * the queue, so the app never manages the service lifecycle itself.
 *
 * The notification is deliberately **one grouped progress item** for the whole queue rather than one
 * per track (SEN-70): a 40-track album download should not post 40 notifications.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ResonaDownloadService : DownloadService(
    FOREGROUND_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    // Real string resources, not 0: media3's onCreate calls context.getString() on these
    // unconditionally, so 0 threw Resources$NotFoundException and the service (and the whole
    // app process, since the Activity shares it) crashed the moment a download was queued.
    R.string.downloads_channel_name,
    R.string.downloads_channel_description,
) {
    override fun getDownloadManager(): DownloadManager {
        ensureChannel(this)
        return ResonaDownloads.manager(this)
    }

    /** No `Scheduler`: transfers are user-started and run now, they are not deferrable work. */
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: List<Download>,
        notMetRequirements: Int,
    ): Notification {
        ensureChannel(this)
        val active = downloads.filter { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED }
        val percent = active.mapNotNull { it.percentDownloaded.takeIf { p -> !p.isNaN() } }
        // One indeterminate bar until any track reports progress, then the mean across the queue.
        val determinate = percent.isNotEmpty()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                resources.getQuantityString(
                    R.plurals.downloads_in_progress,
                    active.size.coerceAtLeast(1),
                    active.size.coerceAtLeast(1),
                ),
            )
            .setProgress(100, percent.average().takeIf { determinate }?.toInt() ?: 0, !determinate)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "resona-downloads"
        private const val FOREGROUND_ID = 4711

        /** Created before the first foreground notification; naming it in code keeps it localizable. */
        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.downloads_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.downloads_channel_description)
                    setShowBadge(false)
                },
            )
        }
    }
}
