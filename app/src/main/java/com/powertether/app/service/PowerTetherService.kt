package com.powertether.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.powertether.app.PowerTetherApp
import com.powertether.app.R
import com.powertether.app.data.DeviceProtectedStore
import com.powertether.app.domain.MediaResumeTrigger
import com.powertether.app.domain.PowerEffect
import com.powertether.app.domain.PowerEvent
import com.powertether.app.domain.PowerPhase
import com.powertether.app.domain.PowerState
import com.powertether.app.domain.PowerStateMachine
import com.powertether.app.root.RootPowerController
import com.powertether.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PowerTetherService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMutex = Mutex()
    private val stateMachine = PowerStateMachine()

    private lateinit var store: DeviceProtectedStore
    private lateinit var rootController: RootPowerController
    private lateinit var alarmScheduler: AlarmScheduler
    private lateinit var mediaResumeController: MediaAutoResumeController
    private lateinit var displayManager: DisplayManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var powerManager: PowerManager

    private val mainHandler = Handler(Looper.getMainLooper())
    private var initialized = false
    private var currentState: PowerState = PowerState()
    private var mediaResumeJob: Job? = null
    private var resumedForCurrentAndroidAutoSession = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            handleAndroidAutoConnectionState(
                connected = mediaResumeController.isAndroidAutoConnected(),
                reason = "Android Auto接続検知 (仮想ディスプレイ)"
            )
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (!mediaResumeController.isAndroidAutoConnected()) {
                handleAndroidAutoConnectionState(
                    connected = false,
                    reason = "Android Auto切断 (仮想ディスプレイ終了)"
                )
            }
        }

        override fun onDisplayChanged(displayId: Int) {
            // No-op
        }
    }

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                MediaAutoResumeController.ACTION_CAR_CONNECTION_UPDATED -> {
                    val connected = mediaResumeController.isAndroidAutoConnected()
                    handleAndroidAutoConnectionState(
                        connected = connected,
                        reason = "Android Auto接続検知 (CarConnection)"
                    )
                }

                UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> {
                    if (mediaResumeController.isAndroidAutoConnected()) {
                        handleAndroidAutoConnectionState(
                            connected = true,
                            reason = "Android Auto接続検知 (USB)"
                        )
                    }
                }

                UsbManager.ACTION_USB_ACCESSORY_DETACHED -> {
                    if (!mediaResumeController.isAndroidAutoConnected()) {
                        handleAndroidAutoConnectionState(
                            connected = false,
                            reason = "USBアクセサリ切断"
                        )
                    }
                }

                UiModeManager.ACTION_ENTER_CAR_MODE -> {
                    handleAndroidAutoConnectionState(
                        connected = true,
                        reason = "Android Auto接続検知 (CarMode)"
                    )
                }

                UiModeManager.ACTION_EXIT_CAR_MODE -> {
                    if (!mediaResumeController.isAndroidAutoConnected()) {
                        handleAndroidAutoConnectionState(
                            connected = false,
                            reason = "CarMode終了"
                        )
                    }
                }

                Intent.ACTION_USER_UNLOCKED -> {
                    if (currentState.battery.isCharging) {
                        scheduleMediaResumeIfEligible(
                            reason = "ロック解除後起動",
                            isCarModeEvent = mediaResumeController.isAndroidAutoConnected()
                        )
                    }
                }
            }
        }
    }

    private val powerBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val battery = when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> BatteryInfoParser.parse(intent)
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                    BatteryInfoParser.readCurrent(context)
                }
                else -> return
            }
            dispatchEvent(
                PowerEvent.BatteryUpdated(
                    battery = battery,
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    nowWallMs = System.currentTimeMillis()
                )
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as PowerTetherApp
        store = app.store
        rootController = app.rootController
        alarmScheduler = AlarmScheduler(this)
        mediaResumeController = MediaAutoResumeController(this, store, rootController)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        ensureNotificationChannel()
        startForegroundCompat(buildNotification(currentState))
        PowerRuntimeBus.setServiceRunning(true)

        displayManager.registerDisplayListener(displayListener, mainHandler)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            powerBroadcastReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val systemFilter = IntentFilter().apply {
            addAction(MediaAutoResumeController.ACTION_CAR_CONNECTION_UPDATED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
            addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
            addAction(Intent.ACTION_USER_UNLOCKED)
        }
        ContextCompat.registerReceiver(
            this,
            systemEventReceiver,
            systemFilter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()

        when (action) {
            ACTION_START -> {
                if (!initialized) {
                    initialized = true
                    val battery = BatteryInfoParser.readCurrent(this)
                    val hasSnapshot = store.loadDeviceSnapshot() != null
                    dispatchEvent(
                        PowerEvent.ServiceStarted(
                            battery = battery,
                            hadPersistedSnapshot = hasSnapshot,
                            nowElapsedMs = nowElapsed,
                            nowWallMs = nowWall
                        )
                    )
                } else {
                    val battery = BatteryInfoParser.readCurrent(this)
                    dispatchEvent(PowerEvent.BatteryUpdated(battery, nowElapsed, nowWall))
                }
            }

            ACTION_BOOT_COMPLETED -> {
                val battery = BatteryInfoParser.readCurrent(this)
                if (!initialized) {
                    initialized = true
                    val hasSnapshot = store.loadDeviceSnapshot() != null
                    dispatchEvent(
                        PowerEvent.ServiceStarted(
                            battery = battery,
                            hadPersistedSnapshot = hasSnapshot,
                            nowElapsedMs = nowElapsed,
                            nowWallMs = nowWall
                        )
                    )
                } else {
                    dispatchEvent(PowerEvent.BatteryUpdated(battery, nowElapsed, nowWall))
                }
                if (battery.isCharging) {
                    scheduleMediaResumeIfEligible(
                        reason = "端末起動完了",
                        isCarModeEvent = mediaResumeController.isAndroidAutoConnected()
                    )
                }
            }

            ACTION_ANDROID_AUTO_CHECK -> {
                val triggerSource = intent?.getStringExtra(EXTRA_TRIGGER_SOURCE) ?: "状態変化"
                handleAndroidAutoConnectionState(
                    connected = mediaResumeController.isAndroidAutoConnected(),
                    reason = "Android Auto接続検知 ($triggerSource)"
                )
            }

            ACTION_TIMER_EXPIRED -> {
                val phaseName = intent?.getStringExtra(EXTRA_EXPECTED_PHASE)
                val expectedPhase = phaseName?.let { runCatching { PowerPhase.valueOf(it) }.getOrNull() }
                if (expectedPhase != null) {
                    if (!initialized) {
                        initialized = true
                    }
                    dispatchEvent(PowerEvent.TimerExpired(expectedPhase, nowElapsed, nowWall))
                }
            }

            ACTION_PAUSE -> {
                dispatchEvent(PowerEvent.PauseRequested(nowElapsed, nowWall))
            }

            ACTION_RESUME -> {
                dispatchEvent(PowerEvent.ResumeRequested(nowElapsed, nowWall))
            }

            ACTION_SETTINGS_CHANGED -> {
                dispatchEvent(PowerEvent.SettingsUpdated(nowElapsed, nowWall))
            }

            ACTION_TEST_ENTER_SUPER_SAVER -> {
                runManualSuperSaverTest(enter = true)
            }

            ACTION_TEST_EXIT_SUPER_SAVER -> {
                runManualSuperSaverTest(enter = false)
            }

            ACTION_TEST_MEDIA_RESUME -> {
                runManualMediaResumeTest()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        mediaResumeJob?.cancel()
        runCatching { displayManager.unregisterDisplayListener(displayListener) }
        runCatching { unregisterReceiver(powerBroadcastReceiver) }
        runCatching { unregisterReceiver(systemEventReceiver) }
        alarmScheduler.cancel()
        PowerRuntimeBus.setServiceRunning(false)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dispatchEvent(event: PowerEvent) {
        scope.launch {
            withPartialWakeLock("PowerTether:Transition") {
                stateMutex.withLock {
                    val settings = store.getSettings()
                    val result = stateMachine.reduce(currentState, event, settings)
                    currentState = result.nextState
                    PowerRuntimeBus.updateState(currentState)
                    updateNotification(currentState)
                    executeEffects(result.effects)
                }
            }
        }
    }

    private suspend fun executeEffects(effects: List<PowerEffect>) {
        val settings = store.getSettings()
        for (effect in effects) {
            when (effect) {
                is PowerEffect.ScheduleAlarm -> {
                    alarmScheduler.schedule(effect.triggerAtElapsedMs, effect.expectedPhase)
                }

                is PowerEffect.CancelAlarm -> {
                    alarmScheduler.cancel()
                }

                is PowerEffect.EnterSuperSaver -> {
                    mediaResumeJob?.cancel()
                    resumedForCurrentAndroidAutoSession = false
                    mediaResumeController.captureActiveMediaSnapshot(settings)
                    val snapshot = rootController.captureDeviceSnapshot(System.currentTimeMillis())
                    store.saveDeviceSnapshot(snapshot)
                    val notes = rootController.enterSuperSaver(settings)
                    store.appendLog("INFO", "超省電力適用: ${notes.joinToString(", ")}")
                }

                is PowerEffect.ExitSuperSaver -> {
                    val snapshot = store.loadDeviceSnapshot()
                    val notes = rootController.exitSuperSaver(
                        settings = settings,
                        snapshot = snapshot,
                        wakeScreen = effect.wakeScreen
                    )
                    store.clearDeviceSnapshot()
                    store.appendLog("INFO", "通常状態へ復元: ${notes.joinToString(", ")}")
                    if (effect.wakeScreen) {
                        scheduleMediaResumeIfEligible(
                            reason = "超省電力から給電復帰",
                            isCarModeEvent = mediaResumeController.isAndroidAutoConnected()
                        )
                    }
                }

                is PowerEffect.ExecuteShutdown -> {
                    mediaResumeJob?.cancel()
                    resumedForCurrentAndroidAutoSession = false
                    mediaResumeController.captureActiveMediaSnapshot(settings)
                    val snapshot = store.loadDeviceSnapshot()
                    store.appendLog("WARN", "シャットダウン開始 (${effect.reason})")
                    val notes = rootController.executeShutdown(settings, snapshot)
                    store.clearDeviceSnapshot()
                    store.appendLog("WARN", "シャットダウン実行結果: ${notes.joinToString(", ")}")
                }

                is PowerEffect.LogMessage -> {
                    store.appendLog(effect.level, effect.message)
                }
            }
        }
    }

    private fun runManualSuperSaverTest(enter: Boolean) {
        scope.launch {
            withPartialWakeLock("PowerTether:ManualTest") {
                stateMutex.withLock {
                    val settings = store.getSettings()
                    if (enter) {
                        val snapshot = rootController.captureDeviceSnapshot(System.currentTimeMillis())
                        store.saveDeviceSnapshot(snapshot)
                        val notes = rootController.enterSuperSaver(settings)
                        store.appendLog("INFO", "[テスト] 超省電力適用: ${notes.joinToString(", ")}")
                    } else {
                        val snapshot = store.loadDeviceSnapshot()
                        val notes = rootController.exitSuperSaver(
                            settings = settings,
                            snapshot = snapshot,
                            wakeScreen = true
                        )
                        store.clearDeviceSnapshot()
                        store.appendLog("INFO", "[テスト] 状態復元: ${notes.joinToString(", ")}")
                    }
                }
            }
        }
    }

    private fun handleAndroidAutoConnectionState(connected: Boolean, reason: String) {
        if (!connected) {
            resumedForCurrentAndroidAutoSession = false
            return
        }
        if (resumedForCurrentAndroidAutoSession) return
        scheduleMediaResumeIfEligible(reason = reason, isCarModeEvent = true)
    }

    private fun scheduleMediaResumeIfEligible(reason: String, isCarModeEvent: Boolean) {
        val settings = store.getSettings()
        if (!settings.enableAutoMediaResume) return
        if (settings.mediaResumeTrigger == MediaResumeTrigger.ANDROID_AUTO_ONLY && !isCarModeEvent) {
            return
        }
        if (isCarModeEvent) {
            resumedForCurrentAndroidAutoSession = true
        }
        mediaResumeJob?.cancel()
        mediaResumeJob = scope.launch {
            withPartialWakeLock("PowerTether:MediaResume", MEDIA_RESUME_WAKE_LOCK_TIMEOUT_MS) {
                mediaResumeController.attemptAutoResume(
                    reason = reason,
                    ignoreInitialDelay = false
                )
            }
        }
    }

    private fun runManualMediaResumeTest() {
        mediaResumeJob?.cancel()
        mediaResumeJob = scope.launch {
            withPartialWakeLock("PowerTether:MediaResumeTest", MEDIA_RESUME_WAKE_LOCK_TIMEOUT_MS) {
                mediaResumeController.attemptAutoResume(
                    reason = "手動テスト",
                    ignoreInitialDelay = true
                )
            }
        }
    }

    private suspend inline fun withPartialWakeLock(
        tag: String,
        timeoutMs: Long = WAKE_LOCK_TIMEOUT_MS,
        block: suspend () -> Unit
    ) {
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
        }
        try {
            wakeLock.acquire(timeoutMs)
            block()
        } finally {
            if (wakeLock.isHeld) {
                runCatching { wakeLock.release() }
            }
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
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

    private fun updateNotification(state: PowerState) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: PowerState): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1001,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val deadlineText = state.scheduledDeadlineWallMs?.let { timeFormat.format(Date(it)) }

        val title = when (state.phase) {
            PowerPhase.CHARGING -> "PowerTether: 給電中（通常稼働）"
            PowerPhase.DEBOUNCING -> "PowerTether: 給電断・チャタリング確認中"
            PowerPhase.WAITING_SUPER_SAVER -> "PowerTether: 超省電力モード待機中"
            PowerPhase.SUPER_SAVER -> "PowerTether: 超省電力モード稼働中"
            PowerPhase.SHUTTING_DOWN -> "PowerTether: シャットダウン実行中"
            PowerPhase.PAUSED -> "PowerTether: 一時停止中（タイマー無効）"
        }

        val batteryText = if (state.battery.batteryPercent >= 0) {
            "電池 ${state.battery.batteryPercent}%"
        } else {
            "電池 --%"
        }

        val contentText = when (state.phase) {
            PowerPhase.CHARGING -> "$batteryText / 外部給電を監視中"
            PowerPhase.DEBOUNCING -> "$batteryText / 瞬断確認 (${deadlineText ?: "--"} まで)"
            PowerPhase.WAITING_SUPER_SAVER -> "$batteryText / ${deadlineText ?: "--"} に超省電力へ移行"
            PowerPhase.SUPER_SAVER -> "$batteryText / ${deadlineText ?: "--"} にシャットダウン予定"
            PowerPhase.SHUTTING_DOWN -> "状態を復元して電源を切っています..."
            PowerPhase.PAUSED -> "$batteryText / 緊急一時停止中（シャットダウン無効）"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_power_tether)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (state.phase == PowerPhase.PAUSED) {
            val resumePending = serviceActionPendingIntent(ACTION_RESUME, 2001)
            builder.addAction(0, "監視再開", resumePending)
        } else if (state.phase != PowerPhase.SHUTTING_DOWN) {
            val pausePending = serviceActionPendingIntent(ACTION_PAUSE, 2002)
            builder.addAction(0, "緊急一時停止", pausePending)
        }

        return builder.build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PowerTetherService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val CHANNEL_ID = "powertether_monitor"
        private const val NOTIFICATION_ID = 7001
        private const val WAKE_LOCK_TIMEOUT_MS = 20_000L
        private const val MEDIA_RESUME_WAKE_LOCK_TIMEOUT_MS = 90_000L

        const val ACTION_START = "com.powertether.app.action.START"
        const val ACTION_BOOT_COMPLETED = "com.powertether.app.action.BOOT_COMPLETED"
        const val ACTION_ANDROID_AUTO_CHECK = "com.powertether.app.action.ANDROID_AUTO_CHECK"
        const val ACTION_TIMER_EXPIRED = "com.powertether.app.action.TIMER_EXPIRED"
        const val ACTION_PAUSE = "com.powertether.app.action.PAUSE"
        const val ACTION_RESUME = "com.powertether.app.action.RESUME"
        const val ACTION_SETTINGS_CHANGED = "com.powertether.app.action.SETTINGS_CHANGED"
        const val ACTION_TEST_ENTER_SUPER_SAVER = "com.powertether.app.action.TEST_ENTER_SUPER_SAVER"
        const val ACTION_TEST_EXIT_SUPER_SAVER = "com.powertether.app.action.TEST_EXIT_SUPER_SAVER"
        const val ACTION_TEST_MEDIA_RESUME = "com.powertether.app.action.TEST_MEDIA_RESUME"
        const val EXTRA_EXPECTED_PHASE = "expected_phase"
        const val EXTRA_TRIGGER_SOURCE = "trigger_source"

        fun start(context: Context) {
            sendAction(context, ACTION_START)
        }

        fun notifyBootCompleted(context: Context) {
            sendAction(context, ACTION_BOOT_COMPLETED)
        }

        fun notifyAndroidAutoCheckRequested(context: Context, source: String) {
            val intent = Intent(context, PowerTetherService::class.java).apply {
                action = ACTION_ANDROID_AUTO_CHECK
                putExtra(EXTRA_TRIGGER_SOURCE, source)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, PowerTetherService::class.java).apply {
                this.action = action
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
