package com.jakob.esputils.feature.nfc

import java.io.ByteArrayOutputStream

/** What is written on a tag, as phones understand it. */
sealed interface NfcContent {
    data class Link(val url: String) : NfcContent
    data class Text(val text: String, val language: String = "en") : NfcContent
    data class Wifi(val ssid: String, val password: String) : NfcContent

    /** Something this app does not know, by its type. */
    data class Other(val type: String, val bytes: Int) : NfcContent
}

/** NDEF messages: https://nfc-forum.org, records for links, texts and Wi-Fi access. */
object Ndef {
    private val prefixes = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:", "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://",
        "smb://", "nfs://", "ftp://", "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:", "btspp://",
        "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )
    private const val WIFI = "application/vnd.wfa.wsc"

    fun write(content: NfcContent): ByteArray = when (content) {
        is NfcContent.Link -> {
            val prefix = prefixes.indices.filter { content.url.startsWith(prefixes[it]) }.maxBy { prefixes[it].length }
            record(1, "U", byteArrayOf(prefix.toByte()) + content.url.drop(prefixes[prefix].length).toByteArray())
        }
        is NfcContent.Text -> content.language.toByteArray().let { record(1, "T", byteArrayOf(it.size.toByte()) + it + content.text.toByteArray()) }
        is NfcContent.Wifi -> record(2, WIFI, wifi(content))
        is NfcContent.Other -> throw IllegalArgumentException("unknown content")
    }

    private fun record(tnf: Int, type: String, payload: ByteArray): ByteArray {
        val short = payload.size < 256
        val out = ByteArrayOutputStream()
        out.write(0xC0 or tnf or if (short) 0x10 else 0)  // First and last record
        out.write(type.length)
        if (short) out.write(payload.size) else for (shift in listOf(24, 16, 8, 0)) out.write(payload.size shr shift)
        out.write(type.toByteArray())
        out.write(payload)
        return out.toByteArray()
    }

    /** Null if the bytes make no sense. */
    fun read(bytes: ByteArray): List<NfcContent>? {
        val found = mutableListOf<NfcContent>()
        var at = 0
        fun next(n: Int): ByteArray {
            require(n >= 0 && at + n <= bytes.size)
            return bytes.copyOfRange(at, at + n).also { at += n }
        }
        fun number(n: Int) = next(n).fold(0) { all, one -> all shl 8 or (one.toInt() and 0xFF) }
        return try {
            while (at < bytes.size) {
                val flags = number(1)
                val typeLength = number(1)
                val length = number(if (flags and 0x10 != 0) 1 else 4)
                val idLength = if (flags and 0x08 != 0) number(1) else 0
                val type = String(next(typeLength))
                next(idLength)
                val payload = next(length)
                when {
                    flags and 7 == 0 -> Unit  // Empty
                    flags and 7 == 1 && type == "U" -> found += NfcContent.Link((prefixes.getOrNull(payload[0].toInt()) ?: "") + String(payload, 1, payload.size - 1))
                    flags and 7 == 1 && type == "T" -> {
                        val language = payload[0].toInt() and 0x3F
                        val charset = if (payload[0].toInt() and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
                        found += NfcContent.Text(String(payload, 1 + language, payload.size - 1 - language, charset), String(payload, 1, language))
                    }
                    type == WIFI -> found += readWifi(payload) ?: NfcContent.Other(type, length)
                    else -> found += NfcContent.Other(type, length)
                }
                if (flags and 0x40 != 0) break
            }
            found
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    // Wi-Fi Simple Configuration: numbered fields, each with its length

    private fun field(id: Int, value: ByteArray) =
        byteArrayOf((id shr 8).toByte(), id.toByte(), (value.size shr 8).toByte(), value.size.toByte()) + value

    private fun wifi(access: NfcContent.Wifi): ByteArray {
        val open = access.password.isEmpty()
        val credential = field(0x1026, byteArrayOf(1)) + field(0x1045, access.ssid.toByteArray()) +
            field(0x1003, byteArrayOf(0, if (open) 1 else 0x20)) + field(0x100F, byteArrayOf(0, if (open) 1 else 8)) +
            field(0x1027, access.password.toByteArray()) + field(0x1020, ByteArray(6) { 0xFF.toByte() })
        return field(0x100E, credential)
    }

    private fun readWifi(payload: ByteArray): NfcContent.Wifi? {
        val fields = fields(payload)[0x100E]?.let(::fields) ?: return null
        return NfcContent.Wifi(String(fields[0x1045] ?: return null), String(fields[0x1027] ?: ByteArray(0)))
    }

    private fun fields(bytes: ByteArray): Map<Int, ByteArray> = buildMap {
        var at = 0
        fun two() = (bytes[at].toInt() and 0xFF shl 8 or (bytes[at + 1].toInt() and 0xFF)).also { at += 2 }
        while (at + 4 <= bytes.size) {
            val id = two()
            val size = two()
            if (at + size > bytes.size) break
            put(id, bytes.copyOfRange(at, at + size))
            at += size
        }
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

fun String.hexToBytes(): ByteArray? = if (length % 2 != 0) null else runCatching { chunked(2).map { it.toInt(16).toByte() }.toByteArray() }.getOrNull()
