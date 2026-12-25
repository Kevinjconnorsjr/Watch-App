package com.example.wristgestures.service

import com.example.wristgestures.link.RecordingProgress
import com.example.wristgestures.link.WatchMode
import kotlinx.coroutines.flow.MutableStateFlow

data class DetectedGesture(val name: String, val atMillis: Long)

/** Shared state between the background service and the watch screen. */
object GestureEvents {
    val running = MutableStateFlow(false)
    /** True after the phone asked to start and Android refused; cleared once listening starts. */
    val startBlocked = MutableStateFlow(false)
    val mode = MutableStateFlow(WatchMode.ACTING)
    val recording = MutableStateFlow(RecordingProgress())
    val lastGesture = MutableStateFlow<DetectedGesture?>(null)

    /** True while the app's main screen is showing. */
    @Volatile
    var uiVisible = false
}
