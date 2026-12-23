package com.jakob.esputils.device

import java.io.ByteArrayOutputStream

/** Puts lines back together that arrive in pieces. A line longer than [limit] is cut. */
class LineBuffer(private val limit: Int, private val onLine: (String) -> Unit) {
    private val buffer = ByteArrayOutputStream()

    fun add(data: ByteArray) {
        for (byte in data) {
            if (byte == '\n'.code.toByte()) {
                onLine(buffer.toString("UTF-8").trim())
                buffer.reset()
            } else if (buffer.size() < limit) {
                buffer.write(byte.toInt())
            }
        }
    }
}
