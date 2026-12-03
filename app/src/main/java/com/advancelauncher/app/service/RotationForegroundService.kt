package com.advancelauncher.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.advancelauncher.app.model.InstalledApp
import com.advancelauncher.app.model.ProcessStatus
import com.advancelauncher.app.model.RotationLimits
import com.advancelauncher.app.model.RotationRound
import com.advancelauncher.app.model.RotationState
import com.advancelauncher.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class RotationForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val packages = intent.getStringArrayListExtra(EXTRA_PACKAGES).orEmpty()
                val names = intent.getStringArrayListExtra(EXTRA_NAMES).orEmpty()
                val round1Sec = intent.getIntExtra(EXTRA_ROUND_1_SECONDS, 18)
                    .coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)
                val round2Sec = intent.getIntExtra(EXTRA_ROUND_2_SECONDS, 15)
                    .coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)

                val apps = packages.mapIndexed { index, pkg ->
                    InstalledApp(
                        packageName = pkg,
                        appName = names.getOrNull(index) ?: pkg
                    )
                }.take(RotationLimits.MAX_APPS)

                if (apps.size >= RotationLimits.MIN_APPS) {
                    startRotation(apps, round1Sec, round2Sec)
                }
            }
            ACTION_PAUSE -> pauseRotation()
            ACTION_RESUME -> resumeRotation()
            ACTION_STOP -> stopRotation()
        }
        return START_NOT_STICKY
    }

    private fun startRotation(
        apps: List<InstalledApp>,
        round1Seconds: Int,
        round2Seconds: Int
    ) {
        timerJob?.cancel()
        acquireWakeLock()

        val initialState = RotationState(
            status = ProcessStatus.RUNNING,
            currentRound = RotationRound.ROUND_1,
            currentIndex = 0,
            remainingSeconds = round1Seconds,
            totalRoundDurationSeconds = round1Seconds,
            selectedApps = apps,
            round1DurationSeconds = round1Seconds,
            round2DurationSeconds = round2Seconds,
            completedCycles = 0
        )
        _state.value = initialState

        startForegroundWithNotification(buildNotification(initialState))
        apps.firstOrNull()?.let { launchAppKeepingBackground(it.packageName) }
        launchTickerLoop()
    }

    private fun pauseRotation() {
        val current = _state.value
        if (current.status != ProcessStatus.RUNNING) return
        timerJob?.cancel()
        val paused = current.copy(status = ProcessStatus.PAUSED)
        _state.value = paused
        updateNotification(paused)
    }

    private fun resumeRotation() {
        val current = _state.value
        if (current.status != ProcessStatus.PAUSED) return
        val resumed = current.copy(status = ProcessStatus.RUNNING)
        _state.value = resumed
        updateNotification(resumed)
        resumed.activeApp?.let { launchAppKeepingBackground(it.packageName) }
        launchTickerLoop()
    }

    private fun stopRotation() {
        timerJob?.cancel()
        releaseWakeLock()
        val current = _state.value
        _state.value = current.copy(
            status = ProcessStatus.STOPPED,
            currentRound = RotationRound.ROUND_1,
            currentIndex = 0,
            remainingSeconds = 0,
            totalRoundDurationSeconds = 0
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun launchTickerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                val current = _state.value
                if (current.status != ProcessStatus.RUNNING || current.selectedApps.isEmpty()) {
                    break
                }

                if (current.remainingSeconds > 1) {
                    val ticked = current.copy(remainingSeconds = current.remainingSeconds - 1)
                    _state.value = ticked
                    updateNotification(ticked)
                } else {
                    advanceToNextStep(current)
                }
            }
        }
    }

    private fun advanceToNextStep(current: RotationState) {
        val apps = current.selectedApps
        val nextIdx = current.currentIndex + 1

        if (nextIdx < apps.size) {
            val dur = durationForRound(current.currentRound, current)
            val nextState = current.copy(
                currentIndex = nextIdx,
                remainingSeconds = dur,
                totalRoundDurationSeconds = dur
            )
            _state.value = nextState
            updateNotification(nextState)
            nextState.activeApp?.let { launchAppKeepingBackground(it.packageName) }
            return
        }

        if (current.currentRound == RotationRound.ROUND_1) {
            val round2Dur = current.round2DurationSeconds
            val nextState = current.copy(
                currentRound = RotationRound.ROUND_2,
                currentIndex = 0,
                remainingSeconds = round2Dur,
                totalRoundDurationSeconds = round2Dur
            )
            _state.value = nextState
            updateNotification(nextState)
            nextState.activeApp?.let { launchAppKeepingBackground(it.packageName) }
            return
        }

        // Putaran 2 selesai pada aplikasi terakhir: akhiri proses tanpa kembali ke Putaran 1
        timerJob?.cancel()
        releaseWakeLock()
        _state.value = current.copy(
            status = ProcessStatus.COMPLETED,
            currentRound = RotationRound.ROUND_2,
            currentIndex = 0,
            remainingSeconds = 0,
            totalRoundDurationSeconds = 0,
            completedCycles = current.completedCycles + 1
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun durationForRound(round: RotationRound, state: RotationState): Int {
        return when (round) {
            RotationRound.ROUND_1 -> state.round1DurationSeconds
            RotationRound.ROUND_2 -> state.round2DurationSeconds
        }
    }

    /**
     * Berpindah ke aplikasi berikutnya tanpa menutup paksa aplikasi sebelumnya.
     * Aplikasi sebelumnya tetap tersimpan aktif di background task stack Android.
     */
    private fun launchAppKeepingBackground(packageName: String) {
        val accessibilityService = SwitcherAccessibilityService.instance
        if (accessibilityService != null && accessibilityService.switchToAppKeepingBackground(packageName)) {
            return
        }

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        )
        runCatching { startActivity(launchIntent) }
    }

    private fun startForegroundWithNotification(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: RotationState) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: RotationState): Notification {
        val openDashboardIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, RotationForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, RotationForegroundService::class.java).apply {
                action = if (state.status == ProcessStatus.RUNNING) ACTION_PAUSE else ACTION_RESUME
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val activeName = state.activeApp?.appName ?: "-"
        val nextLabel = state.nextApp?.appName ?: "Selesai (Akhir Putaran 2)"
        val statusText = "${state.currentRound.label} · ${state.status.label} · Sisa ${state.remainingSeconds} dtk"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Bizzare Launcher — $activeName")
            .setContentText(statusText)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$statusText\nBerikutnya: $nextLabel (${state.currentIndex + 1}/${state.selectedApps.size})"
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openDashboardIntent)
            .addAction(
                0,
                if (state.status == ProcessStatus.RUNNING) "PAUSE" else "RESUME",
                toggleIntent
            )
            .addAction(
                0,
                "STOP",
                stopIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Bizzare Launcher Rotation",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menampilkan status Full Cycle Rotation dan tombol STOP"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AdvanceLauncher::RotationLock").apply {
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) {
            runCatching { wakeLock?.release() }
        }
        wakeLock = null
    }

    override fun onDestroy() {
        timerJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.advancelauncher.app.ACTION_START"
        const val ACTION_PAUSE = "com.advancelauncher.app.ACTION_PAUSE"
        const val ACTION_RESUME = "com.advancelauncher.app.ACTION_RESUME"
        const val ACTION_STOP = "com.advancelauncher.app.ACTION_STOP"

        const val EXTRA_PACKAGES = "extra_packages"
        const val EXTRA_NAMES = "extra_names"
        const val EXTRA_ROUND_1_SECONDS = "extra_round_1_seconds"
        const val EXTRA_ROUND_2_SECONDS = "extra_round_2_seconds"

        private const val CHANNEL_ID = "advance_launcher_rotation_channel"
        private const val NOTIFICATION_ID = 4001

        private val _state = MutableStateFlow(RotationState())
        val state: StateFlow<RotationState> = _state.asStateFlow()

        fun start(
            context: Context,
            apps: List<InstalledApp>,
            round1Seconds: Int,
            round2Seconds: Int
        ) {
            val intent = Intent(context, RotationForegroundService::class.java).apply {
                action = ACTION_START
                putStringArrayListExtra(EXTRA_PACKAGES, ArrayList(apps.map { it.packageName }))
                putStringArrayListExtra(EXTRA_NAMES, ArrayList(apps.map { it.appName }))
                putExtra(EXTRA_ROUND_1_SECONDS, round1Seconds)
                putExtra(EXTRA_ROUND_2_SECONDS, round2Seconds)
            }
            context.startForegroundService(intent)
        }

        fun pause(context: Context) {
            context.startService(
                Intent(context, RotationForegroundService::class.java).apply { action = ACTION_PAUSE }
            )
        }

        fun resume(context: Context) {
            context.startService(
                Intent(context, RotationForegroundService::class.java).apply { action = ACTION_RESUME }
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RotationForegroundService::class.java).apply { action = ACTION_STOP }
            )
        }
    }
}
