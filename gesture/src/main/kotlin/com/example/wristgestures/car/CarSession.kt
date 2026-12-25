package com.example.wristgestures.car

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The parts of the car that answer commands. Each has its own key, clock and counter. */
internal enum class Domain(val id: Int) {
    SECURITY(2),
    INFOTAINMENT(3),
}

/** A message sent to the car, with what's needed to recognise and open the reply. */
internal class Request(val bytes: ByteArray, val address: ByteArray, val uuid: ByteArray, val tag: ByteArray = ByteArray(0))

/**
 * An authenticated conversation with one part of the car, following the Bluetooth (AES-GCM) half of
 * https://github.com/teslamotors/vehicle-command/blob/main/pkg/protocol/protocol.md
 */
internal class CarSession private constructor(
    private val vin: String,
    private val domain: Domain,
    private val publicKey: ByteArray,
    private val sharedKey: ByteArray,
    private val epoch: ByteArray,
    private var counter: Int,
    private val carClockMinusOursMs: Long,
) {
    /** Encrypts and signs [payload]. The car refuses it after a few seconds or if it's ever repeated. */
    fun sign(payload: ByteArray, nowMs: Long): Request {
        counter++
        val expiresAt = ((nowMs + carClockMinusOursMs) / 1000 + LIFETIME_SECONDS).toInt()
        val nonce = randomBytes(NONCE_SIZE)
        val metadata = commandMetadata(domain.id, vin, epoch, expiresAt, counter, FLAG_ENCRYPT_REPLY)
        val sealed = gcm(Cipher.ENCRYPT_MODE, nonce, metadata, payload)
        val tag = sealed.copyOfRange(payload.size, sealed.size)
        return request(domain, tag) {
            bytes(10, sealed.copyOf(payload.size))
            message(13) {
                message(1) { bytes(1, publicKey) }
                message(5) {
                    bytes(1, epoch)
                    bytes(2, nonce)
                    varint(3, counter)
                    fixed32(4, expiresAt)
                    bytes(5, tag)
                }
            }
            varint(52, FLAG_ENCRYPT_REPLY)
        }
    }

    /** The content of [reply], decrypted if needed. Throws [GeneralSecurityException] if it was tampered with. */
    fun open(reply: ProtoMessage, request: Request): ByteArray {
        val payload = reply.bytes(10) ?: ByteArray(0)
        val sealed = reply.message(13)?.message(9) ?: return payload
        val metadata = metadata(
            0 to byteArrayOf(SIGNATURE_GCM_REPLY),
            1 to byteArrayOf(domain.id.toByte()),
            2 to vin.encodeToByteArray(),
            5 to int(sealed.int(2)),
            7 to int(reply.int(52)),
            8 to byteArrayOf(SIGNATURE_GCM) + request.tag,
            9 to int(reply.message(12)?.int(2) ?: 0),
        )
        return gcm(Cipher.DECRYPT_MODE, sealed.bytes(1) ?: ByteArray(0), metadata, payload + (sealed.bytes(3) ?: ByteArray(0)))
    }

    private fun gcm(mode: Int, nonce: ByteArray, metadata: ByteArray, input: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(sharedKey, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(MessageDigest.getInstance("SHA-256").digest(metadata))
            doFinal(input)
        }

    companion object {
        private const val LIFETIME_SECONDS = 5
        private const val NONCE_SIZE = 12
        private const val TAG_BITS = 128
        private const val FLAG_ENCRYPT_REPLY = 2
        private const val SIGNATURE_HMAC: Byte = 6
        private const val SIGNATURE_GCM_REPLY: Byte = 9
        private const val STATUS_KEY_UNKNOWN = 1

        fun hello(domain: Domain, key: CarKey): Request = request(domain) { message(14) { bytes(1, key.publicKey) } }

        /** Starts a session from the car's answer to [hello], or returns null when the answer can't be trusted. */
        fun start(vin: String, domain: Domain, key: CarKey, hello: Request, reply: ProtoMessage, nowMs: Long): CarSession? {
            val encoded = reply.bytes(15) ?: return null
            val info = ProtoMessage(encoded)
            if (info.int(5) == STATUS_KEY_UNKNOWN) throw CarNotPairedException()

            val sharedKey = key.sharedKey(requireNotNull(info.bytes(2)) { "The car sent no key" })
            val signed = metadata(0 to byteArrayOf(SIGNATURE_HMAC), 2 to vin.encodeToByteArray(), 6 to hello.uuid) + encoded
            val expected = hmac(hmac(sharedKey, "session info".encodeToByteArray()), signed)
            val tag = reply.message(13)?.message(6)?.bytes(1) ?: return null
            if (!MessageDigest.isEqual(expected, tag)) return null

            val epoch = requireNotNull(info.bytes(3)) { "The car sent no session id" }
            return CarSession(vin, domain, key.publicKey, sharedKey, epoch, info.int(1), info.int(4) * 1000L - nowMs)
        }

        private fun hmac(key: ByteArray, input: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, algorithm))
                doFinal(input)
            }

        private fun request(domain: Domain, tag: ByteArray = ByteArray(0), content: ProtoWriter.() -> Unit): Request {
            val address = randomBytes(16)
            val uuid = randomBytes(16)
            val bytes = proto {
                message(6) { varint(1, domain.id) }
                message(7) { bytes(2, address) }
                content()
                bytes(51, uuid)
            }
            return Request(bytes, address, uuid, tag)
        }

        private fun randomBytes(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)
    }
}

private const val SIGNATURE_GCM: Byte = 5

/** What a command's signature covers besides the command itself. */
internal fun commandMetadata(domain: Int, vin: String, epoch: ByteArray, expiresAt: Int, counter: Int, flags: Int): ByteArray {
    val items = listOf(
        0 to byteArrayOf(SIGNATURE_GCM),
        1 to byteArrayOf(domain.toByte()),
        2 to vin.encodeToByteArray(),
        3 to epoch,
        4 to int(expiresAt),
        5 to int(counter),
    )
    return metadata(*(if (flags == 0) items else items + (7 to int(flags))).toTypedArray())
}

private fun metadata(vararg items: Pair<Int, ByteArray>): ByteArray =
    items.fold(ByteArray(0)) { all, (tag, value) -> all + byteArrayOf(tag.toByte(), value.size.toByte()) + value } + byteArrayOf(-1)

private fun int(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()
