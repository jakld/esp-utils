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
fun createHub(context: Context): DeviceHub = if (Build.HARDWARE == "ranchu") BridgeHub() else BleHub(context)

private class BridgeHub : DeviceHub {
    private val bridges = DeviceKind.entries.associateWith { BridgeTransport("esputils-bridge-${it.wire}") }
    override fun start() = bridges.values.forEach { it.start() }
    override fun transport(kind: DeviceKind) = bridges.getValue(kind)
    override fun setVisible(visible: Boolean) = Unit
    override fun focus(kind: DeviceKind) = Unit
}

/** Lines through a local socket. One that starts with `#` sets the [LinkState] instead, to look at the screens for it. */
private class BridgeTransport(private val name: String) : DeviceTransport {
    override val state = MutableStateFlow(LinkState.SEARCHING)
    override val lines = MutableSharedFlow<String>(extraBufferCapacity = 256)
    override val connection = MutableStateFlow(0)
    private val writer = Executors.newSingleThreadExecutor()

    @Volatile
    private var output: OutputStream? = null

    fun start() {
        thread(isDaemon = true, name = "bridge") {
            val server = LocalServerSocket(name)
            while (true) {
                try {
                    server.accept().use { socket ->
                        output = socket.outputStream
                        socket.inputStream.bufferedReader().forEachLine { line ->
                            if (line.startsWith("#")) {
                                if (line == "#OPEN") connection.value++
                                state.value = LinkState.valueOf(line.drop(1))
                            } else lines.tryEmit(line)
                        }
                    }
                } catch (_: IOException) {
                }
                output = null
                state.value = LinkState.SEARCHING
            }
        }
    }

    override fun retry() = Unit
    override fun reconnect() = Unit

    override fun send(line: String, connection: Int) {
        writer.execute {
            if (connection != this.connection.value) return@execute
            try {
                output?.write((line + "\n").toByteArray())
            } catch (_: IOException) {
            }
        }
    }
}
