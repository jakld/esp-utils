package com.jakob.esputils.device

import android.content.Context
import android.net.LocalServerSocket
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** The emulator has no radio, so tools/emulator_bridge.py lends it the computer's. */
fun createTransport(context: Context): DeviceTransport =
    if (Build.HARDWARE == "ranchu") BridgeTransport() else BleTransport(context)

/** Lines through a local socket. One that starts with `#` sets the [LinkState] instead, to look at the screens for it. */
private class BridgeTransport : DeviceTransport {
    override val state = MutableStateFlow(LinkState.SEARCHING)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 256)
    private val writer = Executors.newSingleThreadExecutor()

    @Volatile
    private var output: OutputStream? = null

    override fun start() {
        thread(isDaemon = true, name = "bridge") {
            val server = LocalServerSocket("esputils-bridge")
            while (true) {
                try {
                    server.accept().use { socket ->
                        output = socket.outputStream
                        socket.inputStream.bufferedReader().forEachLine { line ->
                            if (line.startsWith("#")) state.value = LinkState.valueOf(line.drop(1)) else lines.tryEmit(line)
                        }
                    }
                } catch (_: IOException) {
                }
                output = null
                state.value = LinkState.SEARCHING
            }
        }
    }

    override fun setVisible(visible: Boolean) = Unit
    override fun retry() = Unit
    override fun reconnect() = Unit

    override fun send(line: String) {
        writer.execute {
            try {
                output?.write((line + "\n").toByteArray())
            } catch (_: IOException) {
            }
        }
    }
}
