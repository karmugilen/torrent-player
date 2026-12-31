package webtor.app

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
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Owns the active-transfer notification independently from the Activity task.
 * The sticky foreground service keeps downloads alive after the Activity task
 * is removed. Paused downloads do not keep a service or notification alive.
 */
class PlayService : Service() {
    private var title: String = "Torrent Player"
    private var text: String = "Restoring downloads…"
    private var progress: Int = 0
    private var paused: Boolean = false
    private var isMultiple: Boolean = false
    private var playbackOnly: Boolean = false
    private var streaming: Boolean = false
    // Live playback stats (seek time), shown expanded.
    private var stats: String = ""
    // Off once nothing has moved for a while, so a stalled download sleeps.
    private var holdLocks: Boolean = true
    private var locksHeldAt = 0L
    /** The channel kind now on screen; moving to the other one goes through startForeground. */
    private var shownMinimal: Boolean? = null
    // With the screen off Android lets the CPU sleep and puts Wi-Fi into
    // power save, which throttles transfers. Held only while this runs.
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    // Lets the engine hear local peers' discovery announces (BEP 14).
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        title = getString(R.string.app_name)
        text = getString(R.string.notif_restoring)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // START_STICKY restart after process death: never hold WakeLock/WifiLock blindly;
            // let the session decide whether transfers are actually active.
            holdLocks = false
        }
        applyExtras(intent)
        return when (intent?.action) {
            ACTION_REFRESH -> {
                showForeground(notification(commandInProgress = false))
                val session = (application as? WebtorApp)?.session
                if (session == null) stop(this) else session.refreshTransferNotification()
                START_NOT_STICKY
            }
            ACTION_STOP -> {
                text = if (isMultiple) getString(R.string.notif_pausing_all) else getString(R.string.notif_pausing)
                showForeground(notification(commandInProgress = true))
                val session = (application as? WebtorApp)?.session
                if (session == null) stop(this) else session.pauseFromNotification()
                START_NOT_STICKY
            }
            else -> {
                val current = notification(commandInProgress = false)
                val ok = showForeground(current)
                if (intent == null) {
                    (application as? WebtorApp)?.session?.refreshTransferNotification()
                }
                if (ok) START_STICKY else START_NOT_STICKY
            }
        }
    }

    // Android 15+ allows dataSync services 6 hours in the background per day.
    // Stop in time or the system kills the app; opening the app resets it.
    override fun onTimeout(startId: Int, fgsType: Int) {
        notifyTimedOut(this)
        // Without this the session asks for the service again a second later.
        runCatching { (application as? WebtorApp)?.session?.onServiceTimeout() }
        leaveForeground()
        stopSelf()
    }

    override fun onDestroy() {
        leaveForeground()
        releaseTransferLocks()
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        super.onDestroy()
    }

    private fun leaveForeground() { if (running === this) running = null }

    /**
     * New content while already in the foreground: only the notification is redrawn, and the
     * locks are touched only when they must change or their time limit needs renewing.
     */
    private fun updateInPlace(intent: Intent) {
        applyExtras(intent)
        val value = notification(commandInProgress = false)
        if (shownMinimal != (playbackOnly || streaming)) { showForeground(value); return }
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, value)
        val held = wakeLock?.isHeld == true
        if (!holdLocks) { if (held || wifiLock != null) releaseTransferLocks() }
        else if (!held || SystemClock.elapsedRealtime() - locksHeldAt >= WAKELOCK_RENEW_MS) holdTransferLocks()
    }

    private fun holdTransferLocks() {
        locksHeldAt = SystemClock.elapsedRealtime()
        val wl = wakeLock ?: runCatching {
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "webtor:transfers")
                .apply { setReferenceCounted(false) }
        }.getOrNull().also { wakeLock = it }
        // Bounded 15-minute timeout renewed on periodic notification refreshes so a stuck
        // service can never drain the battery overnight.
        runCatching { wl?.acquire(WAKELOCK_TIMEOUT_MS) }
        if (wifiLock == null) {
            wifiLock = runCatching {
                @Suppress("DEPRECATION")
                applicationContext.getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "webtor:transfers")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        }
        // Only hold MulticastLock (LSD) during active downloads, not playback/streaming-only.
        if (playbackOnly || streaming) {
            multicastLock?.let { if (it.isHeld) it.release() }
            multicastLock = null
        } else if (multicastLock == null) {
            multicastLock = runCatching {
                applicationContext.getSystemService(WifiManager::class.java)
                    .createMulticastLock("webtor:lsd")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        }
    }

    private fun releaseTransferLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    private fun applyExtras(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TITLE)?.let { title = it }
        intent?.getStringExtra(EXTRA_TEXT)?.let { text = it }
        if (intent?.hasExtra(EXTRA_PROGRESS) == true) {
            progress = intent.getIntExtra(EXTRA_PROGRESS, 0).coerceIn(0, 100)
        }
        if (intent?.hasExtra(EXTRA_PAUSED) == true) {
            paused = intent.getBooleanExtra(EXTRA_PAUSED, false)
        }
        if (intent?.hasExtra(EXTRA_HOLD_LOCKS) == true) holdLocks = intent.getBooleanExtra(EXTRA_HOLD_LOCKS, true)
        if (intent?.hasExtra(EXTRA_STATS) == true) stats = intent.getStringExtra(EXTRA_STATS).orEmpty()
        if (intent?.hasExtra(EXTRA_PLAYBACK_ONLY) == true) playbackOnly = intent.getBooleanExtra(EXTRA_PLAYBACK_ONLY, false)
        if (intent?.hasExtra(EXTRA_STREAMING) == true) streaming = intent.getBooleanExtra(EXTRA_STREAMING, false)
        if (intent?.hasExtra(EXTRA_MULTIPLE) == true) {
            isMultiple = intent.getBooleanExtra(EXTRA_MULTIPLE, false)
        }
    }

    private fun showForeground(value: Notification): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, value, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, value)
        }
        if (holdLocks) holdTransferLocks() else releaseTransferLocks()
        shownMinimal = playbackOnly || streaming
        running = this
        true
    }.getOrElse {
        leaveForeground()
        stopSelf()
        false
    }

    private fun notification(commandInProgress: Boolean): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags,
        )
        val stop = serviceAction(ACTION_STOP, REQUEST_STOP, flags)
        val stopLabel = if (isMultiple) getString(R.string.notif_stop_all) else getString(R.string.notif_stop)

        val minimal = playbackOnly || streaming
        return NotificationCompat.Builder(this, if (minimal) PLAYBACK_CHANNEL else CHANNEL)
            .setPriority(if (minimal) NotificationCompat.PRIORITY_MIN else NotificationCompat.PRIORITY_LOW)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(if (playbackOnly || streaming) android.R.drawable.ic_media_play else android.R.drawable.stat_sys_download)
            .setContentIntent(open)
            .setDeleteIntent(serviceAction(ACTION_REFRESH, REQUEST_REFRESH, flags))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setProgress(if (playbackOnly || streaming) 0 else 100, if (playbackOnly || streaming) 0 else progress, false)
            .apply {
                if (!minimal && stats.isNotEmpty()) setStyle(NotificationCompat.BigTextStyle().bigText("$text\n$stats"))
            }
            .apply {
                if (!commandInProgress && !playbackOnly) {
                    addAction(android.R.drawable.ic_menu_close_clear_cancel, stopLabel, stop)
                }
            }
            .build()
    }

    private fun serviceAction(action: String, requestCode: Int, flags: Int): PendingIntent {
        val intent = Intent(this, PlayService::class.java)
            .setAction(action)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_TEXT, text)
            .putExtra(EXTRA_PROGRESS, progress)
            .putExtra(EXTRA_PAUSED, paused)
            .putExtra(EXTRA_MULTIPLE, isMultiple)
            .putExtra(EXTRA_STREAMING, streaming)
            .putExtra(EXTRA_STATS, stats)
        return PendingIntent.getForegroundService(this, requestCode, intent, flags)
    }

    // Idempotent: called once from onCreate and skipped when channels exist.
    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notif_channel_downloads), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.notif_channel_downloads_desc)
                    setShowBadge(false)
                },
            )
        }
        // Direct Play: minimum importance, so it sits collapsed in the silent
        // section with no status bar icon. A new id because importance is fixed
        // once a channel exists.
        if (manager.getNotificationChannel(PLAYBACK_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(PLAYBACK_CHANNEL, getString(R.string.notif_channel_direct_play), NotificationManager.IMPORTANCE_MIN).apply {
                    description = getString(R.string.notif_channel_direct_play_desc)
                    setShowBadge(false)
                },
            )
        }
    }

    companion object {
        fun notifyCompleted(ctx: Context, entry: DownloadEntry) {
            runCatching {
                val manager = ctx.getSystemService(NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= 33 && manager.areNotificationsEnabled().not()) return
                val channel = NotificationChannel("webtor-complete", ctx.getString(R.string.notif_channel_complete), NotificationManager.IMPORTANCE_DEFAULT)
                manager.createNotificationChannel(channel)
                val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                val open = PendingIntent.getActivity(ctx, entry.key.hashCode(), Intent(ctx, MainActivity::class.java).putExtra("open_key", entry.key), flags)
                // The title stays off the lock screen; the public version is redacted.
                val redacted = NotificationCompat.Builder(ctx, "webtor-complete")
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(ctx.getString(R.string.notif_complete_title))
                    .setContentText(ctx.getString(R.string.notif_complete_public))
                    .build()
                manager.notify(
                    entry.key.hashCode(),
                    NotificationCompat.Builder(ctx, "webtor-complete")
                        .setSilent(true)
                        .setOnlyAlertOnce(true)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle(ctx.getString(R.string.notif_complete_title))
                        .setContentText(completedText(entry))
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPublicVersion(redacted)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build(),
                )
            }
        }
        internal const val COMPLETED_PUBLIC_TEXT = "A download is ready"
        internal fun completedText(entry: DownloadEntry): String =
            entry.title.trim().ifEmpty { COMPLETED_PUBLIC_TEXT }
        private fun notifyTimedOut(ctx: Context) {
            runCatching {
                val manager = ctx.getSystemService(NotificationManager::class.java)
                if (Build.VERSION.SDK_INT >= 33 && manager.areNotificationsEnabled().not()) return
                manager.createNotificationChannel(NotificationChannel("webtor-complete", ctx.getString(R.string.notif_channel_complete), NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(ctx, REQUEST_OPEN, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                manager.notify(NOTIF_TIMEOUT_ID, NotificationCompat.Builder(ctx, "webtor-complete").setSilent(true).setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle(ctx.getString(R.string.notif_timeout_title)).setContentText(ctx.getString(R.string.notif_timeout_body)).setContentIntent(open).setAutoCancel(true).build())
            }
        }
        const val ACTION_STOP = "webtor.app.STOP"
        private const val ACTION_REFRESH = "webtor.app.REFRESH_NOTIFICATION"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PROGRESS = "progress"
        const val EXTRA_PAUSED = "paused"
        const val EXTRA_MULTIPLE = "multiple"
        private const val EXTRA_PLAYBACK_ONLY = "playbackOnly"
        private const val EXTRA_STREAMING = "streaming"
        private const val EXTRA_HOLD_LOCKS = "holdLocks"
        private const val EXTRA_STATS = "stats"
        private const val CHANNEL = "webtor-downloads"
        private const val PLAYBACK_CHANNEL = "webtor-playback"
        private const val NOTIF_ID = 42
        private const val NOTIF_TIMEOUT_ID = 43
        private const val REQUEST_OPEN = 0
        private const val REQUEST_STOP = 3
        private const val REQUEST_REFRESH = 4
        private const val WAKELOCK_TIMEOUT_MS = 15L * 60L * 1000L
        private const val WAKELOCK_RENEW_MS = 5L * 60L * 1000L

        /** The service while it is in the foreground. Main thread only, like every caller of [start] and [stop]. */
        private var running: PlayService? = null

        fun start(
            ctx: Context,
            title: String,
            progress: Int = 0,
            paused: Boolean = false,
            text: String = ctx.getString(R.string.state_downloading),
            multiple: Boolean = false,
            playbackOnly: Boolean = false,
            streaming: Boolean = false,
            stats: String = "",
            holdLocks: Boolean = true,
        ) {
            val intent = Intent(ctx, PlayService::class.java)
                .putExtra(EXTRA_HOLD_LOCKS, holdLocks)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_PROGRESS, progress)
                .putExtra(EXTRA_PAUSED, paused)
                .putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_MULTIPLE, multiple)
                .putExtra(EXTRA_PLAYBACK_ONLY, playbackOnly)
                .putExtra(EXTRA_STREAMING, streaming)
                .putExtra(EXTRA_STATS, stats)
            val service = running
            if (service != null && runCatching { service.updateInPlace(intent) }.isSuccess) return
            runCatching { ContextCompat.startForegroundService(ctx, intent) }
        }

        fun stop(ctx: Context) {
            running = null // a start right after this needs a new service
            ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
            ctx.stopService(Intent(ctx, PlayService::class.java))
        }
    }
}
