package com.powertether.app.domain

data class AppSettings(
    val debounceSeconds: Int = 10,
    val superSaverDelaySeconds: Int = 300,
    val shutdownDelaySeconds: Int = 1800,
    val lowBatteryShutdownEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Int = 15,
    val autoResumePauseOnCharge: Boolean = true,
    // Super Saver individual controls
    val enableScreenOff: Boolean = true,
    val enableMediaPause: Boolean = true,
    val enableBatterySaver: Boolean = true,
    val enableAirplaneMode: Boolean = true,
    val disableWifi: Boolean = true,
    val disableBluetooth: Boolean = true,
    val disableMobileData: Boolean = true,
    val disableLocation: Boolean = true,
    val enableDeepDoze: Boolean = true,
    val enableFlipendoExtremeSaver: Boolean = false,
    // Wake / restore controls on power reconnect
    val wakeScreenOnCharge: Boolean = true,
    val dismissKeyguardOnCharge: Boolean = false
) {
    fun sanitized(): AppSettings = copy(
        debounceSeconds = debounceSeconds.coerceIn(MIN_DEBOUNCE_SECONDS, MAX_DEBOUNCE_SECONDS),
        superSaverDelaySeconds = superSaverDelaySeconds.coerceIn(
            MIN_SUPER_SAVER_DELAY_SECONDS,
            MAX_SUPER_SAVER_DELAY_SECONDS
        ),
        shutdownDelaySeconds = shutdownDelaySeconds.coerceIn(
            MIN_SHUTDOWN_DELAY_SECONDS,
            MAX_SHUTDOWN_DELAY_SECONDS
        ),
        lowBatteryThresholdPercent = lowBatteryThresholdPercent.coerceIn(
            MIN_LOW_BATTERY_PERCENT,
            MAX_LOW_BATTERY_PERCENT
        )
    )

    companion object {
        const val MIN_DEBOUNCE_SECONDS = 0
        const val MAX_DEBOUNCE_SECONDS = 120

        const val MIN_SUPER_SAVER_DELAY_SECONDS = 10
        const val MAX_SUPER_SAVER_DELAY_SECONDS = 7200

        const val MIN_SHUTDOWN_DELAY_SECONDS = 30
        const val MAX_SHUTDOWN_DELAY_SECONDS = 86400

        const val MIN_LOW_BATTERY_PERCENT = 1
        const val MAX_LOW_BATTERY_PERCENT = 100
    }
}
