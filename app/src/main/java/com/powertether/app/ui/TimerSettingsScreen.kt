package com.powertether.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.powertether.app.domain.AppSettings
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerSettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Debounce setting
        SettingSectionCard(
            title = "給電チャタリング無視（デバウンス）",
            subtitle = "一瞬の給電断（エンジン始動時の電圧降下やケーブル揺れ等）を無視する時間",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.debounceSeconds)
        ) {
            Slider(
                value = settings.debounceSeconds.toFloat(),
                onValueChange = { onUpdateSettings(settings.copy(debounceSeconds = it.roundToInt())) },
                valueRange = AppSettings.MIN_DEBOUNCE_SECONDS.toFloat()..AppSettings.MAX_DEBOUNCE_SECONDS.toFloat()
            )
            PresetChipRow(
                presets = listOf(0 to "0秒", 5 to "5秒", 10 to "10秒", 20 to "20秒", 30 to "30秒"),
                selectedValue = settings.debounceSeconds,
                onSelect = { onUpdateSettings(settings.copy(debounceSeconds = it)) }
            )
        }

        // 2. Super saver delay
        SettingSectionCard(
            title = "非給電 → 超省電力モード移行時間",
            subtitle = "給電断が確定してから超省電力モードに入るまでの待機時間",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.superSaverDelaySeconds)
        ) {
            Slider(
                value = settings.superSaverDelaySeconds.toFloat().coerceIn(10f, 3600f),
                onValueChange = {
                    val v = it.roundToInt()
                    val snapped = if (v < 60) v else (v / 30) * 30
                    onUpdateSettings(settings.copy(superSaverDelaySeconds = snapped))
                },
                valueRange = 10f..3600f
            )
            PresetChipRow(
                presets = listOf(
                    15 to "15秒(テスト)",
                    60 to "1分",
                    300 to "5分",
                    900 to "15分",
                    1800 to "30分",
                    3600 to "1時間"
                ),
                selectedValue = settings.superSaverDelaySeconds,
                onSelect = { onUpdateSettings(settings.copy(superSaverDelaySeconds = it)) }
            )
        }

        // 3. Shutdown delay
        SettingSectionCard(
            title = "超省電力モード → シャットダウン時間",
            subtitle = "超省電力モード移行後、さらに給電が戻らなければ電源を切るまでの時間",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.shutdownDelaySeconds)
        ) {
            Slider(
                value = settings.shutdownDelaySeconds.toFloat().coerceIn(30f, 14400f),
                onValueChange = {
                    val v = it.roundToInt()
                    val snapped = if (v < 120) v else (v / 60) * 60
                    onUpdateSettings(settings.copy(shutdownDelaySeconds = snapped))
                },
                valueRange = 30f..14400f
            )
            PresetChipRow(
                presets = listOf(
                    30 to "30秒(テスト)",
                    300 to "5分",
                    1800 to "30分",
                    3600 to "1時間",
                    10800 to "3時間",
                    43200 to "12時間"
                ),
                selectedValue = settings.shutdownDelaySeconds,
                onSelect = { onUpdateSettings(settings.copy(shutdownDelaySeconds = it)) }
            )
        }

        // 4. Low battery protection
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "低バッテリー即時シャットダウン",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "非給電時に残量が閾値以下になったらタイマーを待たず安全シャットダウンします",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.lowBatteryShutdownEnabled,
                        onCheckedChange = {
                            onUpdateSettings(settings.copy(lowBatteryShutdownEnabled = it))
                        }
                    )
                }

                if (settings.lowBatteryShutdownEnabled) {
                    Text(
                        text = "保護閾値: ${settings.lowBatteryThresholdPercent}% 以下",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = settings.lowBatteryThresholdPercent.toFloat(),
                        onValueChange = {
                            onUpdateSettings(settings.copy(lowBatteryThresholdPercent = it.roundToInt()))
                        },
                        valueRange = AppSettings.MIN_LOW_BATTERY_PERCENT.toFloat()..AppSettings.MAX_LOW_BATTERY_PERCENT.toFloat()
                    )
                }
            }
        }

        // 5. Auto-resume pause on charge
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "次回給電時に一時停止を自動解除",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "メンテナンス等で一時停止したあと、再び給電接続されたら監視を自動で再開します",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.autoResumePauseOnCharge,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(autoResumePauseOnCharge = it))
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingSectionCard(
    title: String,
    subtitle: String,
    currentValueLabel: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = currentValueLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetChipRow(
    presets: List<Pair<Int, String>>,
    selectedValue: Int,
    onSelect: (Int) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        presets.forEach { (value, label) ->
            FilterChip(
                selected = selectedValue == value,
                onClick = { onSelect(value) },
                label = { Text(label) }
            )
        }
    }
}
