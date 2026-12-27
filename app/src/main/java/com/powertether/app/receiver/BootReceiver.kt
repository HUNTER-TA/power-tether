package com.powertether.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.powertether.app.service.PowerTetherService

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> PowerTetherService.notifyBootCompleted(context)
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> PowerTetherService.start(context)
        }
    }
}
