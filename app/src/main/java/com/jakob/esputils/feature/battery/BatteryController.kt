package com.jakob.esputils.feature.battery

import com.jakob.esputils.device.DeviceMessage
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.PowerState
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BatteryController(private val session: DeviceSession, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<PowerState?>(null)

    /** Null while it is not connected, or for a device without a battery. */
    val state: StateFlow<PowerState?> = _state.asStateFlow()

    fun start() {
        scope.launch { session.state.collect { _state.value = (it as? DeviceState.Ready)?.info?.power } }
        scope.launch { session.events.collect { if (it is DeviceMessage.Power) _state.value = it.state } }
    }

    /** Switches off by itself after that many [minutes] without use on battery, 0 for never. */
    fun setSleep(minutes: Int) {
        _state.value = _state.value?.copy(sleepMinutes = minutes)
        session.post(Wire.message("power.set") { put("sleep", minutes) })
    }

    fun turnOff() {
        scope.launch { session.request(Wire.message("power.off")) }
    }
}
