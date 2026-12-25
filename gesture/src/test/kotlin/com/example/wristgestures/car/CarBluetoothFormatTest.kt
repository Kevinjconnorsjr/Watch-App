package com.example.wristgestures.car

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class CarBluetoothFormatTest {

    @Test
    fun theCarsBluetoothNameComesFromItsVin() {
        assertEquals("S1a87a5a75f3df858C", bluetoothName("5YJS0000000000000")) // From Tesla's protocol.md
    }

    @Test
    fun messagesSurviveBeingSplitIntoSmallPieces() {
        val messages = listOf(Random.nextBytes(300), Random.nextBytes(1), Random.nextBytes(20))
        val joiner = MessageJoiner()
        val stream = messages.flatMap { split(it, 20) }
        val received = stream.flatMap { joiner.add(it, nowMs = 0) }
        assertEquals(messages.size, received.size)
        messages.zip(received).forEach { (sent, got) -> assertContentEquals(sent, got) }
    }

    @Test
    fun aMessageCutShortDoesNotSpoilTheNextOne() {
        val joiner = MessageJoiner()
        joiner.add(split(ByteArray(50), 20).first(), nowMs = 0)
        assertEquals(1, joiner.add(split(byteArrayOf(1, 2, 3), 20).single(), nowMs = 5000).size)
    }

    @Test
    fun typedVinsAreTidiedOrRejected() {
        assertEquals("7SAYGDEE0RA000000", cleanVin(" 7saygdee0 ra000000\n"))
        listOf("", "7SAYGDEE0RA00000", "7SAYGDEE0RA0000000", "7SAYGDEE0RA00000O", "7SAYGDEE0RA0000-0").forEach { assertEquals(null, cleanVin(it), it) }
    }
}
