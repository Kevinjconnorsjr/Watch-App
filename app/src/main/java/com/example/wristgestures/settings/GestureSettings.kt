package com.example.wristgestures.settings

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.gesture.Gesture
import com.example.wristgestures.gesture.Motion
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Remembers which action each gesture performs, plus the sensitivity. */
class GestureSettings(context: Context) {
    val prefs: SharedPreferences =
        context.getSharedPreferences("gesture_settings", Context.MODE_PRIVATE)

    fun current() = WatchSettings(Gesture.entries.associateWith(::actionFor), sensitivity, customGestures(), carVin?.let { Car(it, paired = carAddress != null) })

    /** The current settings, then again after every change, whichever device made it. */
    fun changes(): Flow<WatchSettings> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(current()) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(current())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun actionFor(gesture: Gesture): WatchAction =
        prefs.getString(key(gesture), null)
            ?.let { saved -> WatchAction.entries.firstOrNull { it.name == saved } }
            ?: defaultAction(gesture)

    fun setAction(gesture: Gesture, action: WatchAction) =
        prefs.edit { putString(key(gesture), action.name) }

    var sensitivity: Sensitivity
        get() = prefs.getString(KEY_SENSITIVITY, null)
            ?.let { saved -> Sensitivity.entries.firstOrNull { it.name == saved } }
            ?: Sensitivity.MEDIUM
        set(value) = prefs.edit { putString(KEY_SENSITIVITY, value.name) }

    /** Changing the VIN means a different car, which has to be connected again. */
    var carVin: String?
        get() = prefs.getString(KEY_CAR_VIN, null)
        set(value) {
            if (value == carVin) return
            prefs.edit {
                putString(KEY_CAR_VIN, value)
                remove(KEY_CAR_ADDRESS)
            }
        }

    /** The car's Bluetooth address, saved once the car has accepted the watch's key. */
    var carAddress: String?
        get() = prefs.getString(KEY_CAR_ADDRESS, null)
        set(value) = prefs.edit { putString(KEY_CAR_ADDRESS, value) }

    fun customGestures(): List<CustomGesture> = customIds().map { id ->
        CustomGesture(
            id = id,
            name = checkNotNull(prefs.getString(nameKey(id), null)) { "No name saved for $id" },
            action = WatchAction.valueOf(checkNotNull(prefs.getString(actionKey(id), null)) { "No action saved for $id" }),
        )
    }

    /** The recorded repetitions of each custom gesture, by id. */
    fun templates(): Map<String, List<Motion>> = customIds().associateWith { id ->
        checkNotNull(prefs.getString(motionsKey(id), null)) { "No motions saved for $id" }.lines().map(Motion::decode)
    }

    /** Saves a new gesture that does nothing until the user picks an action. */
    fun addCustom(templates: List<Motion>) {
        val number = (prefs.getInt(KEY_CUSTOM_COUNT, 0)) + 1
        val id = "custom-$number"
        prefs.edit {
            putInt(KEY_CUSTOM_COUNT, number)
            putString(nameKey(id), "My gesture $number")
            putString(actionKey(id), WatchAction.NONE.name)
            putString(motionsKey(id), templates.joinToString("\n") { it.encode() })
            putString(KEY_CUSTOM_IDS, (customIds() + id).joinToString(","))
        }
    }

    fun setCustomAction(id: String, action: WatchAction) = editCustom(id) { putString(actionKey(id), action.name) }

    fun renameCustom(id: String, name: String) = editCustom(id) { putString(nameKey(id), name) }

    fun deleteCustom(id: String) = editCustom(id) {
        putString(KEY_CUSTOM_IDS, (customIds() - id).joinToString(","))
        listOf(nameKey(id), actionKey(id), motionsKey(id)).forEach(::remove)
    }

    private fun editCustom(id: String, change: SharedPreferences.Editor.() -> Unit) {
        if (id in customIds()) prefs.edit(action = change) else Log.w("GestureSettings", "$id was already deleted")
    }

    private fun customIds(): List<String> = prefs.getString(KEY_CUSTOM_IDS, "").orEmpty().split(',').filter { it.isNotEmpty() }

    private fun nameKey(id: String) = "$id.name"
    private fun actionKey(id: String) = "$id.action"
    private fun motionsKey(id: String) = "$id.motions"

    private fun key(gesture: Gesture) = "action_${gesture.name}"

    companion object {
        const val KEY_CUSTOM_IDS = "custom_ids"
        const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_CAR_VIN = "car_vin"
        private const val KEY_CAR_ADDRESS = "car_address"
        private const val KEY_CUSTOM_COUNT = "custom_count"

        fun defaultAction(gesture: Gesture): WatchAction = when (gesture) {
            Gesture.FLICK -> WatchAction.BEEP
            Gesture.SHAKE -> WatchAction.FLASH
            Gesture.TWIST -> WatchAction.VIBRATE
        }
    }
}
