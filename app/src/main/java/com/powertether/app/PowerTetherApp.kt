package com.powertether.app

import android.app.Application
import com.powertether.app.data.DeviceProtectedStore
import com.powertether.app.root.ProcessRootShell
import com.powertether.app.root.RootPowerController

class PowerTetherApp : Application() {

    lateinit var store: DeviceProtectedStore
        private set

    lateinit var rootController: RootPowerController
        private set

    override fun onCreate() {
        super.onCreate()
        store = DeviceProtectedStore(this)
        rootController = RootPowerController(ProcessRootShell())
    }
}
