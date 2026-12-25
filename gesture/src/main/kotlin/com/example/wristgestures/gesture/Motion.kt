package com.example.wristgestures.gesture

import kotlin.math.min
import kotlin.math.sqrt

/**
 * One performed movement, stretched to a fixed number of frames so that motions done at slightly
 * different speeds can be compared. A frame holds acceleration x, y, z and rotation x, y, z, scaled
 * so that both matter about equally.
 */
class Motion private constructor(val durationMs: Long, private val frames: List<FloatArray>) {

    private val strength = frames.map(::length).average().toFloat()

    /**
     * How different two motions are: 0 is identical, and around 1 is unrelated. Uses dynamic time
     * warping, which lines up the two motions even when parts of one are faster or slower.
     */
    fun distanceTo(other: Motion): Float {
        val ratio = durationMs.toFloat() / other.durationMs
        if (ratio !in 1 / MAX_SPEED_DIFFERENCE..MAX_SPEED_DIFFERENCE) return UNRELATED

        var previous = FloatArray(FRAMES + 1) { UNRELATED }.also { it[0] = 0f }
        for (i in 1..FRAMES) {
            val current = FloatArray(FRAMES + 1) { UNRELATED }
            for (j in maxOf(1, i - WARP_FRAMES)..min(FRAMES, i + WARP_FRAMES)) {
                val step = length(FloatArray(CHANNELS) { frames[i - 1][it] - other.frames[j - 1][it] })
                current[j] = step + minOf(previous[j], current[j - 1], previous[j - 1])
            }
            previous = current
        }
        return previous[FRAMES] / FRAMES / maxOf(strength, other.strength)
    }

    /** Text form for saving on the watch. */
    fun encode(): String = "$durationMs:" + frames.joinToString(";") { it.joinToString(",") }

    companion object {
        const val CHANNELS = 6
        private const val FRAMES = 32
        private const val WARP_FRAMES = 5
        private const val MAX_SPEED_DIFFERENCE = 2f
        private const val UNRELATED = Float.MAX_VALUE

        fun of(durationMs: Long, raw: List<FloatArray>): Motion {
            require(raw.size >= 2) { "A motion needs at least 2 frames" }
            val stretched = List(FRAMES) { i ->
                val position = i * (raw.size - 1f) / (FRAMES - 1)
                val before = min(position.toInt(), raw.size - 2)
                val part = position - before
                FloatArray(CHANNELS) { raw[before][it] * (1 - part) + raw[before + 1][it] * part }
            }
            return Motion(durationMs, stretched)
        }

        /** Throws [IllegalArgumentException] when [text] isn't a saved motion. */
        fun decode(text: String): Motion {
            val frames = text.substringAfter(':').split(';').map { frame ->
                frame.split(',').map(String::toFloat).toFloatArray().also { require(it.size == CHANNELS) { "Bad frame" } }
            }
            require(frames.size == FRAMES) { "Expected $FRAMES frames but got ${frames.size}" }
            return Motion(text.substringBefore(':').toLong(), frames)
        }

        fun length(values: FloatArray): Float = sqrt(values.sumOf { (it * it).toDouble() }).toFloat()
    }
}
