package com.example.wristgestures.link

import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.settings.Sensitivity
import com.example.wristgestures.settings.WatchSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks that what one device sends is what the other device reads. */
class WatchLinkTest {

    private val settings = WatchSettings(
        actions = mapOf(
            Gesture.FLICK to WatchAction.CHIME,
            Gesture.SHAKE to WatchAction.NONE,
            Gesture.TWIST to WatchAction.FLASH,
        ),
        sensitivity = Sensitivity.HIGH,
    )

    @Test
    fun watchStateSurvivesTheTrip() {
        val states = listOf(
            WatchState(settings, running = true, startBlocked = false, lastGesture = Gesture.TWIST, lastGestureAtMillis = 1_798_000_000_123),
            WatchState(settings, running = false, startBlocked = true, lastGesture = null, lastGestureAtMillis = 0),
        )
        states.forEach { assertEquals(it, WatchState.decode(it.encode())) }
    }

    @Test
    fun everyCommandSurvivesTheTrip() {
        val commands = listOf(
            WatchCommand.Start,
            WatchCommand.Stop,
            WatchCommand.SendState,
            WatchCommand.SetAction(Gesture.SHAKE, WatchAction.BEEP),
            WatchCommand.SetSensitivity(Sensitivity.LOW),
        )
        commands.forEach { assertEquals(it, WatchCommand.decode(it.path, it.payload)) }
    }

    @Test
    fun messagesFromADifferentVersionAreRejected() {
        val valid = WatchState(settings, running = true, startBlocked = false, lastGesture = null, lastGestureAtMillis = 0)
        val text = valid.encode().decodeToString()
        val brokenStates = listOf("", text.replace("CHIME", "DANCE"), text.replace("running=true", "running=maybe"), text.replace("sensitivity=HIGH", ""))
        brokenStates.forEach { broken ->
            assertFailsWith<IllegalArgumentException>(broken) { WatchState.decode(broken.encodeToByteArray()) }
        }

        val brokenCommands = listOf("/wrist-gestures/unknown" to "", WatchCommand.SetAction.PATH to "FLICK", WatchCommand.SetAction.PATH to "WAVE=BEEP")
        brokenCommands.forEach { (path, payload) ->
            assertFailsWith<IllegalArgumentException>("$path $payload") { WatchCommand.decode(path, payload.encodeToByteArray()) }
        }
    }
}
