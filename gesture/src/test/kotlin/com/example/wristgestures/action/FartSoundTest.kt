package com.example.wristgestures.action

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FartSoundTest {
    @Test
    fun itIsLoudFadesOutAndIsNeverTheSameTwice() {
        val sounds = List(2) { fartSound(Random(it)) }
        sounds.forEach { sound ->
            assertTrue(sound.maxOf { abs(it.toInt()) } > 15_000)
            assertTrue(sound.takeLast(20).all { abs(it.toInt()) < 1_000 })
        }
        assertFalse(sounds[0].contentEquals(sounds[1]))
    }
}
