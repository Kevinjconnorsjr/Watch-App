package com.example.wristgestures.link

import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.car.cleanVin
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.settings.Car
import com.example.wristgestures.settings.CustomGesture
import com.example.wristgestures.settings.Sensitivity
import com.example.wristgestures.settings.WatchSettings

/** What the watch does with the motions it senses. */
enum class WatchMode {
    /** Runs the action of each gesture. */
    ACTING,

    /** Shows which gesture it recognised without running the action. */
    TESTING,

    /** Learns a new gesture from repetitions. */
    RECORDING,
}

/** How far a recording has got. [mismatch] means the latest repetition has to be done again. */
data class RecordingProgress(val accepted: Int = 0, val mismatch: Boolean = false)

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
    /** The name of the last gesture recognised. */
    val lastGesture: String?,
    val lastGestureAtMillis: Long,
    val mode: WatchMode = WatchMode.ACTING,
    val recording: RecordingProgress = RecordingProgress(),
    /** How the last request to the car went, or what to do next while connecting to it. */
    val carMessage: String? = null,
    /** The watch app's build number. */
    val build: Int = 0,
    val updateMessage: String? = null,
) {
    fun encode(): ByteArray = buildList {
        settings.actions.forEach { (gesture, action) -> add("action.${gesture.name}=${action.name}") }
        settings.custom.forEach { add("custom.${it.id}=${it.action.name}=${it.name}") }
        add("sensitivity=${settings.sensitivity.name}")
        add("running=$running")
        add("startBlocked=$startBlocked")
        add("lastGesture=${lastGesture.orEmpty()}")
        add("lastGestureAt=$lastGestureAtMillis")
        add("mode=${mode.name}")
        add("recorded=${recording.accepted}")
        add("recordingMismatch=${recording.mismatch}")
        add("carVin=${settings.car?.vin.orEmpty()}")
        add("carPaired=${settings.car?.paired ?: false}")
        add("carMessage=${carMessage.orEmpty().replace('\n', ' ')}")
        add("build=$build")
        add("updateMessage=${updateMessage.orEmpty().replace('\n', ' ')}")
    }.joinToString("\n").encodeToByteArray()

    companion object {
        const val PATH = "/wrist-gestures/state"
        private const val CUSTOM = "custom."

        fun decode(bytes: ByteArray): WatchState {
            val fields = bytes.decodeToString().lines().filter { it.isNotEmpty() }.associate(::splitPair)
            fun field(name: String) = requireNotNull(fields[name]) { "Missing $name" }
            return WatchState(
                settings = WatchSettings(
                    actions = Gesture.entries.associateWith { WatchAction.valueOf(field("action.${it.name}")) },
                    sensitivity = Sensitivity.valueOf(field("sensitivity")),
                    custom = fields.filterKeys { it.startsWith(CUSTOM) }.map { (key, value) ->
                        val (action, name) = splitPair(value)
                        CustomGesture(key.removePrefix(CUSTOM), name, WatchAction.valueOf(action))
                    },
                    car = field("carVin").ifEmpty { null }?.let { Car(it, field("carPaired").toBooleanStrict()) },
                ),
                running = field("running").toBooleanStrict(),
                startBlocked = field("startBlocked").toBooleanStrict(),
                lastGesture = field("lastGesture").ifEmpty { null },
                lastGestureAtMillis = field("lastGestureAt").toLong(),
                mode = WatchMode.valueOf(field("mode")),
                recording = RecordingProgress(field("recorded").toInt(), field("recordingMismatch").toBooleanStrict()),
                carMessage = field("carMessage").ifEmpty { null },
                build = field("build").toInt(),
                updateMessage = field("updateMessage").ifEmpty { null },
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

    /** Works between different versions of the apps, so its path must never change. */
    data object Update : WatchCommand("/wrist-gestures/update")

    data class SetMode(val mode: WatchMode) : WatchCommand(PATH, mode.name) {
        companion object {
            const val PATH = "/wrist-gestures/set-mode"
        }
    }

    data class SetCustomAction(val id: String, val action: WatchAction) : WatchCommand(PATH, "$id=${action.name}") {
        companion object {
            const val PATH = "/wrist-gestures/set-custom-action"
        }
    }

    data class RenameCustom(val id: String, val name: String) : WatchCommand(PATH, "$id=$name") {
        companion object {
            const val PATH = "/wrist-gestures/rename-custom"
        }
    }

    data class DeleteCustom(val id: String) : WatchCommand(PATH, id) {
        companion object {
            const val PATH = "/wrist-gestures/delete-custom"
        }
    }

    data class SetCar(val vin: String) : WatchCommand(PATH, vin) {
        companion object {
            const val PATH = "/wrist-gestures/set-car"
        }
    }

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
            Update.path -> Update
            SetAction.PATH -> {
                val (gesture, action) = splitPair(payload.decodeToString())
                SetAction(Gesture.valueOf(gesture), WatchAction.valueOf(action))
            }
            SetMode.PATH -> SetMode(WatchMode.valueOf(payload.decodeToString()))
            SetCustomAction.PATH -> {
                val (id, action) = splitPair(payload.decodeToString())
                SetCustomAction(id, WatchAction.valueOf(action))
            }
            RenameCustom.PATH -> {
                val (id, typed) = splitPair(payload.decodeToString())
                RenameCustom(id, requireNotNull(CustomGesture.cleanName(typed)) { "Empty name" })
            }
            DeleteCustom.PATH -> DeleteCustom(payload.decodeToString())
            SetCar.PATH -> SetCar(requireNotNull(cleanVin(payload.decodeToString())) { "Not a VIN" })
            SetSensitivity.PATH -> SetSensitivity(Sensitivity.valueOf(payload.decodeToString()))
            else -> throw IllegalArgumentException("Unknown command $path")
        }
    }
}

private fun splitPair(line: String): Pair<String, String> {
    require('=' in line) { "Expected name=value but got '$line'" }
    return line.substringBefore('=') to line.substringAfter('=')
}
