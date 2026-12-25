package com.example.wristgestures.settings

import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture

enum class Sensitivity(val label: String, val factor: Float) {
    LOW("Low", 0.75f),
    MEDIUM("Medium", 1f),
    HIGH("High", 1.3f);

    fun next(): Sensitivity = entries[(ordinal + 1) % entries.size]
}

/** A gesture the user recorded. */
data class CustomGesture(val id: String, val name: String, val action: WatchAction) {
    companion object {
        private const val MAX_NAME_LENGTH = 30

        /** Makes typed text safe to use as a name, or returns null when nothing is left of it. */
        fun cleanName(typed: String): String? =
            typed.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH).trim().ifEmpty { null }
    }
}

/** The user's car. [paired] is true once the car has accepted the watch's key. */
data class Car(val vin: String, val paired: Boolean)

/** Everything the user can choose: an action for each gesture, their own gestures, and the sensitivity. */
data class WatchSettings(
    val actions: Map<Gesture, WatchAction>,
    val sensitivity: Sensitivity,
    val custom: List<CustomGesture> = emptyList(),
    val car: Car? = null,
)
