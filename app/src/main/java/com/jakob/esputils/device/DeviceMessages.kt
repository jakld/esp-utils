package com.jakob.esputils.device

import com.jakob.esputils.ir.IrWave
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class LedMode(val wire: String) { ON("on"), DIP("dip"), FLASH("flash") }

/** What the light ring of the T-Embed does. */
enum class LedEffect(val wire: String) { SOLID("solid"), BREATHE("breathe"), COMET("comet"), RAINBOW("rainbow"), KNOB("knob") }

/** [color] is 0xRRGGBB, [brightness] 0..255. [effect] only exists for a ring of LEDs. */
data class LedConfig(val mode: LedMode = LedMode.ON, val color: Int = 0x2BE8C8, val brightness: Int = 90, val effect: LedEffect? = null)

/** The device as keyboard and mouse. [host]: a computer has recognised it. [capsLock] is what that computer reports. */
data class HidState(val on: Boolean = false, val host: Boolean = false, val capsLock: Boolean = false)

/** [minutes]: until empty, or until full while charging. [sleepMinutes]: switches off after that long without use, 0 never. */
data class PowerState(
    val percent: Int? = null,
    val millivolts: Int = 0,
    val milliamps: Int = 0,
    val minutes: Int? = null,
    val usb: Boolean = false,
    val charging: Boolean = false,
    val full: Boolean = false,
    val sleepMinutes: Int = 0,
)

/** The display: [brightness] 1..16 and the user's own [text]. */
data class PanelConfig(val brightness: Int = 11, val text: String = "")

/** What turning the knob does while the device is a keyboard and mouse. */
enum class KnobMode(val wire: String) { VOLUME("volume"), SCROLL("scroll"), SLIDES("slides") }

data class DeviceInfo(
    val protocol: Int,
    val firmware: String,
    val board: String,
    val capabilities: Set<String>,
    val led: LedConfig,
    /** Differs after every start of the chip, which forgets the armed signal. */
    val boot: Long = 0,
    val hid: HidState = HidState(),
    val power: PowerState? = null,
    val panel: PanelConfig = PanelConfig(),
    val knob: KnobMode = KnobMode.VOLUME,
    /** Tells whether the favourites on the device are the ones of this app. */
    val favourites: Long = 0,
    val radioPower: Int = 1,
)

enum class SendSource { APP, BUTTON }

sealed interface DeviceMessage {
    data class Info(val info: DeviceInfo) : DeviceMessage

    /** The answer to a request. [data] is there if it is more than a yes. */
    data class Reply(val id: Int, val error: String?, val data: JSONObject? = null) : DeviceMessage
    data class Button(val down: Boolean) : DeviceMessage
    data class SendStarted(val source: SendSource, val tag: Int = 0) : DeviceMessage
    data class SendEnded(val source: SendSource, val frames: Int) : DeviceMessage
    data class Learned(val timings: List<Int>) : DeviceMessage
    data object LearnTimeout : DeviceMessage
    data class Hid(val state: HidState) : DeviceMessage

    /** Everything that was waiting to be typed is out, or was dropped. */
    data object Typed : DeviceMessage
    data class Power(val state: PowerState) : DeviceMessage
    data class Knob(val steps: Int) : DeviceMessage

    /** Anything else, for the module that knows the [type]. */
    data class Module(val type: String, val data: JSONObject) : DeviceMessage
}

object Wire {
    const val PROTOCOL = 2
    private const val MAX_LABEL = 60

    /** A name for the display of the device, which takes this many bytes. Only whole characters. */
    fun label(name: String): String {
        var end = 0
        var bytes = 0
        while (end < name.length) {
            val code = name.codePointAt(end)
            bytes += if (code < 0x80) 1 else if (code < 0x800) 2 else if (code < 0x10000) 3 else 4
            if (bytes > MAX_LABEL) break
            end += Character.charCount(code)
        }
        return name.substring(0, end)
    }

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
                "power.state" -> DeviceMessage.Power(power(json))
                "knob" -> DeviceMessage.Knob(json.optInt("d"))
                else -> if (json.has("id")) DeviceMessage.Reply(json.getInt("id"), null, json) else DeviceMessage.Module(json.getString("t"), json)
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
                effect = LedEffect.entries.firstOrNull { it.wire == led.optString("fx") },
            ),
            boot = json.optLong("boot"),
            hid = json.optJSONObject("hid")?.let(::hid) ?: HidState(),
            power = json.optJSONObject("power")?.let(::power),
            panel = json.optJSONObject("screen")?.let { PanelConfig(it.optInt("bri", 11), it.optString("text")) } ?: PanelConfig(),
            knob = KnobMode.entries.firstOrNull { it.wire == json.optString("knob") } ?: KnobMode.VOLUME,
            favourites = json.optLong("fav"),
            radioPower = json.optJSONObject("sub")?.optInt("power", 1) ?: 1,
        )
    }

    private fun power(json: JSONObject) = PowerState(
        percent = if (json.has("pct")) json.getInt("pct") else null,
        millivolts = json.optInt("mv"),
        milliamps = json.optInt("ma"),
        minutes = if (json.has("min")) json.getInt("min") else null,
        usb = json.optBoolean("usb"),
        charging = json.optBoolean("chg"),
        full = json.optBoolean("full"),
        sleepMinutes = json.optInt("sleep"),
    )

    private fun hid(json: JSONObject) = HidState(json.optBoolean("on"), json.optBoolean("host"), json.optBoolean("caps"))

    fun message(type: String, build: JSONObject.() -> Unit = {}): JSONObject = JSONObject().put("t", type).apply(build)

    fun led(config: LedConfig): JSONObject = message("led.set") {
        put("mode", config.mode.wire)
        put("color", "%06X".format(config.color and 0xFFFFFF))
        put("bri", config.brightness)
        config.effect?.let { put("fx", it.wire) }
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
