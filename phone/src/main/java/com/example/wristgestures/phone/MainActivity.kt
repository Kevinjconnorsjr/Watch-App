package com.example.wristgestures.phone

import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.car.cleanVin
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.gesture.GestureEngine
import com.example.wristgestures.link.WatchCommand
import com.example.wristgestures.link.WatchMode
import com.example.wristgestures.link.WatchState
import com.example.wristgestures.settings.CustomGesture
import com.example.wristgestures.settings.Sensitivity
import com.example.wristgestures.update.AppUpdater
import java.util.Date

private val LightColors = lightColorScheme(primary = Color(0xFF1F6F54), onPrimary = Color.White)
private val DarkColors = darkColorScheme(primary = Color(0xFF6FCFAA), onPrimary = Color(0xFF00382A))

class MainActivity : ComponentActivity() {

    private val connection: WatchConnection by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val state by connection.state.collectAsState()
                    ControlScreen(
                        state = state,
                        phoneBuild = connection.phoneBuild,
                        onRefresh = connection::refresh,
                        onCommand = connection::send,
                        onUpdate = connection::updateBoth,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        connection.refresh()
    }
}

@Composable
private fun ControlScreen(
    state: ConnectionState,
    phoneBuild: Int,
    onRefresh: () -> Unit,
    onCommand: (WatchCommand) -> Unit,
    onUpdate: () -> Unit,
) {
    Column(
        modifier = Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Wrist Gestures", style = MaterialTheme.typography.headlineMedium)
        ConnectionRow(state, onRefresh)
        state.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        val watch = state.watch
        if (watch != null) {
            val connected = state.watchName != null
            ListeningCard(watch, connected, onCommand)
            ActionsCard(watch, connected, onCommand)
            CustomGesturesCard(watch, connected, onCommand)
            SensitivityCard(watch, connected, onCommand)
            CarCard(watch, connected, onCommand)
        } else {
            Text("Install Wrist Gestures on your watch and open it once. Its settings will then appear here.")
        }
        UpdateCard(watch, connected = state.watchName != null, phoneBuild, onUpdate)
    }
}

@Composable
private fun ConnectionRow(state: ConnectionState, onRefresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = state.watchName?.let { "Connected to $it" }
                ?: "Watch not connected. Any settings shown are the last ones received.",
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRefresh) { Text("Refresh") }
    }
}

@Composable
private fun ListeningCard(watch: WatchState, enabled: Boolean, onCommand: (WatchCommand) -> Unit) {
    val context = LocalContext.current
    SettingsCard(title = if (watch.running) "Listening for gestures" else "Not listening") {
        val last = watch.lastGesture
        Text(
            if (last == null) {
                "No gesture detected yet"
            } else {
                "Last gesture: $last at ${DateFormat.getTimeFormat(context).format(Date(watch.lastGestureAtMillis))}"
            }
        )
        if (watch.startBlocked) {
            Text(
                "Android needs you to start this on the watch. Open Wrist Gestures there and tap Start listening.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (watch.running) {
            OutlinedButton(onClick = { onCommand(WatchCommand.Stop) }, enabled = enabled) { Text("Stop listening") }
        } else {
            Button(onClick = { onCommand(WatchCommand.Start) }, enabled = enabled) { Text("Start listening") }
        }
    }
}

@Composable
private fun ActionsCard(watch: WatchState, enabled: Boolean, onCommand: (WatchCommand) -> Unit) {
    SettingsCard(title = "What each gesture does") {
        Gesture.entries.forEach { gesture ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(gesture.label, style = MaterialTheme.typography.titleSmall)
                    Text(gesture.howTo, style = MaterialTheme.typography.bodySmall)
                }
                ActionPicker(watch.settings.actions.getValue(gesture), enabled) { action ->
                    onCommand(WatchCommand.SetAction(gesture, action))
                }
            }
        }
    }
}

@Composable
private fun CustomGesturesCard(watch: WatchState, enabled: Boolean, onCommand: (WatchCommand) -> Unit) {
    var editing by remember { mutableStateOf<CustomGesture?>(null) }
    SettingsCard(title = "Your own gestures") {
        when (watch.mode) {
            WatchMode.RECORDING -> Text(recordingInstructions(watch))
            WatchMode.TESTING -> Text("Test mode is on. Try a gesture and its name appears under Last gesture. Actions stay off.")
            WatchMode.ACTING -> Text("Record any wrist motion, then choose what it does. Test mode shows what the watch recognises without running actions.")
        }
        watch.settings.custom.forEach { gesture ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(gesture.name, style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { editing = gesture }, enabled = enabled) { Text("Rename or delete") }
                }
                ActionPicker(gesture.action, enabled) { onCommand(WatchCommand.SetCustomAction(gesture.id, it)) }
            }
        }
        ModeButton(watch, WatchMode.RECORDING, "Record a gesture", "Cancel recording", enabled, onCommand)
        ModeButton(watch, WatchMode.TESTING, "Test gestures", "Stop testing", enabled, onCommand)
    }
    editing?.let { gesture ->
        EditDialog(gesture, onDismiss = { editing = null }) { command ->
            editing = null
            onCommand(command)
        }
    }
}

