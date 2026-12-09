package com.powertether.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.powertether.app.domain.AppSettings
import com.powertether.app.domain.PowerPhase
import com.powertether.app.domain.PowerState
import com.powertether.app.ui.theme.AccentAmber
import com.powertether.app.ui.theme.AccentCyan
import com.powertether.app.ui.theme.AccentEmerald
import com.powertether.app.ui.theme.AccentIndigo
import com.powertether.app.ui.theme.AccentRose
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun DashboardScreen(
    state: PowerState,
    settings: AppSettings,
    serviceRunning: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStartService: () -> Unit,
    onTestEnterSuperSaver: () -> Unit,
    onTestExitSuperSaver: () -> Unit
) {
    var nowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.scheduledDeadlineElapsedMs) {
        while (state.scheduledDeadlineElapsedMs != null) {
            nowElapsed = SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }

    val (phaseTitle, phaseAccent, phaseIcon) = phaseVisual(state.phase)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Main Status Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = phaseIcon,
                        contentDescription = null,
                        tint = phaseAccent,
                        modifier = Modifier.size(36.dp)
                    )
                    Column {
                        Text(
                            text = phaseTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = phaseAccent
                        )
                        Text(
                            text = if (serviceRunning) "常駐監視サービス稼働中" else "サービス停止中",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = state.lastTransitionReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val deadlineElapsed = state.scheduledDeadlineElapsedMs
                val deadlineWall = state.scheduledDeadlineWallMs
                if (deadlineElapsed != null && deadlineWall != null) {
                    val remaining = (deadlineElapsed - nowElapsed).coerceAtLeast(0L)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = nextStepLabel(state.phase),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "予定時刻 ${FormatUtils.formatClockTime(deadlineWall)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = FormatUtils.formatCountdownMs(remaining),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = phaseAccent
                            )
                        }
                    }
                }
            }
        }

        // Emergency Pause / Resume Button
        if (state.phase == PowerPhase.PAUSED) {
            Button(
                onClick = onResume,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("監視を再開する", fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = onPause,
                enabled = state.phase != PowerPhase.SHUTTING_DOWN,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentRose)
            ) {
                Icon(Icons.Default.PauseCircle, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("緊急一時停止（シャットダウン無効）", fontWeight = FontWeight.Bold)
            }
        }

        // Battery & Power Metrics Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "電源・バッテリー状態",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricItem(
                        label = "給電種別",
                        value = FormatUtils.formatChargeSource(state.battery.chargeSource)
                    )
                    MetricItem(
                        label = "残量",
                        value = if (state.battery.batteryPercent >= 0) {
                            "${state.battery.batteryPercent}%"
                        } else {
                            "--%"
                        }
                    )
                    MetricItem(
                        label = "温度",
                        value = String.format(Locale.US, "%.1f°C", state.battery.temperatureCelsius)
                    )
                    MetricItem(
                        label = "電圧",
                        value = String.format(Locale.US, "%.2fV", state.battery.voltageMv / 1000f)
                    )
                }
            }
        }

        // Current Policy Summary Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "現在のタイマー設定",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "チャタリング猶予: ${FormatUtils.formatDurationSeconds(settings.debounceSeconds)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "非給電 → 超省電力: ${FormatUtils.formatDurationSeconds(settings.superSaverDelaySeconds)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "超省電力 → シャットダウン: ${FormatUtils.formatDurationSeconds(settings.shutdownDelaySeconds)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = if (settings.lowBatteryShutdownEnabled) {
                        "低バッテリー保護: ${settings.lowBatteryThresholdPercent}%以下で即時シャットダウン"
                    } else {
                        "低バッテリー保護: OFF"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Quick Test Controls
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "動作確認・手動操作",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onTestEnterSuperSaver,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("超省電力テスト")
                    }
                    OutlinedButton(
                        onClick = onTestExitSuperSaver,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("通常状態へ復元")
                    }
                }
                if (!serviceRunning) {
                    OutlinedButton(
                        onClick = onStartService,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("監視サービスを起動")
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun phaseVisual(phase: PowerPhase): Triple<String, Color, ImageVector> = when (phase) {
    PowerPhase.CHARGING -> Triple("給電中（通常稼働）", AccentEmerald, Icons.Default.BatteryChargingFull)
    PowerPhase.DEBOUNCING -> Triple("給電断（瞬断確認中）", AccentCyan, Icons.Default.Timer)
    PowerPhase.WAITING_SUPER_SAVER -> Triple("超省電力へ待機中", AccentAmber, Icons.Default.BatteryStd)
    PowerPhase.SUPER_SAVER -> Triple("超省電力モード中", AccentIndigo, Icons.Default.Bedtime)
    PowerPhase.SHUTTING_DOWN -> Triple("シャットダウン実行中", AccentRose, Icons.Default.PowerSettingsNew)
    PowerPhase.PAUSED -> Triple("一時停止中", AccentRose, Icons.Default.PauseCircle)
}

private fun nextStepLabel(phase: PowerPhase): String = when (phase) {
    PowerPhase.DEBOUNCING -> "給電断確定まで"
    PowerPhase.WAITING_SUPER_SAVER -> "超省電力モード移行まで"
    PowerPhase.SUPER_SAVER -> "シャットダウン実行まで"
    else -> "次の処理まで"
}
