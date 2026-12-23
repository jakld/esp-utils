package com.jakob.esputils.device

import com.jakob.esputils.ir.IrWave
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class LedMode(val wire: String) { ON("on"), DIP("dip"), FLASH("flash") }

/** [color] is 0xRRGGBB, [brightness] 0..255. */
data class LedConfig(val mode: LedMode = LedMode.ON, val color: Int = 0x2BE8C8, val brightness: Int = 90)

/** The device as keyboard and mouse. [host]: a computer has recognised it. [capsLock] is what that computer reports. */
data class HidState(val on: Boolean = false, val host: Boolean = false, val capsLock: Boolean = false)

data class DeviceInfo(
    val protocol: Int,
    val firmware: String,
    val board: String,
    val capabilities: Set<String>,
    val led: LedConfig,
    /** Differs after every start of the chip, which forgets the armed signal. */
    val boot: Long = 0,
    val hid: HidState = HidState(),
)

enum class SendSource { APP, BUTTON }

sealed interface DeviceMessage {
    data class Info(val info: DeviceInfo) : DeviceMessage
    data class Reply(val id: Int, val error: String?) : DeviceMessage
    data class Button(val down: Boolean) : DeviceMessage
    data class SendStarted(val source: SendSource, val tag: Int = 0) : DeviceMessage
    data class SendEnded(val source: SendSource, val frames: Int) : DeviceMessage
    data class Learned(val timings: List<Int>) : DeviceMessage
    data object LearnTimeout : DeviceMessage
    data class Hid(val state: HidState) : DeviceMessage

    /** Everything that was waiting to be typed is out, or was dropped. */
    data object Typed : DeviceMessage
}

object Wire {
    const val PROTOCOL = 2

    /** Null for anything that is not a known message, such as boot output of the chip. */
    fun parse(line: String): DeviceMessage? {
        if (!line.startsWith("{")) return null
        return try {
            val json = JSONObject(line)
            when (json.getString("t")) {
                "info" -> DeviceMessage.Info(info(json))
                "ack" -> DeviceMessage.Reply(json.getInt("id"), null)
                "err" -> DeviceMessage.Reply(json.optInt("id", -1), json.optString("code", "unknown"))
                "button" -> DeviceMessage.Button(json.getBoolean("down"))
                "ir.sent" -> {
                    val source = if (json.getString("src") == "button") SendSource.BUTTON else SendSource.APP
                    if (json.getString("phase") == "start") DeviceMessage.SendStarted(source, json.optInt("tag"))
                    else DeviceMessage.SendEnded(source, json.optInt("n", 1))
                }
                "ir.learned" -> json.getJSONArray("raw").let { raw -> DeviceMessage.Learned(List(raw.length()) { raw.getInt(it) }) }
                "ir.learn_timeout" -> DeviceMessage.LearnTimeout
                "hid.state" -> DeviceMessage.Hid(hid(json))
                "hid.typed" -> DeviceMessage.Typed
                else -> null
            }
        } catch (_: JSONException) {
            null
        }
    }

    private fun info(json: JSONObject): DeviceInfo {
        val caps = json.optJSONArray("caps") ?: JSONArray()
        val led = json.optJSONObject("led") ?: JSONObject()
        return DeviceInfo(
            protocol = json.getInt("proto"),
            firmware = json.optString("fw"),
            board = json.optString("board"),
            capabilities = (0 until caps.length()).mapTo(mutableSetOf()) { caps.getString(it) },
            led = LedConfig(
                mode = LedMode.entries.firstOrNull { it.wire == led.optString("mode") } ?: LedMode.ON,
                color = led.optString("color").toIntOrNull(16) ?: LedConfig().color,
                brightness = led.optInt("bri", LedConfig().brightness).coerceIn(0, 255),
            ),
            boot = json.optLong("boot"),
            hid = json.optJSONObject("hid")?.let(::hid) ?: HidState(),
        )
    }

    private fun hid(json: JSONObject) = HidState(json.optBoolean("on"), json.optBoolean("host"), json.optBoolean("caps"))

    fun message(type: String, build: JSONObject.() -> Unit = {}): JSONObject = JSONObject().put("t", type).apply(build)

    fun led(config: LedConfig): JSONObject = message("led.set") {
        put("mode", config.mode.wire)
        put("color", "%06X".format(config.color and 0xFFFFFF))
        put("bri", config.brightness)
    }

    /** [tag] comes back in [DeviceMessage.SendStarted]. */
    fun wave(wave: IrWave, tag: Int = 0): JSONObject = JSONObject()
        .put("tag", tag)
        .put("hz", wave.carrierHz)
        .put("duty", wave.dutyPercent)
        .put("min", wave.minRepeats)
        .put("frames", JSONArray(wave.frames.map { frame ->
            JSONObject().put("once", JSONArray(frame.once)).apply {
                if (frame.repeat.isNotEmpty()) put("rep", JSONArray(frame.repeat))
            }
        }))
}
