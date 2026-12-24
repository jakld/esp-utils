package com.jakob.esputils.feature.led

import com.jakob.esputils.data.AppPreferences
import com.jakob.esputils.device.DeviceSession
import com.jakob.esputils.device.DeviceState
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The device keeps the LED settings itself; the app mirrors them and remembers them for its own colours.
 * What was changed while nothing was plugged in is sent as soon as a device is there.
 */
class LedController(private val session: DeviceSession, private val prefs: AppPreferences, private val scope: CoroutineScope) {
    private val _config = MutableStateFlow(LedConfig())
    val config: StateFlow<LedConfig> = _config.asStateFlow()

    private var changedOffline: LedConfig? = null
    private val outgoing = MutableStateFlow<LedConfig?>(null)

    fun start() {
        scope.launch {
            _config.value = prefs.led()
            session.state.collect { state ->
                if (state is DeviceState.Ready) {
                    changedOffline?.let { changed ->
                        // The effect is only known to a connected device.
                        val config = changed.copy(effect = changed.effect ?: state.info.led.effect)
                        _config.value = config
                        changedOffline = null
                        session.post(Wire.led(config))
                        return@collect
                    }
                    outgoing.value = null
                    _config.value = state.info.led
                    prefs.saveLed(state.info.led)
                }
            }
        }
        scope.launch {
            // Conflated: a dragged slider sends as fast as useful, and always the last value.
            outgoing.collect { config ->
                if (config != null) {
                    session.post(Wire.led(config))
                    delay(SEND_INTERVAL_MS)
                }
            }
        }
        scope.launch {
            outgoing.collectLatest { config ->
                delay(SAVE_DELAY_MS)
                if (config != null) prefs.saveLed(config)
            }
        }
    }

    fun update(config: LedConfig) {
        _config.value = config
        outgoing.value = config
        if (session.state.value !is DeviceState.Ready) changedOffline = config
    }

    private companion object {
        const val SEND_INTERVAL_MS = 33L
        const val SAVE_DELAY_MS = 500L
    }
}
