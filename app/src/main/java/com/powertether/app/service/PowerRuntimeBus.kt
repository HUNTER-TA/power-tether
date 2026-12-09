package com.powertether.app.service

import com.powertether.app.domain.PowerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PowerRuntimeBus {
    private val _state = MutableStateFlow(PowerState())
    val state: StateFlow<PowerState> = _state.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    fun updateState(newState: PowerState) {
        _state.value = newState
    }

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }
}
