package com.powertether.app.domain

sealed interface PowerEvent {
    data class ServiceStarted(
        val battery: BatteryInfo,
        val hadPersistedSnapshot: Boolean,
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent

    data class BatteryUpdated(
        val battery: BatteryInfo,
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent

    data class TimerExpired(
        val expectedPhase: PowerPhase,
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent

    data class PauseRequested(
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent

    data class ResumeRequested(
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent

    data class SettingsUpdated(
        val nowElapsedMs: Long,
        val nowWallMs: Long
    ) : PowerEvent
}

sealed interface PowerEffect {
    data class ScheduleAlarm(
        val triggerAtElapsedMs: Long,
        val expectedPhase: PowerPhase
    ) : PowerEffect

    data object CancelAlarm : PowerEffect

    data object EnterSuperSaver : PowerEffect

    data class ExitSuperSaver(val wakeScreen: Boolean) : PowerEffect

    data class ExecuteShutdown(val reason: String) : PowerEffect

    data class LogMessage(
        val level: String,
        val message: String
    ) : PowerEffect
}

data class TransitionResult(
    val nextState: PowerState,
    val effects: List<PowerEffect>
)

class PowerStateMachine {

    fun reduce(
        current: PowerState,
        event: PowerEvent,
        rawSettings: AppSettings
    ): TransitionResult {
        val settings = rawSettings.sanitized()
        return when (event) {
            is PowerEvent.ServiceStarted -> handleServiceStarted(event, settings)
            is PowerEvent.BatteryUpdated -> handleBatteryUpdated(current, event, settings)
            is PowerEvent.TimerExpired -> handleTimerExpired(current, event, settings)
            is PowerEvent.PauseRequested -> handlePauseRequested(current)
            is PowerEvent.ResumeRequested -> handleResumeRequested(current, event, settings)
            is PowerEvent.SettingsUpdated -> handleSettingsUpdated(current, event, settings)
        }
    }

    private fun handleServiceStarted(
        event: PowerEvent.ServiceStarted,
        settings: AppSettings
    ): TransitionResult {
        val effects = mutableListOf<PowerEffect>()
        if (event.hadPersistedSnapshot) {
            effects += PowerEffect.LogMessage(
                "WARN",
                "前回の省電力スナップショットが残存していたため自動復元を実行します"
            )
            effects += PowerEffect.ExitSuperSaver(
                wakeScreen = event.battery.isCharging && settings.wakeScreenOnCharge
            )
        }

        return if (event.battery.isCharging) {
            effects += PowerEffect.CancelAlarm
            effects += PowerEffect.LogMessage(
                "INFO",
                "監視開始: 給電中 (${event.battery.chargeSource}, ${formatPercent(event.battery.batteryPercent)})"
            )
            TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.CHARGING,
                    battery = event.battery,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = "給電状態で監視開始",
                    superSaverApplied = false
                ),
                effects = effects
            )
        } else {
            startUnpluggedSequence(
                battery = event.battery,
                nowElapsedMs = event.nowElapsedMs,
                nowWallMs = event.nowWallMs,
                settings = settings,
                baseEffects = effects,
                triggerLabel = "非給電状態で起動検知"
            )
        }
    }

    private fun handleBatteryUpdated(
        current: PowerState,
        event: PowerEvent.BatteryUpdated,
        settings: AppSettings
    ): TransitionResult {
        val battery = event.battery
        if (current.phase == PowerPhase.SHUTTING_DOWN) {
            return TransitionResult(
                nextState = current.copy(battery = battery),
                effects = emptyList()
            )
        }

        if (current.phase == PowerPhase.PAUSED) {
            val reconnected = !current.battery.isCharging && battery.isCharging
            if (reconnected && settings.autoResumePauseOnCharge) {
                return TransitionResult(
                    nextState = PowerState(
                        phase = PowerPhase.CHARGING,
                        battery = battery,
                        scheduledDeadlineElapsedMs = null,
                        scheduledDeadlineWallMs = null,
                        lastTransitionReason = "給電復帰により一時停止を自動解除",
                        superSaverApplied = false
                    ),
                    effects = listOf(
                        PowerEffect.CancelAlarm,
                        PowerEffect.LogMessage("INFO", "給電復帰を検知し、一時停止を自動解除しました")
                    )
                )
            }
            return TransitionResult(
                nextState = current.copy(battery = battery),
                effects = emptyList()
            )
        }

        // Power restored while in any unplugged countdown or super saver phase
        if (battery.isCharging) {
            if (current.phase == PowerPhase.CHARGING) {
                return TransitionResult(
                    nextState = current.copy(battery = battery),
                    effects = emptyList()
                )
            }
            val effects = mutableListOf<PowerEffect>(PowerEffect.CancelAlarm)
            val reason = when (current.phase) {
                PowerPhase.DEBOUNCING -> "チャタリング猶予中に給電復帰（キャンセル）"
                PowerPhase.WAITING_SUPER_SAVER -> "超省電力待機中に給電復帰"
                PowerPhase.SUPER_SAVER -> "超省電力モードから給電復帰（自動復元）"
                else -> "給電復帰"
            }
            if (current.superSaverApplied) {
                effects += PowerEffect.ExitSuperSaver(wakeScreen = settings.wakeScreenOnCharge)
            }
            effects += PowerEffect.LogMessage(
                "INFO",
                "$reason (${battery.chargeSource}, ${formatPercent(battery.batteryPercent)})"
            )
            return TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.CHARGING,
                    battery = battery,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = reason,
                    superSaverApplied = false
                ),
                effects = effects
            )
        }

        // Unplugged path
        if (isLowBatteryTriggered(battery, settings)) {
            val reason = "低バッテリー保護発動 (${battery.batteryPercent}% <= ${settings.lowBatteryThresholdPercent}%)"
            return TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.SHUTTING_DOWN,
                    battery = battery,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = reason,
                    superSaverApplied = current.superSaverApplied
                ),
                effects = listOf(
                    PowerEffect.CancelAlarm,
                    PowerEffect.LogMessage("WARN", "$reason: 即時シャットダウンを実行します"),
                    PowerEffect.ExecuteShutdown(reason)
                )
            )
        }

