package com.jakob.esputils.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class LinkState { ABSENT, NEEDS_PERMISSION, OPENING, OPEN, FAILED }

/** Carries text lines to and from the device. */
interface DeviceTransport {
    val state: StateFlow<LinkState>
    val lines: Flow<String>

    fun start()

    /** Looks for the device again, e.g. after the user granted access or came back to the app. */
    fun rescan(askForPermission: Boolean)

    /** Queued, sent in order, dropped while not [LinkState.OPEN]. */
    fun send(line: String)
}
