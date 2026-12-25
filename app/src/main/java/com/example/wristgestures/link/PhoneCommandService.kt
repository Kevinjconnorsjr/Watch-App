package com.example.wristgestures.link

import android.util.Log
import com.example.wristgestures.service.GestureEvents
import com.example.wristgestures.service.GestureService
import com.example.wristgestures.settings.GestureSettings
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/** Carries out what the phone app asks for, even when the watch app is closed. */
class PhoneCommandService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        val command = try {
            WatchCommand.decode(event.path, event.data)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Ignored a command this version doesn't know: ${event.path}", e)
            return
        }
        when (command) {
            WatchCommand.Start -> startListening()
            WatchCommand.Stop -> GestureService.stop(this)
            // Receiving any message starts the app process, which publishes the current state.
            WatchCommand.SendState -> Log.d(TAG, "The phone asked for the current state")
            WatchCommand.Update -> UpdateJob.start(this)
            is WatchCommand.SetMode -> setMode(command.mode)
            is WatchCommand.SetCustomAction -> GestureSettings(this).setCustomAction(command.id, command.action)
            is WatchCommand.RenameCustom -> GestureSettings(this).renameCustom(command.id, command.name)
            is WatchCommand.DeleteCustom -> GestureSettings(this).deleteCustom(command.id)
            is WatchCommand.SetCar -> GestureSettings(this).carVin = command.vin
            is WatchCommand.SetAction -> GestureSettings(this).setAction(command.gesture, command.action)
            is WatchCommand.SetSensitivity -> GestureSettings(this).sensitivity = command.sensitivity
        }
    }

    /** Testing and recording need the sensors, so they start listening first. */
    private fun setMode(mode: WatchMode) {
        if (mode != WatchMode.ACTING && !GestureEvents.running.value && !startListening()) return
        GestureEvents.mode.value = mode
    }

    /** Android may refuse to start listening in the background, so the phone is told when it does. */
    private fun startListening(): Boolean =
        try {
            GestureService.start(this)
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android needs the watch app open before it can start listening", e)
            GestureEvents.startBlocked.value = true
            false
        }

    private companion object {
        const val TAG = "PhoneCommandService"
    }
}
