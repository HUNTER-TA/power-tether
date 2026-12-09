package com.powertether.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerStateMachineTest {

    private val machine = PowerStateMachine()
    private val defaultSettings = AppSettings(
        debounceSeconds = 10,
        superSaverDelaySeconds = 300,
        shutdownDelaySeconds = 1800,
        lowBatteryShutdownEnabled = true,
        lowBatteryThresholdPercent = 15,
        autoResumePauseOnCharge = true,
        wakeScreenOnCharge = true
    )

    private fun chargingBattery(percent: Int = 80) = BatteryInfo(
        isCharging = true,
        chargeSource = ChargeSource.USB,
        batteryPercent = percent,
        temperatureCelsius = 30.0f,
        voltageMv = 4200
    )

    private fun unpluggedBattery(percent: Int = 80) = BatteryInfo(
        isCharging = false,
        chargeSource = ChargeSource.NONE,
        batteryPercent = percent,
        temperatureCelsius = 29.0f,
        voltageMv = 4000
    )

    @Test
    fun `starts in CHARGING when plugged in`() {
        val result = machine.reduce(
            current = PowerState(),
            event = PowerEvent.ServiceStarted(
                battery = chargingBattery(),
                hadPersistedSnapshot = false,
                nowElapsedMs = 1_000L,
                nowWallMs = 100_000L
            ),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.CHARGING, result.nextState.phase)
        assertNull(result.nextState.scheduledDeadlineElapsedMs)
        assertTrue(result.effects.any { it is PowerEffect.CancelAlarm })
        assertFalse(result.effects.any { it is PowerEffect.ExitSuperSaver })
    }

    @Test
    fun `recovers persisted snapshot on boot`() {
        val result = machine.reduce(
            current = PowerState(),
            event = PowerEvent.ServiceStarted(
                battery = chargingBattery(),
                hadPersistedSnapshot = true,
                nowElapsedMs = 1_000L,
                nowWallMs = 100_000L
            ),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.CHARGING, result.nextState.phase)
        assertTrue(result.effects.contains(PowerEffect.ExitSuperSaver(wakeScreen = true)))
    }

    @Test
    fun `starts debouncing when booted unplugged`() {
        val result = machine.reduce(
            current = PowerState(),
            event = PowerEvent.ServiceStarted(
                battery = unpluggedBattery(),
                hadPersistedSnapshot = false,
                nowElapsedMs = 5_000L,
                nowWallMs = 500_000L
            ),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.DEBOUNCING, result.nextState.phase)
        assertEquals(15_000L, result.nextState.scheduledDeadlineElapsedMs)
        assertTrue(
            result.effects.contains(
                PowerEffect.ScheduleAlarm(15_000L, PowerPhase.DEBOUNCING)
            )
        )
    }

    @Test
    fun `debounce cancels cleanly when power returns quickly`() {
        val charging = PowerState(phase = PowerPhase.CHARGING, battery = chargingBattery())
        val debouncing = machine.reduce(
            current = charging,
            event = PowerEvent.BatteryUpdated(unpluggedBattery(), 10_000L, 1_000_000L),
            rawSettings = defaultSettings
        )
        assertEquals(PowerPhase.DEBOUNCING, debouncing.nextState.phase)

        val reconnected = machine.reduce(
            current = debouncing.nextState,
            event = PowerEvent.BatteryUpdated(chargingBattery(), 14_000L, 1_004_000L),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.CHARGING, reconnected.nextState.phase)
        assertTrue(reconnected.effects.contains(PowerEffect.CancelAlarm))
        assertFalse(reconnected.effects.any { it is PowerEffect.ExitSuperSaver })
    }

    @Test
    fun `full lifecycle from charging to super saver to shutdown`() {
        val s0 = PowerState(phase = PowerPhase.CHARGING, battery = chargingBattery())

        // 1. Unplugged -> DEBOUNCING
        val r1 = machine.reduce(
            s0,
            PowerEvent.BatteryUpdated(unpluggedBattery(), 1_000L, 10_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.DEBOUNCING, r1.nextState.phase)
        assertTrue(r1.effects.contains(PowerEffect.ScheduleAlarm(11_000L, PowerPhase.DEBOUNCING)))

        // 2. Debounce expires -> WAITING_SUPER_SAVER
        val r2 = machine.reduce(
            r1.nextState,
            PowerEvent.TimerExpired(PowerPhase.DEBOUNCING, 11_000L, 20_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.WAITING_SUPER_SAVER, r2.nextState.phase)
        assertTrue(
            r2.effects.contains(
                PowerEffect.ScheduleAlarm(311_000L, PowerPhase.WAITING_SUPER_SAVER)
            )
        )

        // 3. Super saver delay expires -> SUPER_SAVER
        val r3 = machine.reduce(
            r2.nextState,
            PowerEvent.TimerExpired(PowerPhase.WAITING_SUPER_SAVER, 311_000L, 320_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.SUPER_SAVER, r3.nextState.phase)
        assertTrue(r3.nextState.superSaverApplied)
        assertTrue(r3.effects.contains(PowerEffect.EnterSuperSaver))
        assertTrue(
            r3.effects.contains(
                PowerEffect.ScheduleAlarm(2_111_000L, PowerPhase.SUPER_SAVER)
            )
        )

        // 4. Shutdown delay expires -> SHUTTING_DOWN
        val r4 = machine.reduce(
            r3.nextState,
            PowerEvent.TimerExpired(PowerPhase.SUPER_SAVER, 2_111_000L, 2_120_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.SHUTTING_DOWN, r4.nextState.phase)
        assertTrue(r4.effects.any { it is PowerEffect.ExecuteShutdown })
    }

    @Test
    fun `power reconnect during super saver restores state and wakes screen`() {
        val superSaverState = PowerState(
            phase = PowerPhase.SUPER_SAVER,
            battery = unpluggedBattery(60),
            scheduledDeadlineElapsedMs = 500_000L,
            scheduledDeadlineWallMs = 900_000L,
            superSaverApplied = true
        )

        val result = machine.reduce(
            current = superSaverState,
            event = PowerEvent.BatteryUpdated(chargingBattery(60), 100_000L, 500_000L),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.CHARGING, result.nextState.phase)
        assertFalse(result.nextState.superSaverApplied)
        assertTrue(result.effects.contains(PowerEffect.CancelAlarm))
        assertTrue(result.effects.contains(PowerEffect.ExitSuperSaver(wakeScreen = true)))
    }

    @Test
    fun `ignores stale timer alarm for mismatched phase`() {
        val waitingState = PowerState(
            phase = PowerPhase.WAITING_SUPER_SAVER,
            battery = unpluggedBattery(),
            scheduledDeadlineElapsedMs = 311_000L
        )

        val result = machine.reduce(
            current = waitingState,
            event = PowerEvent.TimerExpired(PowerPhase.DEBOUNCING, 20_000L, 50_000L),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.WAITING_SUPER_SAVER, result.nextState.phase)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `low battery triggers immediate shutdown when unplugged`() {
        val waitingState = PowerState(
            phase = PowerPhase.WAITING_SUPER_SAVER,
            battery = unpluggedBattery(20),
            scheduledDeadlineElapsedMs = 311_000L
        )

        val result = machine.reduce(
            current = waitingState,
            event = PowerEvent.BatteryUpdated(unpluggedBattery(15), 50_000L, 80_000L),
            rawSettings = defaultSettings
        )

        assertEquals(PowerPhase.SHUTTING_DOWN, result.nextState.phase)
        assertTrue(result.effects.contains(PowerEffect.CancelAlarm))
        assertTrue(result.effects.any { it is PowerEffect.ExecuteShutdown })
    }

    @Test
    fun `low battery does not trigger shutdown while charging or paused`() {
        val paused = PowerState(phase = PowerPhase.PAUSED, battery = unpluggedBattery(20))
        val rPaused = machine.reduce(
            paused,
            PowerEvent.BatteryUpdated(unpluggedBattery(10), 50_000L, 80_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.PAUSED, rPaused.nextState.phase)
        assertFalse(rPaused.effects.any { it is PowerEffect.ExecuteShutdown })

        val charging = PowerState(phase = PowerPhase.CHARGING, battery = chargingBattery(10))
        val rCharging = machine.reduce(
            charging,
            PowerEvent.BatteryUpdated(chargingBattery(8), 60_000L, 90_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.CHARGING, rCharging.nextState.phase)
        assertFalse(rCharging.effects.any { it is PowerEffect.ExecuteShutdown })
    }

    @Test
    fun `pause during super saver exits super saver and auto-resumes on charge`() {
        val superSaver = PowerState(
            phase = PowerPhase.SUPER_SAVER,
            battery = unpluggedBattery(50),
            superSaverApplied = true
        )

        val paused = machine.reduce(
            superSaver,
            PowerEvent.PauseRequested(100_000L, 500_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.PAUSED, paused.nextState.phase)
        assertFalse(paused.nextState.superSaverApplied)
        assertTrue(paused.effects.contains(PowerEffect.CancelAlarm))
        assertTrue(paused.effects.contains(PowerEffect.ExitSuperSaver(wakeScreen = false)))

        // Reconnect USB while paused -> auto-resumes to CHARGING
        val resumed = machine.reduce(
            paused.nextState,
            PowerEvent.BatteryUpdated(chargingBattery(50), 120_000L, 520_000L),
            defaultSettings
        )
        assertEquals(PowerPhase.CHARGING, resumed.nextState.phase)
    }

    @Test
    fun `manual resume when unplugged begins debounce`() {
        val paused = PowerState(phase = PowerPhase.PAUSED, battery = unpluggedBattery(50))
        val result = machine.reduce(
            paused,
            PowerEvent.ResumeRequested(100_000L, 500_000L),
            defaultSettings
        )

        assertEquals(PowerPhase.DEBOUNCING, result.nextState.phase)
        assertEquals(110_000L, result.nextState.scheduledDeadlineElapsedMs)
    }

    @Test
    fun `zero debounce transitions straight to WAITING_SUPER_SAVER`() {
        val noDebounce = defaultSettings.copy(debounceSeconds = 0)
        val charging = PowerState(phase = PowerPhase.CHARGING, battery = chargingBattery())
        val result = machine.reduce(
            charging,
            PowerEvent.BatteryUpdated(unpluggedBattery(), 10_000L, 100_000L),
            noDebounce
        )

        assertEquals(PowerPhase.WAITING_SUPER_SAVER, result.nextState.phase)
        assertEquals(310_000L, result.nextState.scheduledDeadlineElapsedMs)
    }

    @Test
    fun `low battery threshold at 100 percent shuts down immediately when unplugged`() {
        val immediateOnUnplug = defaultSettings.copy(
            lowBatteryShutdownEnabled = true,
            lowBatteryThresholdPercent = 100,
            shutdownDelaySeconds = 86400
        )
        assertEquals(100, immediateOnUnplug.sanitized().lowBatteryThresholdPercent)
        assertEquals(86400, immediateOnUnplug.sanitized().shutdownDelaySeconds)

        val charging = PowerState(phase = PowerPhase.CHARGING, battery = chargingBattery(100))
        val result = machine.reduce(
            charging,
            PowerEvent.BatteryUpdated(unpluggedBattery(100), 10_000L, 100_000L),
            immediateOnUnplug
        )

        assertEquals(PowerPhase.SHUTTING_DOWN, result.nextState.phase)
        assertTrue(result.effects.any { it is PowerEffect.ExecuteShutdown })
    }
}
