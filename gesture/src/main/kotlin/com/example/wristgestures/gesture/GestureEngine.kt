package com.example.wristgestures.gesture

/**
 * Recognises both the built-in gestures and the ones the user recorded, and records new ones.
 *
 * A recorded gesture is matched once the movement ends. While there are recorded gestures, a
 * built-in gesture waits for the end of the movement too, so that a recorded one can win.
 */
class GestureEngine(
    config: DetectorConfig = DetectorConfig(),
    private val listener: Listener,
) {
    interface Listener {
        /** [id] is a [Gesture] name, or a key of [customGestures]. */
        fun onGesture(id: String)

        /** [accepted] repetitions are done. [mismatch] means the latest one didn't look like the first. */
        fun onRecordingProgress(accepted: Int, mismatch: Boolean)
        fun onRecorded(templates: List<Motion>)
        fun onRecordingTimedOut()
    }

    /** The repetitions recorded for each custom gesture, by gesture id. */
    var customGestures: Map<String, List<Motion>> = emptyMap()

    /** Above 1, recorded gestures match more loosely. */
    var sensitivity = 1f

    var config: DetectorConfig
        get() = builtIn.config
        set(value) {
            builtIn.config = value
        }

    private val builtIn = GestureDetector(config, ::onBuiltIn)
    private val segmenter = MotionSegmenter(::onMotion)
    private var now = 0L
    private var waiting: Gesture? = null
    private var quietUntil = Long.MIN_VALUE
    private var recording: Recording? = null

    private class Recording {
        var startedAt: Long? = null
        var ready = 0L
        val accepted = mutableListOf<Motion>()
    }

    fun startRecording() {
        recording = Recording()
        waiting = null
    }

    fun cancelRecording() {
        recording = null
    }

    fun onLinearAcceleration(timeMs: Long, x: Float, y: Float, z: Float) {
        now = timeMs
        segmenter.onLinearAcceleration(x, y, z)
        builtIn.onLinearAcceleration(timeMs, x, y, z)
    }

    fun onGyroscope(timeMs: Long, x: Float, y: Float, z: Float) {
        now = timeMs
        builtIn.onGyroscope(timeMs, x, y, z)
        segmenter.onGyroscope(timeMs, x, y, z)
        checkRecordingTime()
        val gesture = waiting
        if (gesture != null && !segmenter.undecided) {
            waiting = null
            listener.onGesture(gesture.name)
        }
    }

    private fun onBuiltIn(gesture: Gesture) {
        when {
            recording != null || now < quietUntil -> Unit
            customGestures.isNotEmpty() && segmenter.undecided -> waiting = gesture
            else -> listener.onGesture(gesture.name)
        }
    }

    private fun onMotion(motion: Motion) {
        val current = recording
        if (current != null) {
            record(current, motion)
            return
        }
        val best = customGestures
            .mapValues { (_, templates) -> templates.minOf(motion::distanceTo) / allowedDistance(templates) }
            .minByOrNull { it.value }
        if (best != null && best.value <= 1f) {
            waiting = null
            quietUntil = now + config.cooldownMs
            listener.onGesture(best.key)
        }
    }

    private fun record(current: Recording, motion: Motion) {
        val beganAt = now - MotionSegmenter.STILL_MS - motion.durationMs
        if (current.startedAt == null || beganAt < current.ready) return
        val first = current.accepted.firstOrNull()
        val mismatch = first != null && motion.distanceTo(first) > MAX_DISTANCE
        if (!mismatch) current.accepted += motion
        // The watch vibrates after each repetition, which would look like the next motion.
        current.ready = now + VIBRATION_MS
        listener.onRecordingProgress(current.accepted.size, mismatch)
        if (current.accepted.size == REPETITIONS) {
            recording = null
            quietUntil = now + config.cooldownMs
            listener.onRecorded(current.accepted)
        }
    }

    private fun checkRecordingTime() {
        val current = recording ?: return
        val startedAt = current.startedAt ?: now.also {
            current.startedAt = it
            // Tapping the record button moves the wrist too, so the first moment doesn't count.
            current.ready = it + GET_READY_MS
        }
        if (now - startedAt > RECORDING_TIMEOUT_MS) {
            recording = null
            listener.onRecordingTimedOut()
        }
    }

    /** Looser when the user's own repetitions varied more, within limits. */
    private fun allowedDistance(templates: List<Motion>): Float {
        val spread = templates.maxOf { a -> templates.maxOf { b -> a.distanceTo(b) } }
        return (spread * SPREAD_MARGIN).coerceIn(MIN_DISTANCE, MAX_DISTANCE) * sensitivity
    }

    companion object {
        const val REPETITIONS = 3
        private const val GET_READY_MS = 1000L
        private const val VIBRATION_MS = 700L
        private const val RECORDING_TIMEOUT_MS = 60_000L
        private const val SPREAD_MARGIN = 1.4f
        private const val MIN_DISTANCE = 0.35f
        private const val MAX_DISTANCE = 0.55f
    }
}
