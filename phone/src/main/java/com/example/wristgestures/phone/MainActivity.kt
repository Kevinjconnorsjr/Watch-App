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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.link.WatchCommand
import com.example.wristgestures.link.WatchState
import com.example.wristgestures.settings.Sensitivity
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
                    ControlScreen(state, onRefresh = connection::refresh, onCommand = connection::send)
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
private fun ControlScreen(state: ConnectionState, onRefresh: () -> Unit, onCommand: (WatchCommand) -> Unit) {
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
            SensitivityCard(watch, connected, onCommand)
        } else {
            Text("Install Wrist Gestures on your watch and open it once. Its settings will then appear here.")
        }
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
                "Last gesture: ${last.label} at ${DateFormat.getTimeFormat(context).format(Date(watch.lastGestureAtMillis))}"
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
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
