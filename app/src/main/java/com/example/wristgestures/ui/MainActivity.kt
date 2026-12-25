package com.example.wristgestures.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.example.wristgestures.WristGesturesApp
import com.example.wristgestures.action.ActionRunner
import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.gesture.GestureEngine
import com.example.wristgestures.link.RecordingProgress
import com.example.wristgestures.link.UpdateJob
import com.example.wristgestures.link.WatchMode
import com.example.wristgestures.service.GestureEvents
import com.example.wristgestures.service.GestureService
import com.example.wristgestures.settings.GestureSettings
import com.example.wristgestures.update.AppUpdater

class MainActivity : ComponentActivity() {

    private lateinit var settings: GestureSettings
    private lateinit var preview: ActionRunner

    // Notifications are needed for the "listening" notice and for flashing in the background.
    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            GestureService.start(this)
        }

    // Finding the car needs these. If they're refused, connecting says so.
    private val askCarPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            (application as WristGesturesApp).car.pair()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = GestureSettings(this)
        preview = ActionRunner(this)
        setContent {
            GestureScreen(
                settings = settings,
                onStart = ::startListening,
                onStop = { GestureService.stop(this) },
                // Car actions aren't previewed: scrolling past Honk shouldn't honk.
                onPreview = { if (it.carCommands.isEmpty()) preview.run(it) },
                onConnectCar = { askCarPermissions.launch(CAR_PERMISSIONS) },
                onKeepScreenOn = ::keepScreenOn,
                onUpdate = { UpdateJob.start(this) },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        GestureEvents.uiVisible = true
    }

    override fun onPause() {
        GestureEvents.uiVisible = false
        super.onPause()
    }

    override fun onDestroy() {
        preview.release()
        super.onDestroy()
    }

    private fun startListening() {
        val needsAsk = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsk) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            GestureService.start(this)
        }
    }

    private fun keepScreenOn(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) window.addFlags(flag) else window.clearFlags(flag)
    }

    private companion object {
        val CAR_PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
}

@Composable
private fun GestureScreen(
    settings: GestureSettings,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPreview: (WatchAction) -> Unit,
    onConnectCar: () -> Unit,
    onKeepScreenOn: (Boolean) -> Unit,
    onUpdate: () -> Unit,
) {
    val running by GestureEvents.running.collectAsState()
    val last by GestureEvents.lastGesture.collectAsState()
    val mode by GestureEvents.mode.collectAsState()
    val recording by GestureEvents.recording.collectAsState()
    val chosen by remember { settings.changes() }.collectAsState(initial = settings.current())
    val carMessage by GestureEvents.carMessage.collectAsState()
    val carPairing by GestureEvents.carPairing.collectAsState()
    LaunchedEffect(carPairing) { onKeepScreenOn(carPairing) }
    val updateMessage by AppUpdater.message.collectAsState()
    val listState = rememberScalingLazyListState()

    MaterialTheme {
        Scaffold(
            timeText = { TimeText() },
            positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
        ) {
            ScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                item { ListHeader { Text("Wrist Gestures") } }

                item {
                    Chip(
                        onClick = if (running) onStop else onStart,
                        label = { Text(if (running) "Stop listening" else "Start listening") },
                        secondaryLabel = {
                            Text(
                                when {
                                    !running -> "Off"
                                    mode == WatchMode.RECORDING -> "Recording"
                                    last == null -> "Waiting for a gesture"
                                    else -> "Last: ${last!!.name}"
                                }
                            )
                        },
                        colors = if (running) ChipDefaults.secondaryChipColors() else ChipDefaults.primaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Gesture.entries.forEach { gesture ->
                    item {
                        Chip(
                            onClick = {
                                val next = chosen.actions.getValue(gesture).next()
                                settings.setAction(gesture, next)
                                onPreview(next)
                            },
                            label = { Text(gesture.label) },
                            secondaryLabel = { Text(chosen.actions.getValue(gesture).label) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                chosen.custom.forEach { gesture ->
                    item {
                        Chip(
                            onClick = {
                                val next = gesture.action.next()
                                settings.setCustomAction(gesture.id, next)
                                onPreview(next)
                            },
                            label = { Text(gesture.name) },
                            secondaryLabel = { Text(gesture.action.label) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item {
                    val active = mode == WatchMode.RECORDING
                    Chip(
                        onClick = {
                            GestureEvents.mode.value = if (active) WatchMode.ACTING else WatchMode.RECORDING
                            if (!running) onStart()
                        },
                        label = { Text(if (active) "Cancel recording" else "Record a gesture") },
                        secondaryLabel = { Text(if (active) recordingHint(recording) else "Do it ${GestureEngine.REPETITIONS} times") },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    val active = mode == WatchMode.TESTING
                    Chip(
                        onClick = {
                            GestureEvents.mode.value = if (active) WatchMode.ACTING else WatchMode.TESTING
                            if (!running) onStart()
                        },
                        label = { Text(if (active) "Stop testing" else "Test gestures") },
                        secondaryLabel = { Text(if (active) last?.name ?: "Try a gesture" else "Actions stay off") },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    Chip(
                        onClick = { settings.sensitivity = chosen.sensitivity.next() },
                        label = { Text("Sensitivity") },
                        secondaryLabel = { Text(chosen.sensitivity.label) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    val car = chosen.car
                    Chip(
                        onClick = onConnectCar,
                        enabled = car != null && !carPairing,
                        label = { Text(if (car?.paired == true) "Car connected" else "Connect to car") },
                        secondaryLabel = {
                            Text(
                                when {
                                    car == null -> "Add VIN on phone"
                                    car.paired -> "Tap to reconnect"
                                    else -> "Sit in the car first"
                                }
                            )
                        },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                carMessage?.let { message ->
                    item { Text(message, style = MaterialTheme.typography.caption1, textAlign = TextAlign.Center) }
                }

                item {
                    Chip(
                        onClick = onUpdate,
                        label = { Text("Update app") },
                        secondaryLabel = { Text("Get the newest build") },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                updateMessage?.let { message ->
                    item { Text(message, style = MaterialTheme.typography.caption1, textAlign = TextAlign.Center) }
                }

                item {
                    Text(
                        "Tap a gesture to change its action.\n" +
                            Gesture.entries.joinToString("\n") { "${it.label}: ${it.howTo}" },
                        style = MaterialTheme.typography.caption3,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun recordingHint(progress: RecordingProgress): String = when {
    progress.mismatch -> "Too different, try again"
    progress.accepted == 0 -> "Do your gesture"
    else -> "Again: ${progress.accepted} of ${GestureEngine.REPETITIONS} done"
}
