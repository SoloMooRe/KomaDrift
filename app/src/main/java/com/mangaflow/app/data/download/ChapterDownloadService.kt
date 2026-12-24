package com.mangaflow.app.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mangaflow.app.MainActivity
import com.mangaflow.app.MangaFlowApp
import com.mangaflow.app.R
import com.mangaflow.app.data.model.DownloadStatus
import com.mangaflow.app.data.model.DownloadTaskState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground Service (dataSync) with partial WakeLock + WifiLock so queued chapter downloads
 * continue uninterrupted when the screen is locked or the app is in the background.
 */
class ChapterDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotifyMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val downloadManager = (application as? MangaFlowApp)?.container?.downloadManager
        if (downloadManager == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_CANCEL_ALL) {
            downloadManager.cancelAllDownloads()
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Must enter foreground immediately to avoid ForegroundServiceDidNotStartInTimeException
        val initialTasks = downloadManager.activeTasks.value.values.toList()
        startForegroundSafe(buildNotification(initialTasks))
        acquireLocks()
        startObservingDownloads(downloadManager)

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15 dataSync foreground service timeout safeguard
        stopServiceCleanly()
    }

    override fun onDestroy() {
        releaseLocks()
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startObservingDownloads(downloadManager: ChapterDownloadManager) {
        if (observerJob?.isActive == true) return
        observerJob = serviceScope.launch {
            downloadManager.activeTasks.collectLatest { tasksMap ->
                val activeList = tasksMap.values.filter {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                }
                if (activeList.isEmpty()) {
                    stopServiceCleanly()
                    return@collectLatest
                }
                // Refresh WakeLock timeout while queue stays active
                refreshWakeLock()

                val now = System.currentTimeMillis()
                if (now - lastNotifyMs >= 550L) {
                    lastNotifyMs = now
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    runCatching {
                        nm.notify(NOTIFICATION_ID, buildNotification(activeList))
                    }
                }
            }
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            // Gracefully continue even if OEM restricts FGS from background
        }
    }

    private fun stopServiceCleanly() {
        releaseLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KomaDrift:DownloadWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60L * 60L * 1000L) // up to 60 min per active session
            }
        } catch (_: Throwable) {
        }
        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "KomaDrift:DownloadWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Throwable) {
        }
    }

    private fun refreshWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60L * 60L * 1000L)
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Загрузка глав",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Фоновая загрузка глав манги и ранобэ при выключенном экране"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(activeTasks: List<DownloadTaskState>): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, ChapterDownloadService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPi = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val current = activeTasks.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
            ?: activeTasks.firstOrNull()
        val remainingCount = activeTasks.size

        val title = when {
            current != null -> "Загрузка: ${current.mangaTitle}"
            else -> "Загрузка глав KomaDrift"
        }

        val text = when {
            current == null -> "Подготовка очереди загрузки..."
            current.totalPages > 0 ->
                "${current.chapterTitle} • стр. ${current.currentPage}/${current.totalPages}" +
                    if (remainingCount > 1) " (осталось $remainingCount)" else ""
            else ->
                "${current.chapterTitle}" + if (remainingCount > 1) " (осталось $remainingCount)" else ""
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPi)
            .addAction(0, "Отменить все", cancelPi)

        if (current != null && current.totalPages > 0) {
            builder.setProgress(current.totalPages, current.currentPage.coerceIn(0, current.totalPages), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "komadrift_chapter_downloads"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.komadrift.app.action.START_DOWNLOADS"
        const val ACTION_CANCEL_ALL = "com.komadrift.app.action.CANCEL_ALL_DOWNLOADS"

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, ChapterDownloadService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }
    }
}
