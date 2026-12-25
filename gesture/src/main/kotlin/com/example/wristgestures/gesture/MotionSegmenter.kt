package com.example.wristgestures.gesture

/** Cuts the stream of readings into separate movements, using the still moments between them. */
class MotionSegmenter(private val onMotion: (Motion) -> Unit) {

    private val acceleration = FloatArray(3)
    private val frames = ArrayDeque<FloatArray>()
    private var nextFrameAt = Long.MIN_VALUE
    private var startedAt = 0L
    private var lastMovedAt = 0L

    private var moving = false
    private var tooLong = false

    /** True while the current movement could still turn out to be a gesture. */
    val undecided get() = moving && !tooLong

    fun onLinearAcceleration(x: Float, y: Float, z: Float) {
        acceleration[0] = x / ACCELERATION_SCALE
        acceleration[1] = y / ACCELERATION_SCALE
        acceleration[2] = z / ACCELERATION_SCALE
    }

    fun onGyroscope(timeMs: Long, x: Float, y: Float, z: Float) {
        if (timeMs < nextFrameAt) return
        nextFrameAt = timeMs + FRAME_MS
        val frame = acceleration + floatArrayOf(x / ROTATION_SCALE, y / ROTATION_SCALE, z / ROTATION_SCALE)
        val energy = Motion.length(frame)
        frames.addLast(frame)

        if (!moving) {
            while (frames.size > LEAD_IN_FRAMES) frames.removeFirst()
            if (energy > START_ENERGY) {
                moving = true
                tooLong = false
                startedAt = timeMs
                lastMovedAt = timeMs
            }
            return
        }

        if (energy > STILL_ENERGY) lastMovedAt = timeMs
        val stillFor = timeMs - lastMovedAt
        if (stillFor < STILL_MS) {
            tooLong = timeMs - startedAt > MAX_MOTION_MS
            if (tooLong) while (frames.size > LEAD_IN_FRAMES) frames.removeFirst()
            return
        }

        val duration = lastMovedAt - startedAt
        val moved = frames.dropLast((stillFor / FRAME_MS).toInt())
        frames.clear()
        moving = false
        if (duration in MIN_MOTION_MS..MAX_MOTION_MS) onMotion(Motion.of(duration, moved))
    }

    companion object {
        /** How long the wrist has to be still before a motion counts as finished. */
        const val STILL_MS = 300L

        private const val FRAME_MS = 40L
        private const val LEAD_IN_FRAMES = 3
        private const val ACCELERATION_SCALE = 10f
        private const val ROTATION_SCALE = 5f
        private const val START_ENERGY = 0.35f
        private const val STILL_ENERGY = 0.2f
        private const val MIN_MOTION_MS = 200L
        private const val MAX_MOTION_MS = 3000L
    }
}
