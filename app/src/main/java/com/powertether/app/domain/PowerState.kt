package com.powertether.app.domain

enum class PowerPhase {
    CHARGING,
    DEBOUNCING,
    WAITING_SUPER_SAVER,
    SUPER_SAVER,
    SHUTTING_DOWN,
    PAUSED
}

enum class ChargeSource {
    NONE,
    USB,
    AC,
    WIRELESS,
    DOCK,
    UNKNOWN
}

data class BatteryInfo(
    val isCharging: Boolean = false,
    val chargeSource: ChargeSource = ChargeSource.NONE,
    val batteryPercent: Int = -1,
    val temperatureCelsius: Float = 0f,
    val voltageMv: Int = 0
)

data class PowerState(
    val phase: PowerPhase = PowerPhase.CHARGING,
    val battery: BatteryInfo = BatteryInfo(),
    val scheduledDeadlineElapsedMs: Long? = null,
    val scheduledDeadlineWallMs: Long? = null,
    val lastTransitionReason: String = "初期化待機中",
    val superSaverApplied: Boolean = false
)

data class DeviceStateSnapshot(
    val airplaneModeOn: Boolean,
    val wifiOn: Boolean,
    val bluetoothOn: Boolean,
    val mobileDataOn: Boolean,
    val locationMode: Int,
    val lowPowerOn: Boolean,
    val capturedAtWallMs: Long
)

data class EventLogEntry(
    val timestampWallMs: Long,
    val level: String,
    val message: String
)
