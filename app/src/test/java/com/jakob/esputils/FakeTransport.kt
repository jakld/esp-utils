package com.jakob.esputils

import com.jakob.esputils.device.DeviceTransport
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** Answers like the firmware does. */
class FakeTransport(private val answers: Boolean = true, private val protocol: Int = 1) : DeviceTransport {
    override val state = MutableStateFlow(LinkState.ABSENT)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val sent = mutableListOf<JSONObject>()
    var rescans = 0
    val rejected = mutableSetOf<String>()

    val types get() = sent.map { it.getString("t") }

    override fun start() = Unit
    override fun rescan(askForPermission: Boolean) {
        rescans++
    }

    override fun send(line: String) {
        val message = JSONObject(line)
        sent += message
        if (!answers) return
        val type = message.getString("t")
        if (type == "hello") lines.tryEmit("""{"t":"info","proto":$protocol,"fw":"1.0.0","board":"atoms3-lite","caps":[],"led":{"mode":"on","color":"112233","bri":50}}""")
        val id = message.optInt("id", -1)
        if (id >= 0) lines.tryEmit(if (type in rejected) """{"t":"err","id":$id,"code":"busy"}""" else """{"t":"ack","id":$id}""")
    }
}
