package com.example.wristgestures.car

import java.io.ByteArrayOutputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes the few Protocol Buffers field types the car's messages use. */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(field: Int, value: Int) {
        raw(field.toLong() shl 3)
        raw(value.toLong() and 0xffffffff)
    }

    fun fixed32(field: Int, value: Int) {
        raw((field.toLong() shl 3) or 5)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
    }

    fun bytes(field: Int, value: ByteArray) {
        raw((field.toLong() shl 3) or 2)
        raw(value.size.toLong())
        out.write(value)
    }

    fun message(field: Int, content: ProtoWriter.() -> Unit) = bytes(field, proto(content))

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun raw(value: Long) {
        var rest = value
        while (rest > 0x7f) {
            out.write((rest.toInt() and 0x7f) or 0x80)
            rest = rest ushr 7
        }
        out.write(rest.toInt())
    }
}

internal fun proto(content: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(content).toByteArray()

/** Reads a Protocol Buffers message. Throws [IllegalArgumentException] when the bytes aren't one. */
internal class ProtoMessage(bytes: ByteArray) {
    private val numbers = mutableMapOf<Int, Long>()
    private val blobs = mutableMapOf<Int, ByteArray>()

    init {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        try {
            while (buffer.hasRemaining()) {
                val tag = varint(buffer).toInt()
                val field = tag ushr 3
                when (tag and 7) {
                    0 -> numbers[field] = varint(buffer)
                    1 -> numbers[field] = buffer.getLong()
                    2 -> {
                        val size = varint(buffer)
                        require(size in 0..buffer.remaining()) { "Field $field is cut short" }
                        blobs[field] = ByteArray(size.toInt()).also { buffer.get(it) }
                    }
                    5 -> numbers[field] = buffer.getInt().toLong()
                    else -> throw IllegalArgumentException("Field $field has an unknown type")
                }
            }
        } catch (e: BufferUnderflowException) {
            throw IllegalArgumentException("The message is cut short", e)
        }
    }

    fun has(field: Int): Boolean = field in numbers || field in blobs

    /** The number in [field]. A missing field means 0 in this format. */
    fun int(field: Int): Int = numbers[field]?.toInt() ?: 0

    fun bytes(field: Int): ByteArray? = blobs[field]

    fun message(field: Int): ProtoMessage? = blobs[field]?.let(::ProtoMessage)

    private fun varint(buffer: ByteBuffer): Long {
        var value = 0L
        for (shift in 0..63 step 7) {
            val next = buffer.get().toLong()
            value = value or ((next and 0x7f) shl shift)
            if (next >= 0) return value
        }
        throw IllegalArgumentException("A number is too long")
    }
}