        if (current.phase == PowerPhase.CHARGING) {
            return startUnpluggedSequence(
                battery = battery,
                nowElapsedMs = event.nowElapsedMs,
                nowWallMs = event.nowWallMs,
                settings = settings,
                baseEffects = emptyList(),
                triggerLabel = "USB給電断を検知"
            )
        }

        return TransitionResult(
            nextState = current.copy(battery = battery),
            effects = emptyList()
        )
    }

    private fun handleTimerExpired(
        current: PowerState,
        event: PowerEvent.TimerExpired,
        settings: AppSettings
    ): TransitionResult {
        if (current.phase != event.expectedPhase) {
            return TransitionResult(current, emptyList())
        }

        return when (current.phase) {
            PowerPhase.DEBOUNCING -> {
                val delayMs = settings.superSaverDelaySeconds * 1000L
                val deadlineElapsed = event.nowElapsedMs + delayMs
                val deadlineWall = event.nowWallMs + delayMs
                val reason = "給電断確定: ${settings.superSaverDelaySeconds}秒後に超省電力へ移行"
                TransitionResult(
                    nextState = current.copy(
                        phase = PowerPhase.WAITING_SUPER_SAVER,
                        scheduledDeadlineElapsedMs = deadlineElapsed,
                        scheduledDeadlineWallMs = deadlineWall,
                        lastTransitionReason = reason
                    ),
                    effects = listOf(
                        PowerEffect.ScheduleAlarm(deadlineElapsed, PowerPhase.WAITING_SUPER_SAVER),
                        PowerEffect.LogMessage("INFO", reason)
                    )
                )
            }

            PowerPhase.WAITING_SUPER_SAVER -> {
                val delayMs = settings.shutdownDelaySeconds * 1000L
                val deadlineElapsed = event.nowElapsedMs + delayMs
                val deadlineWall = event.nowWallMs + delayMs
                val reason = "超省電力モード移行: ${settings.shutdownDelaySeconds}秒後にシャットダウン"
                TransitionResult(
                    nextState = current.copy(
                        phase = PowerPhase.SUPER_SAVER,
                        scheduledDeadlineElapsedMs = deadlineElapsed,
                        scheduledDeadlineWallMs = deadlineWall,
                        lastTransitionReason = reason,
                        superSaverApplied = true
                    ),
                    effects = listOf(
                        PowerEffect.EnterSuperSaver,
                        PowerEffect.ScheduleAlarm(deadlineElapsed, PowerPhase.SUPER_SAVER),
                        PowerEffect.LogMessage("INFO", reason)
                    )
                )
            }

            PowerPhase.SUPER_SAVER -> {
                val reason = "超省電力タイマー満了によりシャットダウン"
                TransitionResult(
                    nextState = current.copy(
                        phase = PowerPhase.SHUTTING_DOWN,
                        scheduledDeadlineElapsedMs = null,
                        scheduledDeadlineWallMs = null,
                        lastTransitionReason = reason
                    ),
                    effects = listOf(
                        PowerEffect.CancelAlarm,
                        PowerEffect.LogMessage("WARN", reason),
                        PowerEffect.ExecuteShutdown(reason)
                    )
                )
            }

            else -> TransitionResult(current, emptyList())
        }
    }

    private fun handlePauseRequested(current: PowerState): TransitionResult {
        if (current.phase == PowerPhase.PAUSED || current.phase == PowerPhase.SHUTTING_DOWN) {
            return TransitionResult(current, emptyList())
        }

        val effects = mutableListOf<PowerEffect>(PowerEffect.CancelAlarm)
        if (current.superSaverApplied) {
            effects += PowerEffect.ExitSuperSaver(wakeScreen = false)
        }
        effects += PowerEffect.LogMessage("INFO", "手動一時停止を有効にしました（タイマー・シャットダウン停止）")

        return TransitionResult(
            nextState = current.copy(
                phase = PowerPhase.PAUSED,
                scheduledDeadlineElapsedMs = null,
                scheduledDeadlineWallMs = null,
                lastTransitionReason = "手動一時停止中",
                superSaverApplied = false
            ),
            effects = effects
        )
    }

    private fun handleResumeRequested(
        current: PowerState,
        event: PowerEvent.ResumeRequested,
        settings: AppSettings
    ): TransitionResult {
        if (current.phase != PowerPhase.PAUSED) {
            return TransitionResult(current, emptyList())
        }

        return if (current.battery.isCharging) {
            TransitionResult(
                nextState = current.copy(
                    phase = PowerPhase.CHARGING,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = "監視を再開（給電中）",
                    superSaverApplied = false
                ),
                effects = listOf(
                    PowerEffect.CancelAlarm,
                    PowerEffect.LogMessage("INFO", "監視を再開しました（現在給電中）")
                )
            )
        } else {
            startUnpluggedSequence(
                battery = current.battery,
                nowElapsedMs = event.nowElapsedMs,
                nowWallMs = event.nowWallMs,
                settings = settings,
                baseEffects = emptyList(),
                triggerLabel = "監視再開（現在非給電）"
            )
        }
    }

    private fun handleSettingsUpdated(
        current: PowerState,
        event: PowerEvent.SettingsUpdated,
        settings: AppSettings
    ): TransitionResult {
        if (current.phase == PowerPhase.PAUSED ||
            current.phase == PowerPhase.CHARGING ||
            current.phase == PowerPhase.SHUTTING_DOWN
        ) {
            return TransitionResult(current, emptyList())
        }

        if (isLowBatteryTriggered(current.battery, settings)) {
            val reason = "設定更新により低バッテリー保護発動 (${current.battery.batteryPercent}% <= ${settings.lowBatteryThresholdPercent}%)"
            return TransitionResult(
                nextState = current.copy(
                    phase = PowerPhase.SHUTTING_DOWN,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = reason
                ),
                effects = listOf(
                    PowerEffect.CancelAlarm,
                    PowerEffect.LogMessage("WARN", reason),
                    PowerEffect.ExecuteShutdown(reason)
                )
            )
        }

        val newDelaySeconds = when (current.phase) {
            PowerPhase.DEBOUNCING -> settings.debounceSeconds
            PowerPhase.WAITING_SUPER_SAVER -> settings.superSaverDelaySeconds
            PowerPhase.SUPER_SAVER -> settings.shutdownDelaySeconds
            else -> return TransitionResult(current, emptyList())
        }

        if (current.phase == PowerPhase.DEBOUNCING && newDelaySeconds == 0) {
            return handleTimerExpired(
                current = current,
                event = PowerEvent.TimerExpired(
                    expectedPhase = PowerPhase.DEBOUNCING,
                    nowElapsedMs = event.nowElapsedMs,
                    nowWallMs = event.nowWallMs
                ),
                settings = settings
            )
        }

        val delayMs = newDelaySeconds * 1000L
        val deadlineElapsed = event.nowElapsedMs + delayMs
        val deadlineWall = event.nowWallMs + delayMs
        return TransitionResult(
            nextState = current.copy(
                scheduledDeadlineElapsedMs = deadlineElapsed,
                scheduledDeadlineWallMs = deadlineWall,
                lastTransitionReason = "設定変更に伴いタイマーを再設定 (${newDelaySeconds}秒)"
            ),
            effects = listOf(
                PowerEffect.ScheduleAlarm(deadlineElapsed, current.phase),
                PowerEffect.LogMessage("INFO", "設定更新を反映しタイマーを再設定しました (${newDelaySeconds}秒)")
            )
        )
    }

    private fun startUnpluggedSequence(
        battery: BatteryInfo,
        nowElapsedMs: Long,
        nowWallMs: Long,
        settings: AppSettings,
        baseEffects: List<PowerEffect>,
        triggerLabel: String
    ): TransitionResult {
        val effects = baseEffects.toMutableList()
        if (isLowBatteryTriggered(battery, settings)) {
            val reason = "$triggerLabel / 低バッテリー保護 (${battery.batteryPercent}% <= ${settings.lowBatteryThresholdPercent}%)"
            effects += PowerEffect.CancelAlarm
            effects += PowerEffect.LogMessage("WARN", "$reason: 即時シャットダウンを実行します")
            effects += PowerEffect.ExecuteShutdown(reason)
            return TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.SHUTTING_DOWN,
                    battery = battery,
                    scheduledDeadlineElapsedMs = null,
                    scheduledDeadlineWallMs = null,
                    lastTransitionReason = reason,
                    superSaverApplied = false
                ),
                effects = effects
            )
        }

        return if (settings.debounceSeconds > 0) {
            val delayMs = settings.debounceSeconds * 1000L
            val deadlineElapsed = nowElapsedMs + delayMs
            val deadlineWall = nowWallMs + delayMs
            val reason = "$triggerLabel: チャタリング猶予 ${settings.debounceSeconds}秒"
            effects += PowerEffect.ScheduleAlarm(deadlineElapsed, PowerPhase.DEBOUNCING)
            effects += PowerEffect.LogMessage("INFO", reason)
            TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.DEBOUNCING,
                    battery = battery,
                    scheduledDeadlineElapsedMs = deadlineElapsed,
                    scheduledDeadlineWallMs = deadlineWall,
                    lastTransitionReason = reason,
                    superSaverApplied = false
                ),
                effects = effects
            )
        } else {
            val delayMs = settings.superSaverDelaySeconds * 1000L
            val deadlineElapsed = nowElapsedMs + delayMs
            val deadlineWall = nowWallMs + delayMs
            val reason = "$triggerLabel: ${settings.superSaverDelaySeconds}秒後に超省電力へ移行"
            effects += PowerEffect.ScheduleAlarm(deadlineElapsed, PowerPhase.WAITING_SUPER_SAVER)
            effects += PowerEffect.LogMessage("INFO", reason)
            TransitionResult(
                nextState = PowerState(
                    phase = PowerPhase.WAITING_SUPER_SAVER,
                    battery = battery,
                    scheduledDeadlineElapsedMs = deadlineElapsed,
                    scheduledDeadlineWallMs = deadlineWall,
                    lastTransitionReason = reason,
                    superSaverApplied = false
                ),
                effects = effects
            )
        }
    }

    private fun isLowBatteryTriggered(battery: BatteryInfo, settings: AppSettings): Boolean {
        return settings.lowBatteryShutdownEnabled &&
            !battery.isCharging &&
            battery.batteryPercent in 0..settings.lowBatteryThresholdPercent
    }

    private fun formatPercent(percent: Int): String {
        return if (percent >= 0) "${percent}%" else "不明"
    }
}
