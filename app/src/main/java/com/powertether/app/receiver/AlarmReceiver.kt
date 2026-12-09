package com.powertether.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.powertether.app.service.PowerTetherService

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PHASE_TIMEOUT) return
        val phaseName = intent.getStringExtra(EXTRA_EXPECTED_PHASE) ?: return

        val serviceIntent = Intent(context, PowerTetherService::class.java).apply {
            action = PowerTetherService.ACTION_TIMER_EXPIRED
            putExtra(PowerTetherService.EXTRA_EXPECTED_PHASE, phaseName)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    companion object {
        const val ACTION_PHASE_TIMEOUT = "com.powertether.app.action.PHASE_TIMEOUT"
        const val EXTRA_EXPECTED_PHASE = "expected_phase"
    }
}
