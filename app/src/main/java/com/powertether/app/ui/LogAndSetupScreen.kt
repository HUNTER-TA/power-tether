package com.powertether.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.powertether.app.BuildConfig
import com.powertether.app.domain.EventLogEntry
import com.powertether.app.root.DiagnosticStatus
import com.powertether.app.ui.theme.AccentAmber
import com.powertether.app.ui.theme.AccentEmerald
import com.powertether.app.ui.theme.AccentRose
import dev.androiddevkit.updater.UpdateConfig
import dev.androiddevkit.updater.ui.UpdateSectionCard
import dev.androiddevkit.updater.ui.rememberAppUpdateController

@Composable
fun LogAndSetupScreen(
    diagnostics: DiagnosticStatus?,
    logs: List<EventLogEntry>,
    onRefreshDiagnostics: () -> Unit,
    onGrantExemptions: () -> Unit,
    onClearLogs: () -> Unit
) {
    val updateController = rememberAppUpdateController(
        config = UpdateConfig(
            owner = "HUNTER-TA",
            repo = "power-tether",
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE,
            apkAssetPrefix = "power-tether",
            isPrivateRepo = false
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Diagnostics & Root Setup Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "システム診断・初期設定",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (diagnostics == null) {
                    Text(
                        text = "診断未実行（「診断を更新」を押してください）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    StatusLine(
                        label = "Root (Magisk)",
                        value = if (diagnostics.rootAvailable) "承認済み (uid=0)" else "未承認 / 利用不可",
                        ok = diagnostics.rootAvailable
                    )
                    StatusLine(
                        label = "端末モデル",
                        value = diagnostics.deviceModel,
                        ok = true
                    )
                    StatusLine(
                        label = "ブートモード",
                        value = diagnostics.bootMode,
                        ok = true
                    )
                    StatusLine(
                        label = "Doze 最適化除外",
                        value = if (diagnostics.dozeWhitelisted) "登録済み" else "未登録（要登録）",
                        ok = diagnostics.dozeWhitelisted
                    )
                    StatusLine(
                        label = "メディア監視リスナー",
                        value = if (diagnostics.notificationListenerEnabled) "許可済み" else "未許可（音楽再開に必要）",
                        ok = diagnostics.notificationListenerEnabled
                    )
                    StatusLine(
                        label = "音楽アプリ Doze 除外",
                        value = if (diagnostics.mediaAppDozeWhitelisted) "登録済み" else "未登録",
                        ok = diagnostics.mediaAppDozeWhitelisted
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefreshDiagnostics,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("診断を更新")
                    }
                    Button(
                        onClick = onGrantExemptions,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("最適化除外を適用")
                    }
                }
            }
        }

        // In-App Updater Card (on-demand GitHub Releases + SHA-256 verification)
        UpdateSectionCard(controller = updateController)

        // Auto-boot on USB Power Guide Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "電源OFF → USB給電自動起動の設定手順",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "電源OFF状態からの自動起動はOS起動前の設定が必要です。PC接続で以下を1回実行してください：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Text(
                        text = "adb reboot bootloader\nfastboot oem off-mode-charge 0\nfastboot reboot",
                        modifier = Modifier.padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(
                    text = "※ Pixel 7a で上記が非対応の場合は、リポジトリ同梱の scripts/setup-autoboot/ を用いて init_boot.img へ on charger 自動起動を設定できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Event Logs Card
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
                        text = "動作イベントログ (${logs.size}件)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onClearLogs) {
                        Text("クリア")
                    }
                }

                if (logs.isEmpty()) {
                    Text(
                        text = "ログはまだありません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    logs.take(60).forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider()
                        val levelColor = when (entry.level) {
                            "WARN" -> AccentAmber
                            "ERROR" -> AccentRose
                            else -> AccentEmerald
                        }
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = FormatUtils.formatLogTimestamp(entry.timestampWallMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = entry.level,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = levelColor
                                )
                            }
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (ok) AccentEmerald else AccentRose
        )
    }
}
