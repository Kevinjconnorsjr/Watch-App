package com.example.wristgestures.car

import java.security.KeyPairGenerator
import java.security.KeyPair
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Talks to a pretend car that checks messages the way Tesla's protocol specification says a real one does. */
@OptIn(ExperimentalStdlibApi::class)
class CarClientTest {

    private val watchKeys = newKeys()
    private val key = CarKey(watchKeys.public) { KeyAgreement.getInstance("ECDH").apply { init(watchKeys.private) } }
    private val car = FakeCar(key.publicKey)
    private val client = CarClient(car, VIN, key, clock = { car.now }, pause = { car.now += it })

    @Test
    fun aPairedWatchLocksTheCar() {
        client.run(listOf(CarCommand.LOCK))
        assertEquals(listOf("lock"), car.done)
    }

    @Test
    fun lightsAndHornWakeTheCarFirst() {
        client.run(listOf(CarCommand.FLASH_LIGHTS, CarCommand.HONK, CarCommand.FLASH_LIGHTS))
        assertEquals(listOf("wake", "flash", "honk", "flash"), car.done)
    }

    @Test
    fun aCarThatIsSlowToAnswerIsAskedAgain() {
        car.ignoreNext = 2
        client.run(listOf(CarCommand.LOCK))
        assertEquals(listOf("lock"), car.done)
    }

    @Test
    fun aBusyCarIsAskedAgain() {
        car.busyReplies = 2
        client.run(listOf(CarCommand.LOCK))
        assertEquals(listOf("lock"), car.done)
    }

    @Test
    fun aCarThatRestartedGetsANewSession() {
        client.run(listOf(CarCommand.LOCK))
        car.restart()
        client.run(listOf(CarCommand.LOCK))
        assertEquals(listOf("lock", "lock"), car.done)
    }

    @Test
    fun aRefusalSaysWhy() {
        car.lockError = 2
        val refusal = assertFailsWith<CarException> { client.run(listOf(CarCommand.LOCK)) }
        assertTrue("open" in refusal.message, refusal.message)
        car.actionError = "vehicle not in park"
        assertTrue("vehicle not in park" in assertFailsWith<CarException> { client.run(listOf(CarCommand.HONK)) }.message)
    }

    @Test
    fun silenceIsReportedInsteadOfSuccess() {
        car.ignoreNext = Int.MAX_VALUE
        assertFailsWith<CarException> { client.run(listOf(CarCommand.LOCK)) }
    }

    @Test
    fun forgedHandshakesAreNotTrusted() {
        car.forgeHandshakes = true
        assertFailsWith<CarException> { client.run(listOf(CarCommand.LOCK)) }
        assertEquals(emptyList(), car.done)
    }

    @Test
    fun pairingAsksForADriverKeyAndIsSeenOnceApproved() {
        car.paired = false
        assertFalse(client.isPaired())
        assertFailsWith<CarNotPairedException> { client.run(listOf(CarCommand.LOCK)) }

        client.requestPairing()
        assertContentEquals(key.publicKey, car.keyWaitingForCard)
        assertEquals(FakeCar.ROLE_DRIVER, car.roleWaitingForCard)
        assertFalse(client.isPaired())
        car.paired = true
        assertTrue(client.isPaired())
    }

    /** The worked example in Tesla's protocol.md. */
    @Test
    fun metadataMatchesTeslasPublishedExample() {
        val metadata = commandMetadata(3, "5YJ30123456789ABC", "4c463f9cc0d3d26906e982ed224adde6".hexToByteArray(), 2655, 7, flags = 0)
        assertEquals(
            "000105010103021135594a333031323334353637383941424303104c463f9cc0d3d26906e982ed224adde6040400000a5f050400000007ff",
            metadata.toHexString(),
        )
    }

    private companion object {
        const val VIN = "7SAYGDEE0RA000000"
    }

    private class FakeCar(private val watchKey: ByteArray) : CarTransport {
        val done = mutableListOf<String>()
        var now = 0L
        var paired = true
        var ignoreNext = 0
        var busyReplies = 0
        var lockError = 0
        var actionError: String? = null
        var forgeHandshakes = false
        var keyWaitingForCard: ByteArray? = null
        var roleWaitingForCard = 0

        private val keys = newKeys()
        private val public = CarKey(keys.public) { error("unused") }.publicKey
        private val replies = ArrayDeque<ByteArray>()
        private var epoch = Random.nextBytes(16)
        private var startedAt = -100_000L
        private val counters = mutableMapOf(2 to 5, 3 to 9)
        private var replyCounter = 0
        private val shared by lazy {
            val secret = KeyAgreement.getInstance("ECDH").run {
                init(keys.private)
                doPhase(decodePublicKey(watchKey), true)
                generateSecret()
            }
            MessageDigest.getInstance("SHA-1").digest(secret).copyOf(16)
        }

        fun restart() {
            epoch = Random.nextBytes(16)
            startedAt = now
            counters.keys.forEach { counters[it] = 0 }
        }

        override fun receive(timeoutMs: Long): ByteArray? = replies.removeFirstOrNull() ?: null.also { now += timeoutMs }

        override fun send(message: ByteArray) {
            now += 50
            val request = ProtoMessage(message)
            request.message(1)?.let { return waitForCard(it) }
            if (ignoreNext > 0) return Unit.also { ignoreNext-- }
            // The car also broadcasts messages meant for nobody in particular.
            replies += proto { message(6) { varint(1, 0) }; message(7) { varint(1, 2) }; bytes(10, byteArrayOf(10, 0)) }
            val domain = request.message(6)!!.int(1)
            val challenge = request.bytes(51)!!
            if (request.has(14)) replies += envelope(request) { sessionInfo(domain, challenge) } else command(request, domain, challenge)
        }

