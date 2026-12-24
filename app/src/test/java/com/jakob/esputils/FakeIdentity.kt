package com.jakob.esputils

import com.jakob.esputils.feature.nfc.hexToBytes
import com.jakob.esputils.feature.nfc.toHex
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** A device with a key of its own, as the firmware has it. */
class FakeIdentity {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val key = pair.public.encoded.takeLast(65).toByteArray().toHex()

    fun answer(nonce: String, id: Int, purpose: String = "EspUtils device 1"): String {
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(purpose.toByteArray() + nonce.hexToBytes()!!)
            sign()
        }
        return JSONObject().put("t", "auth").put("id", id).put("key", key).put("sig", signature.toHex()).toString()
    }
}
