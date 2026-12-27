package com.powertether.app.root

import com.powertether.app.domain.AppSettings
import com.powertether.app.domain.DeviceStateSnapshot

data class DiagnosticStatus(
    val rootAvailable: Boolean,
    val deviceModel: String,
    val bootMode: String,
    val dozeWhitelisted: Boolean,
    val notificationListenerEnabled: Boolean = false,
    val mediaAppDozeWhitelisted: Boolean = false
)

class RootPowerController(
    private val shell: RootShell
) {

    suspend fun captureDeviceSnapshot(nowWallMs: Long): DeviceStateSnapshot {
        val airplane = queryIntSetting("global", "airplane_mode_on", defaultValue = 0) == 1
        val wifi = queryIntSetting("global", "wifi_on", defaultValue = 1) != 0
        val bluetooth = queryIntSetting("global", "bluetooth_on", defaultValue = 0) != 0
        val mobileData = queryIntSetting("global", "mobile_data", defaultValue = 1) != 0
        val locationMode = queryIntSetting("secure", "location_mode", defaultValue = 3)
        val lowPower = queryIntSetting("global", "low_power", defaultValue = 0) == 1

        return DeviceStateSnapshot(
            airplaneModeOn = airplane,
            wifiOn = wifi,
            bluetoothOn = bluetooth,
            mobileDataOn = mobileData,
            locationMode = locationMode,
            lowPowerOn = lowPower,
            capturedAtWallMs = nowWallMs
        )
    }

    suspend fun enterSuperSaver(settings: AppSettings): List<String> {
        val notes = mutableListOf<String>()

        if (settings.enableMediaPause) {
            runAndRecord("input keyevent KEYCODE_MEDIA_PAUSE", "メディア停止", notes)
        }

        if (settings.enableBatterySaver) {
            runAndRecord("settings put global low_power 1", "バッテリーセーバーON", notes)
        }

        if (settings.enableFlipendoExtremeSaver) {
            toggleFlipendo(aggressive = true, notes = notes)
        }

        if (settings.enableAirplaneMode) {
            setAirplaneMode(enabled = true, notes = notes)
        } else {
            if (settings.disableWifi) {
                runAndRecord("svc wifi disable", "Wi-Fi OFF", notes)
            }
            if (settings.disableBluetooth) {
                runAndRecord("svc bluetooth disable", "Bluetooth OFF", notes)
            }
            if (settings.disableMobileData) {
                runAndRecord("svc data disable", "モバイルデータOFF", notes)
            }
            if (settings.disableLocation) {
                runAndRecord("settings put secure location_mode 0", "位置情報OFF", notes)
            }
        }

        if (settings.enableScreenOff) {
            runAndRecord("input keyevent KEYCODE_SLEEP", "画面消灯", notes)
        }

        if (settings.enableDeepDoze) {
            runAndRecord("dumpsys deviceidle force-idle", "Deep Doze強制", notes)
        }

        return notes
    }

    suspend fun exitSuperSaver(
        settings: AppSettings,
        snapshot: DeviceStateSnapshot?,
        wakeScreen: Boolean
    ): List<String> {
        val notes = mutableListOf<String>()

        // Always lift forced Doze first so subsequent system services react immediately
        runAndRecord("dumpsys deviceidle unforce", "Deep Doze解除", notes)

        if (snapshot == null || !snapshot.airplaneModeOn) {
            setAirplaneMode(enabled = false, notes = notes)
        }

        if (snapshot != null) {
            if (snapshot.wifiOn) {
                runAndRecord("svc wifi enable", "Wi-Fi復元", notes)
            }
            if (snapshot.bluetoothOn) {
                runAndRecord("svc bluetooth enable", "Bluetooth復元", notes)
            }
            if (snapshot.mobileDataOn) {
                runAndRecord("svc data enable", "モバイルデータ復元", notes)
            }
            if (snapshot.locationMode > 0) {
                runAndRecord(
                    "settings put secure location_mode ${snapshot.locationMode}",
                    "位置情報復元",
                    notes
                )
            }
        }

        if (snapshot == null || !snapshot.lowPowerOn) {
            runAndRecord("settings put global low_power 0", "バッテリーセーバー解除", notes)
        }

        if (settings.enableFlipendoExtremeSaver) {
            toggleFlipendo(aggressive = false, notes = notes)
        }

        if (wakeScreen) {
            runAndRecord("input keyevent KEYCODE_WAKEUP", "画面点灯", notes)
            if (settings.dismissKeyguardOnCharge) {
                runAndRecord("wm dismiss-keyguard", "キーガード解除", notes)
            }
        }

        return notes
    }

    suspend fun executeShutdown(
        settings: AppSettings,
        snapshot: DeviceStateSnapshot?
    ): List<String> {
        val notes = mutableListOf<String>()

        // Critical safety: restore radios & battery saver before powering off so next boot is clean
        if (snapshot != null) {
            notes += exitSuperSaver(
                settings = settings,
                snapshot = snapshot,
                wakeScreen = false
            )
        }

        val primary = shell.exec("svc power shutdown")
        if (primary.isSuccess) {
            notes += "シャットダウン要求送信 (svc power shutdown)"
            return notes
        }

        val fallback1 = shell.exec("setprop sys.powerctl shutdown")
        if (fallback1.isSuccess) {
            notes += "シャットダウン要求送信 (sys.powerctl)"
            return notes
        }

        val fallback2 = shell.exec("reboot -p")
        if (fallback2.isSuccess) {
            notes += "シャットダウン要求送信 (reboot -p)"
        } else {
            notes += "シャットダウン失敗: ${fallback2.stderr.ifBlank { primary.stderr }}"
        }
        return notes
    }

    suspend fun grantSystemExemptions(
        packageName: String,
        mediaPackageName: String = AppSettings.DEFAULT_MEDIA_PACKAGE,
        notificationListenerComponent: String? = null
    ): List<String> {
        val notes = mutableListOf<String>()
        runAndRecord("dumpsys deviceidle whitelist +$packageName", "Dozeホワイトリスト登録", notes)
        runAndRecord(
            "appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "Exact Alarm許可",
            notes
        )
        runAndRecord(
            "appops set $packageName RUN_ANY_IN_BACKGROUND allow",
            "バックグラウンド実行許可",
            notes
        )
        if (!notificationListenerComponent.isNullOrBlank()) {
            runAndRecord(
                "cmd notification allow_listener $notificationListenerComponent",
                "メディア監視リスナー許可",
                notes
            )
        }
        val cleanMediaPkg = mediaPackageName.trim()
        if (cleanMediaPkg.isNotEmpty() && cleanMediaPkg != packageName) {
            runAndRecord(
                "dumpsys deviceidle whitelist +$cleanMediaPkg",
                "音楽アプリDoze除外 ($cleanMediaPkg)",
                notes
            )
            runAndRecord(
                "appops set $cleanMediaPkg RUN_ANY_IN_BACKGROUND allow",
                "音楽アプリBG実行許可",
                notes
            )
        }
        return notes
    }

    suspend fun launchAppInBackgroundOrForeground(packageName: String): Boolean {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return false
        val result = shell.exec(
            "monkey -p $cleanPkg -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1"
        )
        return result.isSuccess
    }

    suspend fun checkDiagnostics(
        packageName: String,
        mediaPackageName: String = AppSettings.DEFAULT_MEDIA_PACKAGE,
        notificationListenerComponent: String? = null
    ): DiagnosticStatus {
        val rootOk = shell.isRootAvailable()
        if (!rootOk) {
            return DiagnosticStatus(
                rootAvailable = false,
                deviceModel = "不明 (Root未承認)",
                bootMode = "不明",
                dozeWhitelisted = false,
                notificationListenerEnabled = false,
                mediaAppDozeWhitelisted = false
            )
        }
        val model = shell.exec("getprop ro.product.model").stdout.ifBlank { "不明" }
        val bootMode = shell.exec("getprop ro.bootmode").stdout.ifBlank { "normal" }
        val whitelist = shell.exec("dumpsys deviceidle whitelist").stdout
        val listeners = shell.exec("settings get secure enabled_notification_listeners").stdout
        val listenerEnabled = if (notificationListenerComponent.isNullOrBlank()) {
            false
        } else {
            listeners.contains(notificationListenerComponent) ||
                listeners.contains(notificationListenerComponent.replace("$packageName/", "$packageName/."))
        }
        val cleanMediaPkg = mediaPackageName.trim()
        return DiagnosticStatus(
            rootAvailable = true,
            deviceModel = model,
            bootMode = bootMode,
            dozeWhitelisted = whitelist.contains(packageName),
            notificationListenerEnabled = listenerEnabled,
            mediaAppDozeWhitelisted = cleanMediaPkg.isNotEmpty() && whitelist.contains(cleanMediaPkg)
        )
    }

    private suspend fun setAirplaneMode(enabled: Boolean, notes: MutableList<String>) {
        val arg = if (enabled) "enable" else "disable"
        val label = if (enabled) "機内モードON" else "機内モードOFF"
        val primary = shell.exec("cmd connectivity airplane-mode $arg")
        if (primary.isSuccess) {
            notes += label
            return
        }
        val intVal = if (enabled) 1 else 0
        val boolVal = if (enabled) "true" else "false"
        runAndRecord(
            "settings put global airplane_mode_on $intVal && " +
                "am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $boolVal",
            "$label (フォールバック)",
            notes
        )
    }

    private suspend fun toggleFlipendo(aggressive: Boolean, notes: MutableList<String>) {
        val xml = "/data/user_de/0/com.google.android.flipendo/shared_prefs/settings_preferences.xml"
        val cmd = if (aggressive) {
            "if [ -f \"$xml\" ]; then " +
                "sed -i 's/name=\"savings_mode_mild_key\" value=\"true\"/name=\"savings_mode_mild_key\" value=\"false\"/' \"$xml\" && " +
                "sed -i 's/name=\"savings_mode_aggressive_key\" value=\"false\"/name=\"savings_mode_aggressive_key\" value=\"true\"/' \"$xml\" && " +
                "am force-stop com.google.android.flipendo; fi"
        } else {
            "if [ -f \"$xml\" ]; then " +
                "sed -i 's/name=\"savings_mode_mild_key\" value=\"false\"/name=\"savings_mode_mild_key\" value=\"true\"/' \"$xml\" && " +
                "sed -i 's/name=\"savings_mode_aggressive_key\" value=\"true\"/name=\"savings_mode_aggressive_key\" value=\"false\"/' \"$xml\" && " +
                "am force-stop com.google.android.flipendo; fi"
        }
        val label = if (aggressive) "Flipendoスーパー省電力ON" else "Flipendoスーパー省電力OFF"
        runAndRecord(cmd, label, notes)
    }

    private suspend fun queryIntSetting(namespace: String, key: String, defaultValue: Int): Int {
        val result = shell.exec("settings get $namespace $key")
        if (!result.isSuccess) return defaultValue
        return result.stdout.trim().toIntOrNull() ?: defaultValue
    }

    private suspend fun runAndRecord(
        command: String,
        label: String,
        notes: MutableList<String>
    ) {
        val result = shell.exec(command)
        if (result.isSuccess) {
            notes += label
        } else {
            val detail = result.stderr.ifBlank { "exit=${result.exitCode}" }
            notes += "$label 失敗 ($detail)"
        }
    }
}
