package com.powertether.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.powertether.app.domain.AppSettings

@Composable
fun SuperSaverSettingsScreen(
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
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "超省電力モードで実行する制御",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "移行直前の状態を自動保存し、給電復帰時またはシャットダウン直前に元の設定へ復元します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ToggleRow(
                    title = "画面を強制消灯 (KEYCODE_SLEEP)",
                    description = "スリープ専用キーで確実に消灯します（点灯済みを誤ってトグルしません）",
                    checked = settings.enableScreenOff,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableScreenOff = it)) }
                )
                HorizontalDivider()

                ToggleRow(
                    title = "メディア再生を一時停止",
                    description = "給電断後に音楽・動画・音声案内が鳴り続けるのを防止します",
                    checked = settings.enableMediaPause,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableMediaPause = it)) }
                )
                HorizontalDivider()

                ToggleRow(
                    title = "OS標準バッテリーセーバー ON",
                    description = "settings put global low_power 1 を適用します",
                    checked = settings.enableBatterySaver,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableBatterySaver = it)) }
                )
                HorizontalDivider()

                ToggleRow(
                    title = "機内モード一括 ON（推奨）",
                    description = "セルラー・Wi-Fi・Bluetooth を一括遮断して待機電力を最小化します",
                    checked = settings.enableAirplaneMode,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableAirplaneMode = it)) }
                )

                if (!settings.enableAirplaneMode) {
                    HorizontalDivider()
                    Text(
                        text = "個別無線 OFF 設定（機内モード未使用時）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    ToggleRow(
                        title = "Wi-Fi を OFF",
                        description = "svc wifi disable",
                        checked = settings.disableWifi,
                        onCheckedChange = { onUpdateSettings(settings.copy(disableWifi = it)) }
                    )
                    ToggleRow(
                        title = "Bluetooth を OFF",
                        description = "svc bluetooth disable",
                        checked = settings.disableBluetooth,
                        onCheckedChange = { onUpdateSettings(settings.copy(disableBluetooth = it)) }
                    )
                    ToggleRow(
                        title = "モバイルデータを OFF",
                        description = "svc data disable",
                        checked = settings.disableMobileData,
                        onCheckedChange = { onUpdateSettings(settings.copy(disableMobileData = it)) }
                    )
                    ToggleRow(
                        title = "位置情報 (GPS) を OFF",
                        description = "settings put secure location_mode 0",
                        checked = settings.disableLocation,
                        onCheckedChange = { onUpdateSettings(settings.copy(disableLocation = it)) }
                    )
                }

                HorizontalDivider()
                ToggleRow(
                    title = "Deep Doze を強制適用",
                    description = "dumpsys deviceidle force-idle でバックグラウンド活動を即時休止させます",
                    checked = settings.enableDeepDoze,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableDeepDoze = it)) }
                )
                HorizontalDivider()

                ToggleRow(
                    title = "Pixel スーパーバッテリーセーバー連動（実験的）",
                    description = "Pixel 固有の Flipendo (Extreme Battery Saver) を併用します",
                    checked = settings.enableFlipendoExtremeSaver,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(enableFlipendoExtremeSaver = it))
                    }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "給電復帰時の動作",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                ToggleRow(
                    title = "画面を自動点灯 (KEYCODE_WAKEUP)",
                    description = "超省電力モードから給電復帰した際に画面を自動で起こします",
                    checked = settings.wakeScreenOnCharge,
                    onCheckedChange = { onUpdateSettings(settings.copy(wakeScreenOnCharge = it)) }
                )
                HorizontalDivider()
                ToggleRow(
                    title = "スワイプロックを自動解除",
                    description = "PIN未設定端末で wm dismiss-keyguard を実行してホーム画面へ戻ります",
                    checked = settings.dismissKeyguardOnCharge,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(dismissKeyguardOnCharge = it))
                    }
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
