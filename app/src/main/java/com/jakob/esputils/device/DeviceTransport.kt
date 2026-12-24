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

    /** The same, for a device that already knows another phone and needs more than a touch. */
    HOLD_BUTTON,
    PAIRING,
    PAIRING_FAILED,

    /** This phone is paired, but the device has forgotten it. Only the system settings can solve that. */
    FORGOTTEN,
    CONNECTING,
    OPEN,
}

/** Looks for the devices and hands out one connection for each. */
interface DeviceHub {
    fun start()
    fun transport(kind: DeviceKind): DeviceTransport

    /** Searching costs battery, so it only happens while the app is [visible]. Connections stay. */
    fun setVisible(visible: Boolean)

    /** The device on the screen. It is searched for until it is found, others only for a moment. */
    fun focus(kind: DeviceKind)
}

/** Carries text lines to and from one device. */
interface DeviceTransport {
    val state: StateFlow<LinkState>
    val lines: Flow<String>

    /** A number for the open connection, another one for each. Set before [state] says [LinkState.OPEN]. */
    val connection: StateFlow<Int>

    /** Tries again now, e.g. after a refused pairing. */
    fun retry()

    /** Ends a connection that does not answer and starts over. */
    fun reconnect()

    /** Queued, sent in order, dropped if [connection] is no longer the open one. */
    fun send(line: String, connection: Int)
}
