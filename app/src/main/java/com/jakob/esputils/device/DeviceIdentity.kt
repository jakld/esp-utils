package com.jakob.esputils.device

import com.jakob.esputils.feature.nfc.hexToBytes
import com.jakob.esputils.feature.nfc.toHex
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** The public keys of the devices this phone knows, in hex. */
interface DeviceKeys {
    /** Null if that cannot be read, which is not the same as none. */
    suspend fun known(): Set<String>?
    suspend fun remember(key: String)
}

/**
 * Recognises a device by a key that never leaves it. Address and name can be copied by anyone nearby. A device only
 * answers over an encrypted connection to a paired phone, so nobody in between can pass the question on to the real one.
 */
object DeviceIdentity {
    const val CAPABILITY = "auth"
    private const val PURPOSE = "EspUtils device 1"
    private const val NONCE_BYTES = 32
    private const val POINT_BYTES = 65

    /** What comes before the point of a P-256 key in the format Java reads. */
    private val HEADER = "3059301306072A8648CE3D020106082A8648CE3D030107034200".hexToBytes()!!

    fun nonce(): ByteArray = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }

    /** The key that signed [nonce], or null if the [answer] proves nothing. */
    fun verify(answer: JSONObject, nonce: ByteArray): String? {
        val point = answer.optString("key").hexToBytes()?.takeIf { it.size == POINT_BYTES } ?: return null
        val signature = answer.optString("sig").hexToBytes() ?: return null
        return try {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(HEADER + point))
            val valid = Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(PURPOSE.toByteArray())
                update(nonce)
                verify(signature)
            }
            if (valid) point.toHex() else null
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {  // Some versions of Android throw this for a point that is not on the curve.
            null
        }
    }
}
