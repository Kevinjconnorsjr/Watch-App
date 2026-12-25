package com.example.wristgestures.phone

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.wristgestures.link.WatchCommand
import com.example.wristgestures.link.WatchState
import com.example.wristgestures.update.App
import com.example.wristgestures.update.AppUpdater
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the phone screen shows. [watch] is null until the watch has shared its state. */
data class ConnectionState(
    val watchName: String? = null,
    val watch: WatchState? = null,
    val problem: String? = null,
)

/** Finds the watch, shows its state and sends it commands. */
class WatchConnection(application: Application) : AndroidViewModel(application) {

    private val dataClient = Wearable.getDataClient(application)
    private val messageClient = Wearable.getMessageClient(application)
    private val capabilityClient = Wearable.getCapabilityClient(application)
    private var node: Node? = null

    private val mutableState = MutableStateFlow(ConnectionState())
    val state: StateFlow<ConnectionState> = mutableState

    private val dataListener = DataClient.OnDataChangedListener { events ->
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach { show(it.dataItem) }
    }

    private val updater = AppUpdater(application, App.PHONE)
    val phoneBuild = updater.currentBuild

    init {
        dataClient.addListener(dataListener).reportFailure("Couldn't listen to the watch")
    }

    override fun onCleared() {
        dataClient.removeListener(dataListener)
    }

    /** Looks for the watch again and asks it for its latest state. */
    fun refresh() {
        mutableState.update { it.copy(problem = null) }
        dataClient.dataItems
            .addOnSuccessListener { items ->
                items.forEach(::show)
                items.release()
            }
            .reportFailure("Couldn't read the watch's settings")
        capabilityClient.getCapability(WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { capability ->
                val nodes = capability.nodes
                node = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
                mutableState.update { it.copy(watchName = node?.displayName) }
                if (node != null) send(WatchCommand.SendState)
            }
            .reportFailure("Couldn't look for the watch")
    }

    fun send(command: WatchCommand) {
        val target = node
        if (target == null) {
            mutableState.update { it.copy(problem = "The watch isn't connected, so nothing was changed.") }
            return
        }
        messageClient.sendMessage(target.id, command.path, command.payload)
            .addOnSuccessListener { mutableState.update { it.copy(problem = null) } }
            .reportFailure("The watch didn't get that change")
    }

    /** Updates both apps. The watch is asked first, because updating this app closes it. */
    fun updateBoth() {
        if (node != null) send(WatchCommand.Update)
        viewModelScope.launch(Dispatchers.IO) { updater.update() }
    }

    private fun show(item: DataItem) {
        if (item.uri.path != WatchState.PATH) return
        val bytes = item.data ?: return showProblem("The watch sent an empty message", null)
        try {
            val watch = WatchState.decode(bytes)
            mutableState.update { it.copy(watch = watch) }
        } catch (e: IllegalArgumentException) {
            showProblem("The watch and phone apps are different versions. Tap Update both apps.", e)
        }
    }

    private fun Task<*>.reportFailure(message: String) {
        addOnFailureListener { showProblem("$message. Check that Bluetooth is on and try again.", it) }
    }

    private fun showProblem(message: String, cause: Exception?) {
        Log.w("WatchConnection", message, cause)
        mutableState.update { it.copy(problem = message) }
    }

    private companion object {
        /** Declared by the watch app in its res/values/wear.xml. */
        const val WATCH_CAPABILITY = "wrist_gestures_watch"
    }
}
