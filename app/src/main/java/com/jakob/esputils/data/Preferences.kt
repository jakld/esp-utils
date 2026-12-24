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
import com.jakob.esputils.device.DeviceKind
import com.jakob.esputils.device.LedConfig
import com.jakob.esputils.device.LedMode
import com.jakob.esputils.hid.KeyboardLayout
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.Locale

val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("settings")

/** Small things to remember between starts. What differs between devices is kept for each of them. */
class AppPreferences(private val store: DataStore<Preferences>, private val kind: DeviceKind = DeviceKind.ATOM_S3) {
    fun of(kind: DeviceKind) = AppPreferences(store, kind)

    /** Names from the time of only one device stay valid. */
    private fun name(base: String) = if (kind == DeviceKind.ATOM_S3) base else "${base}_${kind.name.lowercase()}"
    private val ledMode = stringPreferencesKey(name("led_mode"))
    private val ledColor = intPreferencesKey(name("led_color"))
    private val ledBrightness = intPreferencesKey(name("led_brightness"))
    private val remote = stringPreferencesKey(name("selected_remote"))
    private val button = stringPreferencesKey(name("selected_button"))

    /** The device that was on the screen last. */
    suspend fun lastDevice(): DeviceKind = read()[LAST_DEVICE].let { saved -> DeviceKind.entries.firstOrNull { it.name == saved } ?: DeviceKind.ATOM_S3 }

    suspend fun saveLastDevice(kind: DeviceKind) = edit { it[LAST_DEVICE] = kind.name }

    suspend fun radioSelection(): String? = read()[RADIO]

    suspend fun saveRadioSelection(id: String) = edit { it[RADIO] = id }

    suspend fun led(): LedConfig = read().let { p ->
        val default = LedConfig()
        LedConfig(
            mode = LedMode.entries.firstOrNull { it.wire == p[ledMode] } ?: default.mode,
            color = p[ledColor] ?: default.color,
            brightness = p[ledBrightness] ?: default.brightness,
        )
    }

    suspend fun saveLed(led: LedConfig) {
        edit {
            it[ledMode] = led.mode.wire
            it[ledColor] = led.color
            it[ledBrightness] = led.brightness
        }
    }

    /** Remote id and button name of the last chosen signal. */
    suspend fun selection(): Pair<String, String>? = read().let { p ->
        p[remote]?.let { id -> p[button]?.let { id to it } }
    }

    suspend fun saveSelection(remoteId: String, buttonName: String) {
        edit {
            it[remote] = remoteId
            it[button] = buttonName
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
        val LAYOUT = stringPreferencesKey("keyboard_layout")
        val LAST_DEVICE = stringPreferencesKey("last_device")
        val RADIO = stringPreferencesKey("selected_radio")
    }
}
