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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.powertether.app.domain.AppSettings
import kotlin.math.abs
import kotlin.math.roundToInt

private val DEBOUNCE_STEPS = listOf(0, 1, 2, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120)

private val SUPER_SAVER_STEPS = listOf(
    10, 15, 30, 60, 120, 180, 300, 600, 900, 1200, 1800, 2700, 3600, 5400, 7200
)

private val SHUTDOWN_STEPS = listOf(
    30, 60, 120, 300, 600, 900, 1800, 2700, 3600, 7200, 10800, 14400,
    21600, 28800, 43200, 57600, 64800, 86400
)

private data class DurationEditRequest(
    val title: String,
    val initialSeconds: Int,
    val minSeconds: Int,
    val maxSeconds: Int,
    val onConfirm: (Int) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerSettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    var editRequest by remember { mutableStateOf<DurationEditRequest?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Debounce setting (0s - 2m)
        SettingSectionCard(
            title = "給電チャタリング無視（デバウンス）",
            subtitle = "一瞬の給電断（エンジン始動時の電圧降下やケーブル揺れ等）を無視する時間（上限: 2分）",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.debounceSeconds),
            onEditValue = {
                editRequest = DurationEditRequest(
                    title = "チャタリング無視時間を入力",
                    initialSeconds = settings.debounceSeconds,
                    minSeconds = AppSettings.MIN_DEBOUNCE_SECONDS,
                    maxSeconds = AppSettings.MAX_DEBOUNCE_SECONDS,
                    onConfirm = { onUpdateSettings(settings.copy(debounceSeconds = it)) }
                )
            }
        ) {
            SteppedDurationSlider(
                steps = DEBOUNCE_STEPS,
                currentSeconds = settings.debounceSeconds,
                onSelectSeconds = { onUpdateSettings(settings.copy(debounceSeconds = it)) }
            )
            PresetChipRow(
                presets = listOf(0 to "0秒", 5 to "5秒", 10 to "10秒", 30 to "30秒", 60 to "1分", 120 to "2分"),
                selectedValue = settings.debounceSeconds,
                onSelect = { onUpdateSettings(settings.copy(debounceSeconds = it)) }
            )
        }

        // 2. Super saver delay (10s - 2h)
        SettingSectionCard(
            title = "非給電 → 超省電力モード移行時間",
            subtitle = "給電断が確定してから超省電力モードに入るまでの待機時間（上限: 2時間）",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.superSaverDelaySeconds),
            onEditValue = {
                editRequest = DurationEditRequest(
                    title = "超省電力移行時間を入力",
                    initialSeconds = settings.superSaverDelaySeconds,
                    minSeconds = AppSettings.MIN_SUPER_SAVER_DELAY_SECONDS,
                    maxSeconds = AppSettings.MAX_SUPER_SAVER_DELAY_SECONDS,
                    onConfirm = { onUpdateSettings(settings.copy(superSaverDelaySeconds = it)) }
                )
            }
        ) {
            SteppedDurationSlider(
                steps = SUPER_SAVER_STEPS,
                currentSeconds = settings.superSaverDelaySeconds,
                onSelectSeconds = { onUpdateSettings(settings.copy(superSaverDelaySeconds = it)) }
            )
            PresetChipRow(
                presets = listOf(
                    15 to "15秒(テスト)",
                    60 to "1分",
                    300 to "5分",
                    900 to "15分",
                    1800 to "30分",
                    3600 to "1時間",
                    7200 to "2時間"
                ),
                selectedValue = settings.superSaverDelaySeconds,
                onSelect = { onUpdateSettings(settings.copy(superSaverDelaySeconds = it)) }
            )
        }

        // 3. Shutdown delay (30s - 24h)
        SettingSectionCard(
            title = "超省電力モード → シャットダウン時間",
            subtitle = "超省電力モード移行後、さらに給電が戻らなければ電源を切るまでの時間（上限: 24時間）",
            currentValueLabel = FormatUtils.formatDurationSeconds(settings.shutdownDelaySeconds),
            onEditValue = {
                editRequest = DurationEditRequest(
                    title = "シャットダウン時間を入力",
                    initialSeconds = settings.shutdownDelaySeconds,
                    minSeconds = AppSettings.MIN_SHUTDOWN_DELAY_SECONDS,
                    maxSeconds = AppSettings.MAX_SHUTDOWN_DELAY_SECONDS,
                    onConfirm = { onUpdateSettings(settings.copy(shutdownDelaySeconds = it)) }
                )
            }
        ) {
            SteppedDurationSlider(
                steps = SHUTDOWN_STEPS,
                currentSeconds = settings.shutdownDelaySeconds,
                onSelectSeconds = { onUpdateSettings(settings.copy(shutdownDelaySeconds = it)) }
            )
            PresetChipRow(
                presets = listOf(
                    30 to "30秒(テスト)",
                    300 to "5分",
                    1800 to "30分",
                    3600 to "1時間",
                    10800 to "3時間",
                    21600 to "6時間",
                    43200 to "12時間",
                    86400 to "24時間"
                ),
                selectedValue = settings.shutdownDelaySeconds,
                onSelect = { onUpdateSettings(settings.copy(shutdownDelaySeconds = it)) }
            )
        }

        // 4. Low battery protection (1% - 100%)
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
                            text = "非給電時に残量が閾値以下になったらタイマーを待たず安全シャットダウンします（1%〜100%）",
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
                    PresetChipRow(
                        presets = listOf(
                            10 to "10%",
                            15 to "15%",
                            20 to "20%",
                            30 to "30%",
                            50 to "50%",
                            80 to "80%",
                            100 to "100%"
                        ),
                        selectedValue = settings.lowBatteryThresholdPercent,
                        onSelect = {
                            onUpdateSettings(settings.copy(lowBatteryThresholdPercent = it))
                        }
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

    val activeRequest = editRequest
    if (activeRequest != null) {
        DurationInputDialog(
            request = activeRequest,
            onDismiss = { editRequest = null }
        )
    }
}

