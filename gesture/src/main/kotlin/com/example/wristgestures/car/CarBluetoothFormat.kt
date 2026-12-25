package com.example.wristgestures.car

import java.security.MessageDigest

/** The name a Tesla announces over Bluetooth, which is made from its VIN. */
fun bluetoothName(vin: String): String {
    val digest = MessageDigest.getInstance("SHA-1").digest(vin.encodeToByteArray())
    return "S" + digest.take(8).joinToString("") { "%02x".format(it) } + "C"
}

/** Tidies a typed VIN, or returns null when it can't be one: 17 characters, never I, O or Q. */
fun cleanVin(typed: String): String? =
    typed.filterNot { it.isWhitespace() }.uppercase().takeIf { Regex("[A-HJ-NPR-Z0-9]{17}").matches(it) }

/** Puts the length in front of a message and cuts it into pieces that fit one Bluetooth write. */
fun split(message: ByteArray, pieceSize: Int): List<ByteArray> {
    val framed = byteArrayOf((message.size shr 8).toByte(), message.size.toByte()) + message
    return framed.asList().chunked(pieceSize) { it.toByteArray() }
}

/** Joins the pieces the car sends back into whole messages. */
class MessageJoiner {
    private var buffer = ByteArray(0)
    private var lastPieceAt = 0L

    /** Returns the messages that [piece] completes. */
    fun add(piece: ByteArray, nowMs: Long): List<ByteArray> {
        if (nowMs - lastPieceAt > MAX_GAP_MS) buffer = ByteArray(0)
        lastPieceAt = nowMs
        buffer += piece

        val messages = mutableListOf<ByteArray>()
        while (buffer.size >= 2) {
            val size = ((buffer[0].toInt() and 0xff) shl 8) or (buffer[1].toInt() and 0xff)
            if (size > MAX_MESSAGE) buffer = ByteArray(0)
            if (buffer.size < 2 + size) break
            messages += buffer.copyOfRange(2, 2 + size)
            buffer = buffer.copyOfRange(2 + size, buffer.size)
        }
        return messages
    }

    // The same limits as Tesla's own library.
    private companion object {
        const val MAX_GAP_MS = 1000L
        const val MAX_MESSAGE = 1024
    }
}
