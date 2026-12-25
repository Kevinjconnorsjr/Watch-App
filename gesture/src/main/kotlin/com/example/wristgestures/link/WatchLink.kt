package com.example.wristgestures.link

import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.settings.Sensitivity
import com.example.wristgestures.settings.WatchSettings

/**
 * What the watch tells the phone. The watch owns the settings: the phone shows this state and
 * asks for changes with a [WatchCommand].
 *
 * Decoding throws [IllegalArgumentException] when the data comes from an incompatible app version.
 */
data class WatchState(
    val settings: WatchSettings,
    val running: Boolean,
    /** True when Android refused to start listening until the watch app is opened. */
    val startBlocked: Boolean,
    val lastGesture: Gesture?,
    val lastGestureAtMillis: Long,
) {
    fun encode(): ByteArray = buildList {
        settings.actions.forEach { (gesture, action) -> add("action.${gesture.name}=${action.name}") }
        add("sensitivity=${settings.sensitivity.name}")
        add("running=$running")
        add("startBlocked=$startBlocked")
        add("lastGesture=${lastGesture?.name.orEmpty()}")
        add("lastGestureAt=$lastGestureAtMillis")
    }.joinToString("\n").encodeToByteArray()

    companion object {
        const val PATH = "/wrist-gestures/state"

        fun decode(bytes: ByteArray): WatchState {
            val fields = bytes.decodeToString().lines().filter { it.isNotEmpty() }.associate(::splitPair)
            fun field(name: String) = requireNotNull(fields[name]) { "Missing $name" }
            return WatchState(
                settings = WatchSettings(
                    actions = Gesture.entries.associateWith { WatchAction.valueOf(field("action.${it.name}")) },
                    sensitivity = Sensitivity.valueOf(field("sensitivity")),
                ),
                running = field("running").toBooleanStrict(),
                startBlocked = field("startBlocked").toBooleanStrict(),
                lastGesture = field("lastGesture").takeIf { it.isNotEmpty() }?.let(Gesture::valueOf),
                lastGestureAtMillis = field("lastGestureAt").toLong(),
            )
        }
    }
}

/** What the phone asks the watch to do. Decoding rejects unknown data like [WatchState] does. */
sealed class WatchCommand(val path: String, text: String = "") {
    val payload: ByteArray = text.encodeToByteArray()

    data object Start : WatchCommand("/wrist-gestures/start")
    data object Stop : WatchCommand("/wrist-gestures/stop")
    data object SendState : WatchCommand("/wrist-gestures/send-state")

    data class SetAction(val gesture: Gesture, val action: WatchAction) :
        WatchCommand(PATH, "${gesture.name}=${action.name}") {
        companion object {
            const val PATH = "/wrist-gestures/set-action"
        }
    }

    data class SetSensitivity(val sensitivity: Sensitivity) : WatchCommand(PATH, sensitivity.name) {
        companion object {
            const val PATH = "/wrist-gestures/set-sensitivity"
        }
    }

    companion object {
        fun decode(path: String, payload: ByteArray): WatchCommand = when (path) {
            Start.path -> Start
            Stop.path -> Stop
            SendState.path -> SendState
            SetAction.PATH -> {
                val (gesture, action) = splitPair(payload.decodeToString())
                SetAction(Gesture.valueOf(gesture), WatchAction.valueOf(action))
            }
            SetSensitivity.PATH -> SetSensitivity(Sensitivity.valueOf(payload.decodeToString()))
            else -> throw IllegalArgumentException("Unknown command $path")
        }
    }
}

private fun splitPair(line: String): Pair<String, String> {
    require('=' in line) { "Expected name=value but got '$line'" }
    return line.substringBefore('=') to line.substringAfter('=')
}
