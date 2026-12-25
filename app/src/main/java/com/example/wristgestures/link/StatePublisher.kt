package com.example.wristgestures.link

import android.content.Context
import android.util.Log
import com.example.wristgestures.service.GestureEvents
import com.example.wristgestures.settings.GestureSettings
import com.example.wristgestures.update.App
import com.example.wristgestures.update.AppUpdater
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Shares the watch's settings and status with the phone app whenever they change. */
class StatePublisher(private val context: Context) {

    private val build = AppUpdater(context, App.WATCH).currentBuild

    fun start(scope: CoroutineScope) {
        val states = combine(
            GestureSettings(context).changes(),
            GestureEvents.running,
            combine(GestureEvents.startBlocked, GestureEvents.lastGesture, ::Pair),
            combine(GestureEvents.mode, GestureEvents.recording, ::Pair),
            combine(GestureEvents.carMessage, AppUpdater.message, ::Pair),
        ) { settings, running, (startBlocked, last), (mode, recording), (carMessage, updateMessage) ->
            WatchState(settings, running, startBlocked, last?.name, last?.atMillis ?: 0, mode, recording, carMessage, build, updateMessage)
        }
        scope.launch { states.collect(::publish) }
    }

    private fun publish(state: WatchState) {
        val request = PutDataRequest.create(WatchState.PATH).setData(state.encode()).setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
            .addOnFailureListener { Log.w("StatePublisher", "Couldn't share the watch's state with the phone", it) }
    }
}
