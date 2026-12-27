package com.powertether.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powertether.app.BuildConfig
import com.powertether.app.PowerTetherApp
import com.powertether.app.root.DiagnosticStatus
import com.powertether.app.service.MediaMonitorListenerService
import com.powertether.app.service.PowerRuntimeBus
import com.powertether.app.service.PowerTetherService
import com.powertether.app.ui.theme.BgDark
import com.powertether.app.ui.theme.PowerTetherTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            PowerTetherService.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestNotificationPermissionIfNeeded()
        PowerTetherService.start(this)

        val app = application as PowerTetherApp

        setContent {
            PowerTetherTheme {
                PowerTetherRootScreen(
                    app = app,
                    onServiceAction = { action -> PowerTetherService.sendAction(this, action) }
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

private enum class NavTab(val label: String, val icon: ImageVector) {
    DASHBOARD("状態", Icons.Default.Dashboard),
    TIMERS("タイマー", Icons.Default.Schedule),
    SUPER_SAVER("超省電力", Icons.Default.BatterySaver),
    SETUP("診断・ログ", Icons.Default.Build)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PowerTetherRootScreen(
    app: PowerTetherApp,
    onServiceAction: (String) -> Unit
) {
    val powerState by PowerRuntimeBus.state.collectAsStateWithLifecycle()
    val serviceRunning by PowerRuntimeBus.serviceRunning.collectAsStateWithLifecycle()
    val settings by app.store.settingsFlow.collectAsStateWithLifecycle()
    val logs by app.store.logsFlow.collectAsStateWithLifecycle()
    val mediaSnapshot by app.store.mediaSnapshotFlow.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var diagnostics by remember { mutableStateOf<DiagnosticStatus?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listenerComponent = remember(app) {
        MediaMonitorListenerService.flattenComponentName(app)
    }

    LaunchedEffect(settings.mediaResumePackage) {
        diagnostics = app.rootController.checkDiagnostics(
            packageName = app.packageName,
            mediaPackageName = settings.mediaResumePackage,
            notificationListenerComponent = listenerComponent
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "PowerTether v${BuildConfig.VERSION_NAME}",
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (NavTab.entries[selectedTab]) {
                NavTab.DASHBOARD -> DashboardScreen(
                    state = powerState,
                    settings = settings,
                    serviceRunning = serviceRunning,
                    onPause = { onServiceAction(PowerTetherService.ACTION_PAUSE) },
                    onResume = { onServiceAction(PowerTetherService.ACTION_RESUME) },
                    onStartService = { onServiceAction(PowerTetherService.ACTION_START) },
                    onTestEnterSuperSaver = {
                        onServiceAction(PowerTetherService.ACTION_TEST_ENTER_SUPER_SAVER)
                        scope.launch {
                            snackbarHostState.showSnackbar("超省電力テストを実行しました")
                        }
                    },
                    onTestExitSuperSaver = {
                        onServiceAction(PowerTetherService.ACTION_TEST_EXIT_SUPER_SAVER)
                        scope.launch {
                            snackbarHostState.showSnackbar("通常状態への復元を実行しました")
                        }
                    }
                )

                NavTab.TIMERS -> TimerSettingsScreen(
                    settings = settings,
                    onUpdateSettings = { updated ->
                        app.store.saveSettings(updated)
                        onServiceAction(PowerTetherService.ACTION_SETTINGS_CHANGED)
                    }
                )

                NavTab.SUPER_SAVER -> SuperSaverSettingsScreen(
                    settings = settings,
                    mediaSnapshot = mediaSnapshot,
                    onUpdateSettings = { updated ->
                        app.store.saveSettings(updated)
                        onServiceAction(PowerTetherService.ACTION_SETTINGS_CHANGED)
                    },
                    onTestMediaResume = {
                        onServiceAction(PowerTetherService.ACTION_TEST_MEDIA_RESUME)
                        scope.launch {
                            snackbarHostState.showSnackbar("音楽の自動再生テストを開始しました（ログで結果を確認できます）")
                        }
                    },
                    onClearMediaSnapshot = {
                        app.store.clearMediaResumeSnapshot()
                        scope.launch {
                            snackbarHostState.showSnackbar("記憶していた再生情報をクリアしました")
                        }
                    }
                )

                NavTab.SETUP -> LogAndSetupScreen(
                    diagnostics = diagnostics,
                    logs = logs,
                    onRefreshDiagnostics = {
                        scope.launch {
                            diagnostics = app.rootController.checkDiagnostics(
                                packageName = app.packageName,
                                mediaPackageName = settings.mediaResumePackage,
                                notificationListenerComponent = listenerComponent
                            )
                            snackbarHostState.showSnackbar("システム診断を更新しました")
                        }
                    },
                    onGrantExemptions = {
                        scope.launch {
                            val notes = app.rootController.grantSystemExemptions(
                                packageName = app.packageName,
                                mediaPackageName = settings.mediaResumePackage,
                                notificationListenerComponent = listenerComponent
                            )
                            app.store.appendLog("INFO", "最適化除外適用: ${notes.joinToString(", ")}")
                            diagnostics = app.rootController.checkDiagnostics(
                                packageName = app.packageName,
                                mediaPackageName = settings.mediaResumePackage,
                                notificationListenerComponent = listenerComponent
                            )
                            snackbarHostState.showSnackbar(notes.joinToString(" / "))
                        }
                    },
                    onClearLogs = {
                        app.store.clearLogs()
                    }
                )
            }
        }
    }
}
