package com.example.wristgestures.car

import java.security.GeneralSecurityException

/** Carries whole messages to and from the car. */
interface CarTransport {
    fun send(message: ByteArray)

    /** The next message from the car, or null when none arrives within [timeoutMs]. */
    fun receive(timeoutMs: Long): ByteArray?
}

/** What the car can be asked to do. There is no unlock on purpose: a gesture can go off by accident. */
enum class CarCommand(internal val domain: Domain, internal val payload: ByteArray) {
    LOCK(Domain.SECURITY, proto { varint(2, 1) }),
    FLASH_LIGHTS(Domain.INFOTAINMENT, proto { message(2) { message(26) {} } }),
    HONK(Domain.INFOTAINMENT, proto { message(2) { message(27) {} } }),
}

/** The car didn't do what was asked. [message] is written for the user. */
open class CarException(override val message: String, cause: Exception? = null) : Exception(message, cause)

class CarNotPairedException : CarException("Your car doesn't know this watch yet. Tap Connect to car on the watch.")

/** Sends commands to the car and waits until it confirms them. Every call blocks. */
class CarClient(
    private val transport: CarTransport,
    private val vin: String,
    private val key: CarKey,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val pause: (Long) -> Unit = Thread::sleep,
    private val log: (String) -> Unit = {},
) {
    private val sessions = mutableMapOf<Domain, CarSession>()

    fun isPaired(): Boolean =
        try {
            connect(Domain.SECURITY, clock() + HELLO_WAIT_MS * 2)
            true
        } catch (e: CarNotPairedException) {
            log("Not paired: ${e.message}")
            false
        }

    /** Asks the car to add this watch as a driver key. The car then waits for a key card. */
    fun requestPairing() {
        val request = proto {
            message(16) {
                message(5) {
                    message(1) { bytes(1, key.publicKey) }
                    varint(4, ROLE_DRIVER)
                }
                message(6) { varint(1, FORM_ANDROID_DEVICE) }
            }
        }
        transport.send(
            proto {
                message(1) {
                    bytes(2, request)
                    varint(3, SIGNED_BY_KEY_CARD)
                }
            }
        )
    }

    /** Runs [commands] in order, with [gapMs] between them. Throws [CarException] at the first that fails. */
    fun run(commands: List<CarCommand>, gapMs: Long = 0) {
        val deadline = clock() + TOTAL_WAIT_MS + gapMs * commands.size
        // The lights and horn are run by the touchscreen computer, which may be asleep.
        if (commands.any { it.domain == Domain.INFOTAINMENT }) execute(Domain.SECURITY, WAKE, deadline)
        commands.forEachIndexed { index, command ->
            if (index > 0) pause(gapMs)
            execute(command.domain, command.payload, deadline)
        }
    }

    private fun execute(domain: Domain, payload: ByteArray, deadline: Long) {
        while (clock() < deadline) {
            val session = sessions[domain] ?: connect(domain, deadline)
            val request = session.sign(payload, clock())
            transport.send(request.bytes)
            when (awaitResult(domain, session, request)) {
                Result.DONE -> return
                Result.BUSY -> pause(RETRY_MS)
                Result.NEW_SESSION_NEEDED -> sessions.remove(domain)
            }
        }
        throw CarException("The car stayed busy. Try again in a moment.")
    }

    private enum class Result { DONE, BUSY, NEW_SESSION_NEEDED }

    private fun awaitResult(domain: Domain, session: CarSession, request: Request): Result {
        val deadline = clock() + REPLY_WAIT_MS
        while (true) {
            val reply = awaitReply(request, deadline) ?: throw CarException("The car didn't confirm, so check whether it worked.")
            val fault = reply.message(12)?.int(2) ?: 0
            if (fault in STALE_SESSION_FAULTS) return Result.NEW_SESSION_NEEDED
            if (fault in BUSY_FAULTS) return Result.BUSY
            if (fault != 0) throw faultException(fault)

            val content = try {
                ProtoMessage(session.open(reply, request))
            } catch (e: GeneralSecurityException) {
                log("Ignored a reply that wasn't really from the car: $e")
                continue
            } catch (e: IllegalArgumentException) {
                throw CarException("The car sent a reply this app can't read, so check whether it worked.", e)
            }
            val result = if (domain == Domain.SECURITY) securityResult(content) else infotainmentResult(content)
            if (result != null) return result
        }
    }

    /** Null means a more specific message is still to come. */
    private fun securityResult(content: ProtoMessage): Result? {
        content.message(46)?.let { throw CarException(refusal(it.int(1))) }
        val status = content.message(4) ?: return Result.DONE
        return if (status.int(1) == STATUS_WAIT) Result.BUSY else null
    }

    private fun infotainmentResult(content: ProtoMessage): Result {
        val status = content.message(1)
        if (status == null || status.int(1) == 0) return Result.DONE
        val reason = status.message(2)?.bytes(1)?.decodeToString() ?: "no reason given"
        throw CarException("The car said no: $reason")
    }

    private fun connect(domain: Domain, deadline: Long): CarSession {
        while (clock() < deadline) {
            val hello = CarSession.hello(domain, key)
            transport.send(hello.bytes)
            val waitUntil = clock() + HELLO_WAIT_MS
            while (true) {
                val reply = awaitReply(hello, waitUntil) ?: break
                val fault = reply.message(12)?.int(2) ?: 0
                if (fault == FAULT_UNKNOWN_KEY) throw CarNotPairedException()
                val session = try {
                    CarSession.start(vin, domain, key, hello, reply, clock())
                } catch (e: GeneralSecurityException) {
                    throw CarException("Couldn't set up a secure connection to the car.", e)
                } catch (e: IllegalArgumentException) {
                    throw CarException("The car sent a reply this app can't read.", e)
                }
                if (session != null) return session.also { sessions[domain] = it }
                log("Ignored an unusable answer to the handshake (fault $fault)")
                pause(RETRY_MS)
            }
        }
        throw CarException("The car didn't answer. Move closer and try again.")
    }

    /** The next message that answers [request]. The car also sends messages meant for others. */
    private fun awaitReply(request: Request, deadline: Long): ProtoMessage? {
        while (true) {
            val left = deadline - clock()
            if (left <= 0) return null
            val bytes = transport.receive(left) ?: return null
            val message = try {
                ProtoMessage(bytes).takeIf { it.message(6)?.bytes(2).contentEquals(request.address) }
            } catch (e: IllegalArgumentException) {
                log("Ignored an unreadable message: $e")
                null
            }
            if (message != null) return message
        }
    }

    private fun faultException(fault: Int): CarException = when (fault) {
        3 -> CarNotPairedException()
        4 -> CarException("The car has turned this watch's key off.")
        7 -> CarException("The car doesn't allow this right now.")
        12 -> CarException("That car has a different VIN. Check the VIN in the phone app.")
        else -> CarException("The car refused the command (error $fault).")
    }

    private fun refusal(error: Int): String = when (error) {
        2 -> "A door or trunk is open."
        5 -> "The car isn't in Park."
        6, 7 -> "The car doesn't allow this from the watch."
        else -> "The car refused (reason $error)."
    }

    private companion object {
        val WAKE = proto { varint(2, 30) }
        const val ROLE_DRIVER = 3
        const val FORM_ANDROID_DEVICE = 7
        const val SIGNED_BY_KEY_CARD = 2
        const val STATUS_WAIT = 1
        const val FAULT_UNKNOWN_KEY = 3
        val BUSY_FAULTS = setOf(1, 2, 11)
        val STALE_SESSION_FAULTS = setOf(5, 6, 15, 17)

        const val HELLO_WAIT_MS = 4000L
        const val REPLY_WAIT_MS = 6000L
        const val RETRY_MS = 1000L
        const val TOTAL_WAIT_MS = 30_000L
    }
}
