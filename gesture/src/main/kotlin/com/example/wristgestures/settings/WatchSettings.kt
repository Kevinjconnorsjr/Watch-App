package com.example.wristgestures.settings

import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture

enum class Sensitivity(val label: String, val factor: Float) {
    LOW("Low", 0.75f),
    MEDIUM("Medium", 1f),
    HIGH("High", 1.3f);

    fun next(): Sensitivity = entries[(ordinal + 1) % entries.size]
}

/** Everything the user can choose: one action for each gesture, and the sensitivity. */
data class WatchSettings(
    val actions: Map<Gesture, WatchAction>,
    val sensitivity: Sensitivity,
)
