package com.jakob.esputils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject

/**
 * Debug builds only: passes a protocol line from adb to the device on the screen, e.g. to simulate its button:
 *
 * `adb shell am broadcast -n com.jakob.esputils.dev/com.jakob.esputils.TestReceiver --es line '{"t":"test.button","down":true}'`
 */
class TestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val line = intent.getStringExtra("line") ?: return
        (context.applicationContext as EspUtilsApp).container.device.session.post(JSONObject(line))
    }
}