@Composable
private fun SteppedDurationSlider(
    steps: List<Int>,
    currentSeconds: Int,
    onSelectSeconds: (Int) -> Unit
) {
    val nearestIndex = remember(steps, currentSeconds) {
        steps.indices.minByOrNull { idx -> abs(steps[idx] - currentSeconds) } ?: 0
    }
    Column {
        Slider(
            value = nearestIndex.toFloat(),
            onValueChange = { raw ->
                val idx = raw.roundToInt().coerceIn(0, steps.lastIndex)
                onSelectSeconds(steps[idx])
            },
            valueRange = 0f..steps.lastIndex.toFloat(),
            steps = (steps.size - 2).coerceAtLeast(0)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = FormatUtils.formatDurationSeconds(steps.first()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = FormatUtils.formatDurationSeconds(steps.last()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DurationInputDialog(
    request: DurationEditRequest,
    onDismiss: () -> Unit
) {
    var hoursText by remember(request) { mutableStateOf((request.initialSeconds / 3600).toString()) }
    var minutesText by remember(request) { mutableStateOf(((request.initialSeconds % 3600) / 60).toString()) }
    var secondsText by remember(request) { mutableStateOf((request.initialSeconds % 60).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(request.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "範囲: ${FormatUtils.formatDurationSeconds(request.minSeconds)} 〜 ${FormatUtils.formatDurationSeconds(request.maxSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hoursText,
                        onValueChange = { hoursText = it.filter(Char::isDigit).take(2) },
                        label = { Text("時間") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit).take(3) },
                        label = { Text("分") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { secondsText = it.filter(Char::isDigit).take(3) },
                        label = { Text("秒") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val h = hoursText.toIntOrNull() ?: 0
                    val m = minutesText.toIntOrNull() ?: 0
                    val s = secondsText.toIntOrNull() ?: 0
                    val total = (h * 3600 + m * 60 + s)
                        .coerceIn(request.minSeconds, request.maxSeconds)
                    request.onConfirm(total)
                    onDismiss()
                }
            ) {
                Text("適用")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("キャンセル")
            }
        }
    )
}

@Composable
private fun SettingSectionCard(
    title: String,
    subtitle: String,
    currentValueLabel: String,
    onEditValue: () -> Unit,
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
                TextButton(onClick = onEditValue) {
                    Text(
                        text = currentValueLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "数値を直接入力",
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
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
