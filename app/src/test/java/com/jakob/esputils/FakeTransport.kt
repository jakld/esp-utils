package com.jakob.esputils

import com.jakob.esputils.device.DeviceTransport
import com.jakob.esputils.device.LinkState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** Answers like the firmware does. */
class FakeTransport(private val answers: Boolean = true, private val protocol: Int = 2) : DeviceTransport {
    override val state = MutableStateFlow(LinkState.SEARCHING)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val sent = mutableListOf<JSONObject>()
    var reconnects = 0

    /** Error codes for messages that are refused. */
    val rejected = mutableMapOf<String, String>()
    var hid = false
    val capabilities = mutableListOf("hid")
    var favourites = 0L

    val types get() = sent.map { it.getString("t") }

    override fun retry() = Unit
    override fun reconnect() {
        reconnects++
        state.value = LinkState.SEARCHING
    }

    override fun send(line: String) {
        val message = JSONObject(line)
        sent += message
        if (!answers) return
        val type = message.getString("t")
        if (type == "hello") {
            lines.tryEmit(
                """{"t":"info","proto":$protocol,"fw":"2.0.0","board":"atoms3-lite","fav":$favourites,"caps":["${capabilities.joinToString("\",\"")}"],"led":{"mode":"on","color":"112233","bri":50},"hid":{"on":$hid,"host":$hid,"caps":false}}""",
            )
        }
        val id = message.optInt("id", -1)
        if (id >= 0) lines.tryEmit(rejected[type]?.let { """{"t":"err","id":$id,"code":"$it"}""" } ?: """{"t":"ack","id":$id}""")
    }
}
