package com.jakob.esputils.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import kotlinx.coroutines.flow.first

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

/** Small things to remember between starts. */
class AppPreferences(private val context: Context) {
    suspend fun led(): LedConfig = context.store.data.first().let { p ->
        val default = LedConfig()
        LedConfig(
            mode = LedMode.entries.firstOrNull { it.wire == p[LED_MODE] } ?: default.mode,
            color = p[LED_COLOR] ?: default.color,
            brightness = p[LED_BRIGHTNESS] ?: default.brightness,
        )
    }

    suspend fun saveLed(led: LedConfig) {
        context.store.edit {
            it[LED_MODE] = led.mode.wire
            it[LED_COLOR] = led.color
            it[LED_BRIGHTNESS] = led.brightness
        }
    }

    /** Remote id and button name of the last chosen signal. */
    suspend fun selection(): Pair<String, String>? = context.store.data.first().let { p ->
        p[REMOTE]?.let { remote -> p[BUTTON]?.let { remote to it } }
    }

    suspend fun saveSelection(remoteId: String, button: String) {
        context.store.edit {
            it[REMOTE] = remoteId
            it[BUTTON] = button
        }
    }

    private companion object {
        val LED_MODE = stringPreferencesKey("led_mode")
        val LED_COLOR = intPreferencesKey("led_color")
        val LED_BRIGHTNESS = intPreferencesKey("led_brightness")
        val REMOTE = stringPreferencesKey("selected_remote")
        val BUTTON = stringPreferencesKey("selected_button")
    }
}
