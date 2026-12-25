package com.example.wristgestures.gesture

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** Records and recognises made-up motions, fed in at 50 readings per second like on the watch. */
class GestureEngineTest {

    /** Readings at [t] seconds into a motion: acceleration x, y, z, then rotation x, y, z. */
    private fun interface Shape {
        fun at(t: Double): List<Double>
    }

    private val circle = Shape { t -> listOf(3 * cos(2 * PI * t), 3 * sin(2 * PI * t), 0.0, 3 * sin(2 * PI * t), 0.0, 3 * cos(2 * PI * t)) }
    private val punch = Shape { t -> listOf(0.0, 12 * sin(2 * PI * t), 0.0, 0.0, 0.0, 0.5 * sin(2 * PI * t)) }
    private val strongTwist = Shape { t -> listOf(0.0, 0.0, 0.0, 1.0, 8 * sin(2 * PI * t), 0.0) }

    private class Watch : GestureEngine.Listener {
        val engine = GestureEngine(listener = this)
        val heard = mutableListOf<String>()
        var progress = listOf<Pair<Int, Boolean>>()
        var templates: List<Motion>? = null
        var timedOut = false
        private var now = 0L
        private val random = Random(7)

        override fun onGesture(id: String) { heard += id }
        override fun onRecordingProgress(accepted: Int, mismatch: Boolean) { progress = progress + (accepted to mismatch) }
        override fun onRecorded(templates: List<Motion>) { this.templates = templates }
        override fun onRecordingTimedOut() { timedOut = true }

        fun rest(ms: Long) = feed(ms) { List(6) { 0.0 } }

        /** Performs a motion, a little faster, slower, stronger or weaker each time, then rests. */
        fun perform(shape: Shape, seconds: Double = 1.0, strength: Double = 1.0, thenRestMs: Long = 1200) {
            feed((seconds * 1000).toLong()) { t -> shape.at(t / seconds).map { it * strength } }
            rest(thenRestMs)
        }

        private fun feed(ms: Long, readings: (Double) -> List<Double>) {
            val start = now
            while (now < start + ms) {
                val r = readings((now - start) / 1000.0).map { (it + random.nextDouble(-0.15, 0.15)).toFloat() }
                engine.onLinearAcceleration(now, r[0], r[1], r[2])
                engine.onGyroscope(now, r[3], r[4], r[5])
                now += 20
            }
        }
    }

    private fun Watch.record(shape: Shape): List<Motion> {
        engine.startRecording()
        rest(2000)
        perform(shape)
        perform(shape, seconds = 1.1, strength = 0.95)
        perform(shape, seconds = 0.9, strength = 1.05)
        return checkNotNull(templates) { "Recording didn't finish: $progress" }
    }

    @Test
    fun aRecordedMotionIsRecognisedAndOthersAreNot() {
        val watch = Watch()
        watch.engine.customGestures = mapOf("circle" to watch.record(circle))
        assertEquals(listOf(1 to false, 2 to false, 3 to false), watch.progress)

        watch.perform(circle, seconds = 1.15, strength = 1.1)
        assertEquals(listOf("circle"), watch.heard)

        watch.perform(punch)
        assertEquals(listOf("circle"), watch.heard)
    }

    @Test
    fun theClosestRecordedMotionWins() {
        val circles = Watch().record(circle)
        val punches = Watch().record(punch)
        val watch = Watch()
        watch.engine.customGestures = mapOf("circle" to circles, "punch" to punches)
        watch.perform(punch, strength = 0.95)
        watch.perform(circle)
        assertEquals(listOf("punch", "circle"), watch.heard)
    }

    @Test
    fun aRecordedMotionReplacesTheBuiltInItResembles() {
        val watch = Watch()
        watch.perform(strongTwist)
        assertEquals(listOf(Gesture.TWIST.name), watch.heard)

        watch.engine.customGestures = mapOf("mine" to watch.record(strongTwist))
        watch.perform(strongTwist)
        assertEquals(listOf(Gesture.TWIST.name, "mine"), watch.heard)
    }

    @Test
    fun builtInGesturesStillWorkAlongsideRecordedOnes() {
        val watch = Watch()
        watch.engine.customGestures = mapOf("circle" to watch.record(circle))
        watch.perform(strongTwist)
        assertEquals(listOf(Gesture.TWIST.name), watch.heard)
    }

    @Test
    fun aRepetitionThatLooksDifferentIsAskedForAgain() {
        val watch = Watch()
        watch.engine.startRecording()
        watch.rest(2000)
        watch.perform(circle)
        watch.perform(punch)
        watch.perform(circle)
        watch.perform(circle)
        assertEquals(listOf(1 to false, 1 to true, 2 to false, 3 to false), watch.progress)
        assertEquals(GestureEngine.REPETITIONS, watch.templates?.size)
    }

    @Test
    fun theWatchsOwnVibrationIsNotCountedAsARepetition() {
        val vibration = Shape { t -> listOf(6 * sin(2 * PI * 9 * t), 0.0, 0.0, 0.0, 0.0, 0.0) }
        val watch = Watch()
        watch.engine.startRecording()
        watch.rest(2000)
        watch.perform(circle, thenRestMs = 340)
        watch.perform(vibration, seconds = 0.5)
        watch.perform(circle)
        assertEquals(listOf(1 to false, 2 to false), watch.progress)
    }

    @Test
    fun anAbandonedRecordingStopsByItself() {
        val watch = Watch()
        watch.engine.startRecording()
        watch.rest(61_000)
        assertEquals(true, watch.timedOut)
        watch.perform(strongTwist)
        assertEquals(listOf(Gesture.TWIST.name), watch.heard)
    }

    @Test
    fun templatesStillMatchAfterBeingSaved() {
        val recorded = Watch().record(circle)
        val restored = recorded.map { Motion.decode(it.encode()) }
        val watch = Watch()
        watch.engine.customGestures = mapOf("circle" to restored)
        watch.perform(circle)
        assertEquals(listOf("circle"), watch.heard)
    }
}
