package com.powertether.app.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.powertether.app.domain.BatteryInfo
import com.powertether.app.domain.ChargeSource

object BatteryInfoParser {

    fun readCurrent(context: Context): BatteryInfo {
        val intent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        return parse(intent)
    }

    fun parse(intent: Intent?): BatteryInfo {
        if (intent == null) {
            return BatteryInfo()
        }
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = plugged != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0

        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_USB -> ChargeSource.USB
            BatteryManager.BATTERY_PLUGGED_AC -> ChargeSource.AC
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> ChargeSource.WIRELESS
            BatteryManager.BATTERY_PLUGGED_DOCK -> ChargeSource.DOCK
            0 -> if (isCharging) ChargeSource.UNKNOWN else ChargeSource.NONE
            else -> ChargeSource.UNKNOWN
        }

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val percent = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            -1
        }

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)

        return BatteryInfo(
            isCharging = isCharging,
            chargeSource = source,
            batteryPercent = percent,
            temperatureCelsius = tempTenths / 10f,
            voltageMv = voltageMv
        )
    }
}
