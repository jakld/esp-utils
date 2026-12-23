package com.jakob.esputils.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class LinkState {
    BLUETOOTH_OFF,
    NEEDS_PERMISSION,

    /** Up to Android 11 nothing is found while location is switched off. */
    LOCATION_OFF,
    SEARCHING,

    /** A device is there, but does not know this phone. It has to be touched before it accepts one. */
    PRESS_BUTTON,

    /** The same, for a device that already knows another phone: its button must be held while plugging in. */
    HOLD_BUTTON,
    PAIRING,
    PAIRING_FAILED,

    /** This phone is paired, but the device has forgotten it. Only the system settings can solve that. */
    FORGOTTEN,
    CONNECTING,
    OPEN,
}

/** Carries text lines to and from the device, and keeps looking for it. */
interface DeviceTransport {
    val state: StateFlow<LinkState>
    val lines: Flow<String>

    fun start()

    /** Searching costs battery, so it only happens while the app is [visible]. A connection stays. */
    fun setVisible(visible: Boolean)

    /** Tries again now, e.g. after a refused pairing. */
    fun retry()

    /** Ends a connection that does not answer and starts over. */
    fun reconnect()

    /** Queued, sent in order, dropped while not [LinkState.OPEN]. */
    fun send(line: String)
}
