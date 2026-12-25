package com.example.wristgestures.car

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement

/** The watch's own key for the car. The private half stays wherever [agreement] keeps it. */
class CarKey(public: PublicKey, private val agreement: () -> KeyAgreement) {

    /** The public half as an uncompressed P-256 point, the form the car expects. */
    val publicKey: ByteArray = public.encoded.also { require(it.size == P256_HEADER.size + POINT_SIZE) { "Not a P-256 key" } }
        .copyOfRange(P256_HEADER.size, P256_HEADER.size + POINT_SIZE)

    /** The secret that only this key and the car's key can both work out. */
    internal fun sharedKey(carPublicKey: ByteArray): ByteArray {
        val secret = agreement().run {
            doPhase(decodePublicKey(carPublicKey), true)
            generateSecret()
        }
        return MessageDigest.getInstance("SHA-1").digest(secret).copyOf(16)
    }
}

internal fun decodePublicKey(point: ByteArray): PublicKey {
    require(point.size == POINT_SIZE && point[0] == 4.toByte()) { "Not an uncompressed P-256 point" }
    return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(P256_HEADER + point))
}

private const val POINT_SIZE = 65

/** What comes before the point in the standard (X.509) encoding of every P-256 public key. */
private val P256_HEADER = byteArrayOf(
    0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01,
    0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00,
)