        private fun waitForCard(signed: ProtoMessage) {
            assertEquals(2, signed.int(3))
            val change = ProtoMessage(signed.bytes(2)!!).message(16)!!.message(5)!!
            keyWaitingForCard = change.message(1)!!.bytes(1)
            roleWaitingForCard = change.int(4)
        }

        private fun ProtoWriter.sessionInfo(domain: Int, challenge: ByteArray) {
            val info = proto {
                varint(1, counters.getValue(domain)); bytes(2, public); bytes(3, epoch); fixed32(4, seconds())
                if (!paired) varint(5, 1)
            }
            val meta = byteArrayOf(0, 1, 6, 2, 17) + VIN.encodeToByteArray() + byteArrayOf(6, 16) + challenge + byteArrayOf(-1)
            val tag = hmac(hmac(shared, "session info".encodeToByteArray()), meta + info)
            if (forgeHandshakes) tag[0] = (tag[0] + 1).toByte()
            bytes(15, info)
            message(13) { message(6) { bytes(1, tag) } }
        }

        private fun command(request: ProtoMessage, domain: Int, challenge: ByteArray) {
            val signature = request.message(13)!!
            assertContentEquals(watchKey, signature.message(1)!!.bytes(1))
            val data = signature.message(5)!!
            val counter = data.int(3)
            val expires = data.int(4)
            if (!data.bytes(1)!!.contentEquals(epoch)) return fault(request, 15) { sessionInfo(domain, challenge) }
            if (counter <= counters.getValue(domain)) return fault(request, 6) { sessionInfo(domain, challenge) }
            if (expires < seconds() || expires > seconds() + 30) return fault(request, 17) { sessionInfo(domain, challenge) }
            val flags = request.int(52)
            val meta = byteArrayOf(0, 1, 5, 1, 1, domain.toByte(), 2, 17) + VIN.encodeToByteArray() + byteArrayOf(3, 16) + epoch +
                byteArrayOf(4, 4) + int(expires) + byteArrayOf(5, 4) + int(counter) + byteArrayOf(7, 4) + int(flags) + byteArrayOf(-1)
            val payload = gcm(Cipher.DECRYPT_MODE, data.bytes(2)!!, sha256(meta), request.bytes(10)!! + data.bytes(5)!!)
            counters[domain] = counter
            if (busyReplies > 0) {
                busyReplies--
                return answer(request, domain, data.bytes(5)!!, proto { message(4) { varint(1, 1) } })
            }
            answer(request, domain, data.bytes(5)!!, if (domain == 2) security(ProtoMessage(payload)) else infotainment(payload))
        }

        private fun security(payload: ProtoMessage): ByteArray {
            if (payload.int(2) == 1 && lockError != 0) return proto { message(46) { varint(1, lockError) } }
            done += when (payload.int(2)) { 1 -> "lock"; 30 -> "wake"; else -> error("Unexpected action") }
            return ByteArray(0)
        }

        private fun infotainment(payload: ByteArray): ByteArray {
            actionError?.let { reason -> return proto { message(1) { varint(1, 1); message(2) { bytes(1, reason.encodeToByteArray()) } } } }
            done += when (payload.toHexString()) { "1203d20100" -> "flash"; "1203da0100" -> "honk"; else -> error("Unexpected action") }
            return proto { message(1) {} }
        }

        private fun answer(request: ProtoMessage, domain: Int, requestTag: ByteArray, payload: ByteArray) {
            val counter = ++replyCounter
            val nonce = Random.nextBytes(12)
            val meta = byteArrayOf(0, 1, 9, 1, 1, domain.toByte(), 2, 17) + VIN.encodeToByteArray() + byteArrayOf(5, 4) + int(counter) +
                byteArrayOf(7, 4) + int(0) + byteArrayOf(8, 17, 5) + requestTag + byteArrayOf(9, 4) + int(0) + byteArrayOf(-1)
            val sealed = gcm(Cipher.ENCRYPT_MODE, nonce, sha256(meta), payload)
            replies += envelope(request) {
                bytes(10, sealed.copyOf(payload.size))
                message(13) { message(9) { bytes(1, nonce); varint(2, counter); bytes(3, sealed.takeLast(16).toByteArray()) } }
            }
        }

        private fun fault(request: ProtoMessage, code: Int, more: ProtoWriter.() -> Unit) {
            replies += envelope(request) { message(12) { varint(1, 2); varint(2, code) }; more() }
        }

        private fun envelope(request: ProtoMessage, content: ProtoWriter.() -> Unit) = proto {
            message(6) { bytes(2, request.message(7)!!.bytes(2)!!) }
            message(7) { varint(1, request.message(6)!!.int(1)) }
            content()
        }

        private fun seconds() = ((now - startedAt) / 1000).toInt()
        private fun int(value: Int) = java.nio.ByteBuffer.allocate(4).putInt(value).array()
        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        private fun hmac(key: ByteArray, bytes: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, algorithm)); doFinal(bytes) }
        private fun gcm(mode: Int, nonce: ByteArray, aad: ByteArray, bytes: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(shared, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad)
            doFinal(bytes)
        }

        companion object {
            const val ROLE_DRIVER = 3
        }
    }
}

private fun newKeys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
