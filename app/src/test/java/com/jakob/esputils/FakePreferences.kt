package com.jakob.esputils

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.jakob.esputils.data.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/** Settings that only exist in memory. */
object FakePreferences {
    fun create() = AppPreferences(object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    })
}
