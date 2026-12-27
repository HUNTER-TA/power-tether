package com.powertether.app.root

import com.powertether.app.domain.AppSettings
import com.powertether.app.domain.DeviceStateSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootPowerControllerTest {

    private class FakeRootShell(
        private val responses: Map<String, ShellResult> = emptyMap(),
        private val rootAvailable: Boolean = true
    ) : RootShell {
        val executedCommands = mutableListOf<String>()

        override suspend fun exec(command: String, timeoutMs: Long): ShellResult {
            executedCommands += command
            return responses[command] ?: ShellResult(0, "", "")
        }

        override suspend fun isRootAvailable(): Boolean = rootAvailable
    }

    @Test
    fun `enterSuperSaver with airplane mode executes expected commands in order`() = runTest {
        val shell = FakeRootShell()
        val controller = RootPowerController(shell)
        val settings = AppSettings(
            enableMediaPause = true,
            enableBatterySaver = true,
            enableAirplaneMode = true,
            enableScreenOff = true,
            enableDeepDoze = true,
            enableFlipendoExtremeSaver = false
        )

        controller.enterSuperSaver(settings)

        assertEquals(
            listOf(
                "input keyevent KEYCODE_MEDIA_PAUSE",
                "settings put global low_power 1",
                "cmd connectivity airplane-mode enable",
                "input keyevent KEYCODE_SLEEP",
                "dumpsys deviceidle force-idle"
            ),
            shell.executedCommands
        )
    }

    @Test
    fun `enterSuperSaver without airplane mode disables selected individual radios`() = runTest {
        val shell = FakeRootShell()
        val controller = RootPowerController(shell)
        val settings = AppSettings(
            enableMediaPause = false,
            enableBatterySaver = true,
            enableAirplaneMode = false,
            disableWifi = true,
            disableBluetooth = true,
            disableMobileData = false,
            disableLocation = true,
            enableScreenOff = true,
            enableDeepDoze = false
        )

        controller.enterSuperSaver(settings)

        assertEquals(
            listOf(
                "settings put global low_power 1",
                "svc wifi disable",
                "svc bluetooth disable",
                "settings put secure location_mode 0",
                "input keyevent KEYCODE_SLEEP"
            ),
            shell.executedCommands
        )
    }

    @Test
    fun `airplane mode falls back to settings and broadcast when cmd fails`() = runTest {
        val shell = FakeRootShell(
            responses = mapOf(
                "cmd connectivity airplane-mode enable" to ShellResult(1, "", "unsupported")
            )
        )
        val controller = RootPowerController(shell)
        val settings = AppSettings(
            enableMediaPause = false,
            enableBatterySaver = false,
            enableAirplaneMode = true,
            enableScreenOff = false,
            enableDeepDoze = false
        )

        controller.enterSuperSaver(settings)

        assertEquals(2, shell.executedCommands.size)
        assertTrue(shell.executedCommands[1].contains("settings put global airplane_mode_on 1"))
    }

    @Test
    fun `exitSuperSaver restores only previously enabled radios and wakes screen`() = runTest {
        val shell = FakeRootShell()
        val controller = RootPowerController(shell)
        val snapshot = DeviceStateSnapshot(
            airplaneModeOn = false,
            wifiOn = true,
            bluetoothOn = false,
            mobileDataOn = true,
            locationMode = 3,
            lowPowerOn = false,
            capturedAtWallMs = 1000L
        )
        val settings = AppSettings(
            wakeScreenOnCharge = true,
            dismissKeyguardOnCharge = true
        )

        controller.exitSuperSaver(settings, snapshot, wakeScreen = true)

        assertEquals(
            listOf(
                "dumpsys deviceidle unforce",
                "cmd connectivity airplane-mode disable",
                "svc wifi enable",
                "svc data enable",
                "settings put secure location_mode 3",
                "settings put global low_power 0",
                "input keyevent KEYCODE_WAKEUP",
                "wm dismiss-keyguard"
            ),
            shell.executedCommands
        )
        assertFalse(shell.executedCommands.contains("svc bluetooth enable"))
    }

    @Test
    fun `executeShutdown restores device state BEFORE shutting down`() = runTest {
        val shell = FakeRootShell()
        val controller = RootPowerController(shell)
        val snapshot = DeviceStateSnapshot(
            airplaneModeOn = false,
            wifiOn = true,
            bluetoothOn = false,
            mobileDataOn = false,
            locationMode = 0,
            lowPowerOn = false,
            capturedAtWallMs = 1000L
        )

        controller.executeShutdown(AppSettings(), snapshot)

        val unforceIdx = shell.executedCommands.indexOf("dumpsys deviceidle unforce")
        val airplaneOffIdx = shell.executedCommands.indexOf("cmd connectivity airplane-mode disable")
        val shutdownIdx = shell.executedCommands.indexOf("svc power shutdown")

        assertTrue("Expected unforce before shutdown", unforceIdx in 0 until shutdownIdx)
        assertTrue("Expected airplane disable before shutdown", airplaneOffIdx in 0 until shutdownIdx)
        assertFalse(shell.executedCommands.contains("input keyevent KEYCODE_WAKEUP"))
    }

    @Test
    fun `executeShutdown falls back when svc power shutdown fails`() = runTest {
        val shell = FakeRootShell(
            responses = mapOf(
                "svc power shutdown" to ShellResult(1, "", "err"),
                "setprop sys.powerctl shutdown" to ShellResult(1, "", "err"),
                "reboot -p" to ShellResult(0, "", "")
            )
        )
        val controller = RootPowerController(shell)

        controller.executeShutdown(AppSettings(), snapshot = null)

        assertEquals(
            listOf(
                "svc power shutdown",
                "setprop sys.powerctl shutdown",
                "reboot -p"
            ),
            shell.executedCommands
        )
    }

    @Test
    fun `captureDeviceSnapshot parses settings output safely`() = runTest {
        val shell = FakeRootShell(
            responses = mapOf(
                "settings get global airplane_mode_on" to ShellResult(0, "0", ""),
                "settings get global wifi_on" to ShellResult(0, "1", ""),
                "settings get global bluetooth_on" to ShellResult(0, "1", ""),
                "settings get global mobile_data" to ShellResult(0, "0", ""),
                "settings get secure location_mode" to ShellResult(0, "3", ""),
                "settings get global low_power" to ShellResult(0, "0", "")
            )
        )
        val controller = RootPowerController(shell)

        val snapshot = controller.captureDeviceSnapshot(999L)

        assertFalse(snapshot.airplaneModeOn)
        assertTrue(snapshot.wifiOn)
        assertTrue(snapshot.bluetoothOn)
        assertFalse(snapshot.mobileDataOn)
        assertEquals(3, snapshot.locationMode)
        assertFalse(snapshot.lowPowerOn)
        assertEquals(999L, snapshot.capturedAtWallMs)
    }

    @Test
    fun `grantSystemExemptions also allows notification listener and media app exemptions`() = runTest {
        val shell = FakeRootShell()
        val controller = RootPowerController(shell)

        controller.grantSystemExemptions(
            packageName = "com.powertether.app",
            mediaPackageName = "com.amazon.mp3",
            notificationListenerComponent = "com.powertether.app/com.powertether.app.service.MediaMonitorListenerService"
        )

        assertEquals(
            listOf(
                "dumpsys deviceidle whitelist +com.powertether.app",
                "appops set com.powertether.app SCHEDULE_EXACT_ALARM allow",
                "appops set com.powertether.app RUN_ANY_IN_BACKGROUND allow",
                "cmd notification allow_listener com.powertether.app/com.powertether.app.service.MediaMonitorListenerService",
                "dumpsys deviceidle whitelist +com.amazon.mp3",
                "appops set com.amazon.mp3 RUN_ANY_IN_BACKGROUND allow"
            ),
            shell.executedCommands
        )
    }

    @Test
    fun `checkDiagnostics reports listener and media app whitelist status`() = runTest {
        val listener = "com.powertether.app/com.powertether.app.service.MediaMonitorListenerService"
        val shell = FakeRootShell(
            responses = mapOf(
                "getprop ro.product.model" to ShellResult(0, "Pixel 7a", ""),
                "getprop ro.bootmode" to ShellResult(0, "normal", ""),
                "dumpsys deviceidle whitelist" to ShellResult(
                    0,
                    "user,com.powertether.app,10321\nuser,com.amazon.mp3,10323",
                    ""
                ),
                "settings get secure enabled_notification_listeners" to ShellResult(0, listener, "")
            )
        )
        val controller = RootPowerController(shell)

        val status = controller.checkDiagnostics(
            packageName = "com.powertether.app",
            mediaPackageName = "com.amazon.mp3",
            notificationListenerComponent = listener
        )

        assertTrue(status.rootAvailable)
        assertTrue(status.dozeWhitelisted)
        assertTrue(status.notificationListenerEnabled)
        assertTrue(status.mediaAppDozeWhitelisted)
    }
}
