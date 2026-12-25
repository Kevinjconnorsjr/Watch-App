package com.example.wristgestures.action

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

const val FART_SAMPLE_RATE = 22_050

/** A slightly different fart every time, as 16-bit mono audio: a buzz that wobbles, sputters and fades. */
fun fartSound(random: Random = Random.Default): ShortArray {
    val seconds = random.nextDouble(0.6, 1.3)
    // Small watch speakers can't play deep notes, so this is higher than a real one.
    val startPitch = random.nextDouble(170.0, 260.0)
    val endPitch = startPitch * random.nextDouble(0.5, 0.9)
    val sputter = random.nextDouble(14.0, 26.0)
    val samples = ShortArray((seconds * FART_SAMPLE_RATE).toInt())
    var phase = 0.0
    var jitter = 0.0
    for (i in samples.indices) {
        val t = i.toDouble() / FART_SAMPLE_RATE
        val done = i.toDouble() / samples.size
        jitter = jitter * 0.995 + random.nextDouble(-1.0, 1.0)
        phase += (startPitch + (endPitch - startPitch) * done + jitter * 2) / FART_SAMPLE_RATE
        val buzz = exp(-6 * (phase % 1.0)) * 2 - 0.6
        val flaps = 0.65 + 0.35 * sin(2 * PI * sputter * t)
        val volume = minOf(1.0, t / 0.02, (1 - done) / 0.25)
        val noise = random.nextDouble(-0.15, 0.15)
        samples[i] = (((buzz + noise) * flaps * volume).coerceIn(-1.0, 1.0) * 30_000).toInt().toShort()
    }
    return samples
}
