package com.jakob.esputils.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.hid.KeyboardLayout
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.Locale

val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("settings")

/** Small things to remember between starts. */
class AppPreferences(private val store: DataStore<Preferences>) {
    suspend fun led(): LedConfig = read().let { p ->
        val default = LedConfig()
        LedConfig(
            mode = LedMode.entries.firstOrNull { it.wire == p[LED_MODE] } ?: default.mode,
            color = p[LED_COLOR] ?: default.color,
            brightness = p[LED_BRIGHTNESS] ?: default.brightness,
        )
    }

    suspend fun saveLed(led: LedConfig) {
        edit {
            it[LED_MODE] = led.mode.wire
            it[LED_COLOR] = led.color
            it[LED_BRIGHTNESS] = led.brightness
        }
    }

    /** Remote id and button name of the last chosen signal. */
    suspend fun selection(): Pair<String, String>? = read().let { p ->
        p[REMOTE]?.let { remote -> p[BUTTON]?.let { remote to it } }
    }

    suspend fun saveSelection(remoteId: String, button: String) {
        edit {
            it[REMOTE] = remoteId
            it[BUTTON] = button
        }
    }

    /** The layout of the computer. Most likely the one that belongs to the language of the phone. */
    suspend fun layout(): KeyboardLayout = read()[LAYOUT].let { saved ->
        KeyboardLayout.entries.firstOrNull { it.name == saved }
            ?: if (Locale.getDefault().language == "de") KeyboardLayout.GERMAN else KeyboardLayout.US
    }

    suspend fun saveLayout(layout: KeyboardLayout) = edit { it[LAYOUT] = layout.name }

    // Nothing in here is worth a crash: a full or broken storage only means that defaults come back.
    private suspend fun read(): Preferences = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.first()

    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            store.edit { change(it) }
        } catch (_: IOException) {
        }
    }

    private companion object {
        val LED_MODE = stringPreferencesKey("led_mode")
        val LED_COLOR = intPreferencesKey("led_color")
        val LED_BRIGHTNESS = intPreferencesKey("led_brightness")
        val REMOTE = stringPreferencesKey("selected_remote")
        val BUTTON = stringPreferencesKey("selected_button")
        val LAYOUT = stringPreferencesKey("keyboard_layout")
    }
}
