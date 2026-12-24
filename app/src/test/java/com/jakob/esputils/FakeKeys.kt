package com.jakob.esputils

import com.jakob.esputils.device.DeviceKeys

/** [readable] false: the storage of the phone is broken. */
class FakeKeys(vararg keys: String, private val readable: Boolean = true) : DeviceKeys {
    val saved = keys.toMutableSet()
    override suspend fun known() = if (readable) saved.toSet() else null
    override suspend fun remember(key: String) {
        saved += key
    }
}
