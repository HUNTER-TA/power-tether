package com.powertether.app.ui

import com.powertether.app.domain.ChargeSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatDurationSeconds(totalSeconds: Int): String {
        val sec = totalSeconds.coerceAtLeast(0)
        val hours = sec / 3600
        val minutes = (sec % 3600) / 60
        val seconds = sec % 60
        return buildString {
            if (hours > 0) append("${hours}時間")
            if (minutes > 0) append("${minutes}分")
            if (seconds > 0 || (hours == 0 && minutes == 0)) append("${seconds}秒")
        }
    }

    fun formatCountdownMs(remainingMs: Long): String {
        val totalSec = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatClockTime(wallMs: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(wallMs))
    }

    fun formatLogTimestamp(wallMs: Long): String {
        val sdf = SimpleDateFormat("MM/dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(wallMs))
    }

    fun formatChargeSource(source: ChargeSource): String = when (source) {
        ChargeSource.USB -> "USB給電"
        ChargeSource.AC -> "AC給電"
        ChargeSource.WIRELESS -> "ワイヤレス給電"
        ChargeSource.DOCK -> "ドック給電"
        ChargeSource.UNKNOWN -> "給電中"
        ChargeSource.NONE -> "非給電"
    }
}