private fun recordingInstructions(watch: WatchState): String {
    val done = watch.recording.accepted
    return when {
        watch.recording.mismatch -> "That one looked different from the first. Hold still, then try it again."
        done == 0 -> "Hold your wrist still for a second, then do your gesture. Hold still again until the watch vibrates."
        else -> "Got it. $done of ${GestureEngine.REPETITIONS} done. Do the same gesture again."
    }
}

@Composable
private fun ModeButton(
    watch: WatchState,
    mode: WatchMode,
    startLabel: String,
    stopLabel: String,
    enabled: Boolean,
    onCommand: (WatchCommand) -> Unit,
) {
    if (watch.mode == mode) {
        OutlinedButton(onClick = { onCommand(WatchCommand.SetMode(WatchMode.ACTING)) }, enabled = enabled) { Text(stopLabel) }
    } else {
        Button(onClick = { onCommand(WatchCommand.SetMode(mode)) }, enabled = enabled) { Text(startLabel) }
    }
}

@Composable
private fun EditDialog(gesture: CustomGesture, onDismiss: () -> Unit, onCommand: (WatchCommand) -> Unit) {
    var typed by remember { mutableStateOf(gesture.name) }
    val name = CustomGesture.cleanName(typed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit gesture") },
        text = { OutlinedTextField(value = typed, onValueChange = { typed = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = {
            TextButton(
                onClick = { name?.let { onCommand(WatchCommand.RenameCustom(gesture.id, it)) } },
                enabled = name != null,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { onCommand(WatchCommand.DeleteCustom(gesture.id)) }) { Text("Delete") } },
    )
}

@Composable
private fun ActionPicker(selected: WatchAction, enabled: Boolean, onPick: (WatchAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(selected.label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            WatchAction.entries.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        open = false
                        onPick(action)
                    },
                )
            }
        }
    }
}

@Composable
private fun SensitivityCard(watch: WatchState, enabled: Boolean, onCommand: (WatchCommand) -> Unit) {
    SettingsCard(title = "Sensitivity") {
        Text("Choose High if gestures are hard to trigger, or Low if they go off by accident.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sensitivity.entries.forEach { option ->
                FilterChip(
                    selected = option == watch.settings.sensitivity,
                    onClick = { onCommand(WatchCommand.SetSensitivity(option)) },
                    label = { Text(option.label) },
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun CarCard(watch: WatchState, enabled: Boolean, onCommand: (WatchCommand) -> Unit) {
    val car = watch.settings.car
    var typed by remember(car?.vin) { mutableStateOf(car?.vin.orEmpty()) }
    val vin = cleanVin(typed)
    SettingsCard(title = if (car?.paired == true) "Tesla connected" else "Connect your Tesla") {
        if (car == null) {
            Text("Enter your car's VIN. It's in the Tesla app and on the car's screen under Controls, Software.")
        } else if (!car.paired) {
            Text("Now sit in the car with a key card, open Wrist Gestures on the watch and tap Connect to car.")
        } else {
            Text("You can give any gesture a car action. They work while the watch is within Bluetooth range of the car.")
        }
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("VIN") },
            supportingText = { if (typed.isNotBlank() && vin == null) Text("A VIN has 17 letters and numbers, never I, O or Q") },
            singleLine = true,
            enabled = enabled,
        )
        if (vin != null && vin != car?.vin) {
            Button(onClick = { onCommand(WatchCommand.SetCar(vin)) }, enabled = enabled) { Text("Save VIN") }
        }
        watch.carMessage?.let { Text("Last message: $it") }
    }
}

/** Works even when the watch app is too old for the rest of the screen. */
@Composable
private fun UpdateCard(watch: WatchState?, connected: Boolean, phoneBuild: Int, onUpdate: () -> Unit) {
    val phoneMessage by AppUpdater.message.collectAsState()
    SettingsCard(title = "App updates") {
        Text("Phone: build $phoneBuild. Watch: ${watch?.let { "build ${it.build}" } ?: "not known yet"}.")
        Text("The apps close while they update. Afterwards, open the watch app and tap Start listening.")
        if (!connected) Text("The watch isn't connected, so only the phone app will update.")
        Button(onClick = onUpdate) { Text(if (connected) "Update both apps" else "Update phone app") }
        phoneMessage?.let { Text("Phone: $it") }
        watch?.updateMessage?.let { Text("Watch: $it") }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
