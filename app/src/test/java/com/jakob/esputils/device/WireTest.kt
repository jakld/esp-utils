package com.jakob.esputils.device

import com.jakob.esputils.ir.IrCode
import com.jakob.esputils.ir.IrProtocol
import com.jakob.esputils.ir.toWave
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    @Test
    fun `reads the info message`() {
        val message = Wire.parse("""{"t":"info","proto":1,"fw":"1.0.0","board":"atoms3-lite","caps":["button","led"],"led":{"mode":"dip","color":"FF8000","bri":120},"armed":false}""")
        assertEquals(
            DeviceMessage.Info(DeviceInfo(1, "1.0.0", "atoms3-lite", setOf("button", "led"), LedConfig(LedMode.DIP, 0xFF8000, 120))),
            message,
        )
    }

    @Test
    fun `ignores everything that is no message`() {
        listOf("", "ESP-ROM:esp32s3", "{", "{}", """{"t":"ack"}""", """{"t":"button"}""", """{"t":"ir.learned","raw":["x"]}""")
            .forEach { assertNull(it, Wire.parse(it)) }
    }

    @Test
    fun `reads events`() {
        assertEquals(DeviceMessage.Reply(4, null), Wire.parse("""{"t":"ack","id":4}"""))
        assertEquals(DeviceMessage.Reply(4, "bad_signal"), Wire.parse("""{"t":"err","id":4,"code":"bad_signal"}"""))
        assertEquals(DeviceMessage.SendStarted(SendSource.BUTTON), Wire.parse("""{"t":"ir.sent","src":"button","phase":"start"}"""))
        assertEquals(DeviceMessage.SendEnded(SendSource.APP, 3), Wire.parse("""{"t":"ir.sent","src":"app","phase":"end","n":3}"""))
        assertEquals(DeviceMessage.Learned(listOf(9000, 4500, 560)), Wire.parse("""{"t":"ir.learned","raw":[9000,4500,560]}"""))
    }

    @Test
    fun `reads the state of keyboard and mouse`() {
        val info = Wire.parse("""{"t":"info","proto":2,"hid":{"on":true,"host":true,"caps":false}}""") as DeviceMessage.Info
        assertEquals(HidState(on = true, host = true), info.info.hid)
        assertEquals(DeviceMessage.Hid(HidState(on = true, host = false, capsLock = true)), Wire.parse("""{"t":"hid.state","on":true,"host":false,"caps":true}"""))
        assertEquals(DeviceMessage.Typed, Wire.parse("""{"t":"hid.typed","ok":true}"""))
    }

    @Test
    fun `reads what only the T-Embed says`() {
        val info = (Wire.parse(
            """{"t":"info","proto":2,"board":"t-embed-cc1101","caps":["led","ring","sub"],"led":{"mode":"on","fx":"comet"},"knob":"slides","fav":77,"sub":{"power":2},
            "power":{"pct":80,"mv":3990,"ma":-120,"min":500,"usb":false,"chg":false,"full":false,"sleep":15},"screen":{"bri":3,"text":"Hallo"}}""",
        ) as DeviceMessage.Info).info
        assertEquals(LedEffect.COMET, info.led.effect)
        assertEquals(PowerState(80, 3990, -120, 500, sleepMinutes = 15), info.power)
        assertEquals(PanelConfig(3, "Hallo"), info.panel)
        assertEquals(KnobMode.SLIDES, info.knob)
        assertEquals(77L, info.favourites)
        assertEquals(2, info.radioPower)
        assertEquals(DeviceMessage.Knob(-2), Wire.parse("""{"t":"knob","d":-2}"""))
        // An answer with content belongs to its question, anything else to a module.
        assertEquals(9, (Wire.parse("""{"t":"wifi.nets","id":9,"nets":[]}""") as DeviceMessage.Reply).id)
        assertEquals("nfc.tag", (Wire.parse("""{"t":"nfc.tag","uid":"04"}""") as DeviceMessage.Module).type)
    }

    @Test
    fun `puts lines back together`() {
        val lines = mutableListOf<String>()
        val buffer = LineBuffer(10, lines::add)
        val umlaut = "ä\n".toByteArray()
        buffer.add("{\"a\"".toByteArray())
        buffer.add("}\nxy".toByteArray() + umlaut.copyOf(1))
        buffer.add(umlaut.copyOfRange(1, 3) + "0123456789ABC\n".toByteArray())
        assertEquals(listOf("{\"a\"}", "xyä", "0123456789"), lines)
    }

    @Test
    fun `writes signals within the limits of the firmware`() {
        val nec = JSONObject(Wire.wave(IrCode.Parsed(IrProtocol.NEC, 0x5A, 0xC3).toWave()).toString())
        assertEquals(38000, nec.getInt("hz"))
        val frame = nec.getJSONArray("frames").getJSONObject(0)
        assertEquals(68, frame.getJSONArray("once").length())
        assertEquals(4, frame.getJSONArray("rep").length())
        // Toggle bit: two frames that alternate per press.
        assertEquals(2, Wire.wave(IrCode.Parsed(IrProtocol.RC5, 1, 2).toWave()).getJSONArray("frames").length())
    }

    @Test
    fun `writes the light settings`() {
        val json = Wire.led(LedConfig(LedMode.FLASH, 0x00000A, 7))
        assertEquals("00000A", json.getString("color"))
        assertEquals("flash", json.getString("mode"))
        assertTrue(json.toString().length < 200)
        assertFalse(json.has("id"))
    }
}
