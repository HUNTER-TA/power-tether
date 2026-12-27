package com.powertether.app.data

import android.content.Context
import android.content.SharedPreferences
import com.powertether.app.domain.AppSettings
import com.powertether.app.domain.DeviceStateSnapshot
import com.powertether.app.domain.EventLogEntry
import com.powertether.app.domain.MediaResumeSnapshot
import com.powertether.app.domain.MediaResumeTrigger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class DeviceProtectedStore(context: Context) {

    private val dpContext: Context = context.createDeviceProtectedStorageContext()
    private val prefs: SharedPreferences =
        dpContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(loadSettings())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    private val _logsFlow = MutableStateFlow(loadLogs())
    val logsFlow: StateFlow<List<EventLogEntry>> = _logsFlow.asStateFlow()

    private val _mediaSnapshotFlow = MutableStateFlow(loadMediaResumeSnapshot())
    val mediaSnapshotFlow: StateFlow<MediaResumeSnapshot?> = _mediaSnapshotFlow.asStateFlow()

    fun getSettings(): AppSettings = _settingsFlow.value

    fun saveSettings(raw: AppSettings) {
        val settings = raw.sanitized()
        prefs.edit()
            .putInt(KEY_DEBOUNCE_SEC, settings.debounceSeconds)
            .putInt(KEY_SUPER_SAVER_SEC, settings.superSaverDelaySeconds)
            .putInt(KEY_SHUTDOWN_SEC, settings.shutdownDelaySeconds)
            .putBoolean(KEY_LOW_BATT_ENABLED, settings.lowBatteryShutdownEnabled)
            .putInt(KEY_LOW_BATT_PERCENT, settings.lowBatteryThresholdPercent)
            .putBoolean(KEY_AUTO_RESUME_PAUSE, settings.autoResumePauseOnCharge)
            .putBoolean(KEY_ENABLE_SCREEN_OFF, settings.enableScreenOff)
            .putBoolean(KEY_ENABLE_MEDIA_PAUSE, settings.enableMediaPause)
            .putBoolean(KEY_ENABLE_BATTERY_SAVER, settings.enableBatterySaver)
            .putBoolean(KEY_ENABLE_AIRPLANE, settings.enableAirplaneMode)
            .putBoolean(KEY_DISABLE_WIFI, settings.disableWifi)
            .putBoolean(KEY_DISABLE_BT, settings.disableBluetooth)
            .putBoolean(KEY_DISABLE_MOBILE_DATA, settings.disableMobileData)
            .putBoolean(KEY_DISABLE_LOCATION, settings.disableLocation)
            .putBoolean(KEY_ENABLE_DEEP_DOZE, settings.enableDeepDoze)
            .putBoolean(KEY_ENABLE_FLIPENDO, settings.enableFlipendoExtremeSaver)
            .putBoolean(KEY_WAKE_ON_CHARGE, settings.wakeScreenOnCharge)
            .putBoolean(KEY_DISMISS_KEYGUARD, settings.dismissKeyguardOnCharge)
            .putBoolean(KEY_AUTO_MEDIA_RESUME, settings.enableAutoMediaResume)
            .putString(KEY_MEDIA_RESUME_PACKAGE, settings.mediaResumePackage)
            .putString(KEY_MEDIA_RESUME_TRIGGER, settings.mediaResumeTrigger.name)
            .putInt(KEY_MEDIA_RESUME_DELAY_SEC, settings.mediaResumeDelaySeconds)
            .putString(KEY_MEDIA_RESUME_FALLBACK, settings.mediaResumeFallbackQuery)
            .apply()
        _settingsFlow.value = settings
    }

    fun saveDeviceSnapshot(snapshot: DeviceStateSnapshot) {
        val json = JSONObject().apply {
            put("airplaneModeOn", snapshot.airplaneModeOn)
            put("wifiOn", snapshot.wifiOn)
            put("bluetoothOn", snapshot.bluetoothOn)
            put("mobileDataOn", snapshot.mobileDataOn)
            put("locationMode", snapshot.locationMode)
            put("lowPowerOn", snapshot.lowPowerOn)
            put("capturedAtWallMs", snapshot.capturedAtWallMs)
        }
        prefs.edit().putString(KEY_DEVICE_SNAPSHOT, json.toString()).commit()
    }

    fun loadDeviceSnapshot(): DeviceStateSnapshot? {
        val raw = prefs.getString(KEY_DEVICE_SNAPSHOT, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            DeviceStateSnapshot(
                airplaneModeOn = json.optBoolean("airplaneModeOn", false),
                wifiOn = json.optBoolean("wifiOn", true),
                bluetoothOn = json.optBoolean("bluetoothOn", false),
                mobileDataOn = json.optBoolean("mobileDataOn", true),
                locationMode = json.optInt("locationMode", 3),
                lowPowerOn = json.optBoolean("lowPowerOn", false),
                capturedAtWallMs = json.optLong("capturedAtWallMs", 0L)
            )
        }.getOrNull()
    }

    fun clearDeviceSnapshot() {
        prefs.edit().remove(KEY_DEVICE_SNAPSHOT).commit()
    }

    @Synchronized
    fun saveMediaResumeSnapshot(rawSnapshot: MediaResumeSnapshot) {
        val cleaned = rawSnapshot.copy(queueTitle = rawSnapshot.effectiveQueueTitle())
        if (!cleaned.hasMeaningfulContent()) return
        val existing = _mediaSnapshotFlow.value
        val snapshot = if (existing != null &&
            existing.packageName == cleaned.packageName &&
            cleaned.title.isBlank() &&
            existing.title.isNotBlank()
        ) {
            existing.copy(
                queueTitle = cleaned.queueTitle.ifBlank { existing.queueTitle },
                mediaUri = cleaned.mediaUri.ifBlank { existing.mediaUri },
                savedAtWallMs = cleaned.savedAtWallMs
            )
        } else {
            cleaned
        }
        if (snapshot.sameContentAs(existing)) return
        val json = JSONObject().apply {
            put("packageName", snapshot.packageName)
            put("title", snapshot.title)
            put("artist", snapshot.artist)
            put("album", snapshot.album)
            put("queueTitle", snapshot.queueTitle)
            put("mediaId", snapshot.mediaId)
            put("mediaUri", snapshot.mediaUri)
            put("savedAtWallMs", snapshot.savedAtWallMs)
        }
        prefs.edit().putString(KEY_MEDIA_RESUME_SNAPSHOT, json.toString()).apply()
        _mediaSnapshotFlow.value = snapshot
    }

    fun loadMediaResumeSnapshot(): MediaResumeSnapshot? {
        val raw = prefs.getString(KEY_MEDIA_RESUME_SNAPSHOT, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            MediaResumeSnapshot(
                packageName = json.optString("packageName", AppSettings.DEFAULT_MEDIA_PACKAGE),
                title = json.optString("title", ""),
                artist = json.optString("artist", ""),
                album = json.optString("album", ""),
                queueTitle = json.optString("queueTitle", ""),
                mediaId = json.optString("mediaId", ""),
                mediaUri = json.optString("mediaUri", ""),
                savedAtWallMs = json.optLong("savedAtWallMs", 0L)
            ).takeIf { it.hasMeaningfulContent() }
        }.getOrNull()
    }

    @Synchronized
    fun clearMediaResumeSnapshot() {
        prefs.edit().remove(KEY_MEDIA_RESUME_SNAPSHOT).apply()
        _mediaSnapshotFlow.value = null
    }

    @Synchronized
    fun appendLog(level: String, message: String, timestampWallMs: Long = System.currentTimeMillis()) {
        val updated = (listOf(EventLogEntry(timestampWallMs, level, message)) + _logsFlow.value)
            .take(MAX_LOG_ENTRIES)
        persistLogs(updated)
        _logsFlow.value = updated
    }

    @Synchronized
    fun clearLogs() {
        prefs.edit().remove(KEY_EVENT_LOGS).apply()
        _logsFlow.value = emptyList()
    }

    private fun loadSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            debounceSeconds = prefs.getInt(KEY_DEBOUNCE_SEC, defaults.debounceSeconds),
            superSaverDelaySeconds = prefs.getInt(
                KEY_SUPER_SAVER_SEC,
                defaults.superSaverDelaySeconds
            ),
            shutdownDelaySeconds = prefs.getInt(KEY_SHUTDOWN_SEC, defaults.shutdownDelaySeconds),
            lowBatteryShutdownEnabled = prefs.getBoolean(
                KEY_LOW_BATT_ENABLED,
                defaults.lowBatteryShutdownEnabled
            ),
            lowBatteryThresholdPercent = prefs.getInt(
                KEY_LOW_BATT_PERCENT,
                defaults.lowBatteryThresholdPercent
            ),
            autoResumePauseOnCharge = prefs.getBoolean(
                KEY_AUTO_RESUME_PAUSE,
                defaults.autoResumePauseOnCharge
            ),
            enableScreenOff = prefs.getBoolean(KEY_ENABLE_SCREEN_OFF, defaults.enableScreenOff),
            enableMediaPause = prefs.getBoolean(KEY_ENABLE_MEDIA_PAUSE, defaults.enableMediaPause),
            enableBatterySaver = prefs.getBoolean(
                KEY_ENABLE_BATTERY_SAVER,
                defaults.enableBatterySaver
            ),
            enableAirplaneMode = prefs.getBoolean(
                KEY_ENABLE_AIRPLANE,
                defaults.enableAirplaneMode
            ),
            disableWifi = prefs.getBoolean(KEY_DISABLE_WIFI, defaults.disableWifi),
            disableBluetooth = prefs.getBoolean(KEY_DISABLE_BT, defaults.disableBluetooth),
            disableMobileData = prefs.getBoolean(
                KEY_DISABLE_MOBILE_DATA,
                defaults.disableMobileData
            ),
            disableLocation = prefs.getBoolean(KEY_DISABLE_LOCATION, defaults.disableLocation),
            enableDeepDoze = prefs.getBoolean(KEY_ENABLE_DEEP_DOZE, defaults.enableDeepDoze),
            enableFlipendoExtremeSaver = prefs.getBoolean(
                KEY_ENABLE_FLIPENDO,
                defaults.enableFlipendoExtremeSaver
            ),
            wakeScreenOnCharge = prefs.getBoolean(KEY_WAKE_ON_CHARGE, defaults.wakeScreenOnCharge),
            dismissKeyguardOnCharge = prefs.getBoolean(
                KEY_DISMISS_KEYGUARD,
                defaults.dismissKeyguardOnCharge
            ),
            enableAutoMediaResume = prefs.getBoolean(
                KEY_AUTO_MEDIA_RESUME,
                defaults.enableAutoMediaResume
            ),
            mediaResumePackage = prefs.getString(
                KEY_MEDIA_RESUME_PACKAGE,
                defaults.mediaResumePackage
            ) ?: defaults.mediaResumePackage,
            mediaResumeTrigger = prefs.getString(
                KEY_MEDIA_RESUME_TRIGGER,
                defaults.mediaResumeTrigger.name
            )?.let { name ->
                runCatching { MediaResumeTrigger.valueOf(name) }.getOrNull()
            } ?: defaults.mediaResumeTrigger,
            mediaResumeDelaySeconds = prefs.getInt(
                KEY_MEDIA_RESUME_DELAY_SEC,
                defaults.mediaResumeDelaySeconds
            ),
            mediaResumeFallbackQuery = prefs.getString(
                KEY_MEDIA_RESUME_FALLBACK,
                defaults.mediaResumeFallbackQuery
            ) ?: defaults.mediaResumeFallbackQuery
        ).sanitized()
    }

    private fun loadLogs(): List<EventLogEntry> {
        val raw = prefs.getString(KEY_EVENT_LOGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        EventLogEntry(
                            timestampWallMs = obj.optLong("ts", 0L),
                            level = obj.optString("level", "INFO"),
                            message = obj.optString("msg", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistLogs(entries: List<EventLogEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("ts", entry.timestampWallMs)
                    put("level", entry.level)
                    put("msg", entry.message)
                }
            )
        }
        prefs.edit().putString(KEY_EVENT_LOGS, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "powertether_dp_prefs"
        private const val MAX_LOG_ENTRIES = 150

        private const val KEY_DEBOUNCE_SEC = "debounce_seconds"
        private const val KEY_SUPER_SAVER_SEC = "super_saver_delay_seconds"
        private const val KEY_SHUTDOWN_SEC = "shutdown_delay_seconds"
        private const val KEY_LOW_BATT_ENABLED = "low_battery_shutdown_enabled"
        private const val KEY_LOW_BATT_PERCENT = "low_battery_threshold_percent"
        private const val KEY_AUTO_RESUME_PAUSE = "auto_resume_pause_on_charge"
        private const val KEY_ENABLE_SCREEN_OFF = "enable_screen_off"
        private const val KEY_ENABLE_MEDIA_PAUSE = "enable_media_pause"
        private const val KEY_ENABLE_BATTERY_SAVER = "enable_battery_saver"
        private const val KEY_ENABLE_AIRPLANE = "enable_airplane_mode"
        private const val KEY_DISABLE_WIFI = "disable_wifi"
        private const val KEY_DISABLE_BT = "disable_bluetooth"
        private const val KEY_DISABLE_MOBILE_DATA = "disable_mobile_data"
        private const val KEY_DISABLE_LOCATION = "disable_location"
        private const val KEY_ENABLE_DEEP_DOZE = "enable_deep_doze"
        private const val KEY_ENABLE_FLIPENDO = "enable_flipendo"
        private const val KEY_WAKE_ON_CHARGE = "wake_screen_on_charge"
        private const val KEY_DISMISS_KEYGUARD = "dismiss_keyguard_on_charge"
        private const val KEY_AUTO_MEDIA_RESUME = "enable_auto_media_resume"
        private const val KEY_MEDIA_RESUME_PACKAGE = "media_resume_package"
        private const val KEY_MEDIA_RESUME_TRIGGER = "media_resume_trigger"
        private const val KEY_MEDIA_RESUME_DELAY_SEC = "media_resume_delay_seconds"
        private const val KEY_MEDIA_RESUME_FALLBACK = "media_resume_fallback_query"
        private const val KEY_DEVICE_SNAPSHOT = "device_state_snapshot"
        private const val KEY_MEDIA_RESUME_SNAPSHOT = "media_resume_snapshot"
        private const val KEY_EVENT_LOGS = "event_logs"
    }
}
