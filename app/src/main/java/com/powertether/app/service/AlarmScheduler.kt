package com.powertether.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.powertether.app.domain.PowerPhase
import com.powertether.app.receiver.AlarmReceiver

class AlarmScheduler(private val context: Context) {

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedule(triggerAtElapsedMs: Long, expectedPhase: PowerPhase) {
        val pendingIntent = buildPendingIntent(expectedPhase)
        alarmManager.cancel(pendingIntent)

        val canExact = alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                pendingIntent
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                pendingIntent
            )
        }
    }

    fun cancel() {
        alarmManager.cancel(buildPendingIntent(null))
    }

    private fun buildPendingIntent(expectedPhase: PowerPhase?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_PHASE_TIMEOUT
            if (expectedPhase != null) {
                putExtra(AlarmReceiver.EXTRA_EXPECTED_PHASE, expectedPhase.name)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val ALARM_REQUEST_CODE = 7001
    }
}
