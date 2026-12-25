package com.example.wristgestures.car

import android.content.Context
import android.os.PowerManager
import android.util.Log
import com.example.wristgestures.action.WatchAction
import com.example.wristgestures.action.vibrate
import com.example.wristgestures.service.GestureEvents
import com.example.wristgestures.settings.GestureSettings
import java.security.GeneralSecurityException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/** Connects the watch to the car and runs the car actions, one at a time. */
class CarController(private val context: Context, private val scope: CoroutineScope) {

    private val settings = GestureSettings(context)
    private val busy = Mutex()

    fun run(action: WatchAction) = work("${action.label}: asking the car") {
        val vin = settings.carVin ?: throw CarException("Add your car's VIN in the phone app first.")
        val address = settings.carAddress ?: throw CarNotPairedException()
        CarBluetooth.connect(context, address).use { client(it, vin).run(action.carCommands, GAP_MS) }
        "${action.label}: done"
    }

    /** Gives the car this watch's key. The user approves it with a key card. */
    fun pair() = work("Looking for your car") {
        val vin = settings.carVin ?: throw CarException("Add your car's VIN in the phone app first.")
        GestureEvents.carPairing.value = true
        try {
            val address = CarBluetooth.find(context, vin)
            CarBluetooth.connect(context, address).use { connection ->
                val client = client(connection, vin)
                if (!client.isPaired()) {
                    client.requestPairing()
                    GestureEvents.carMessage.value = "Tap your key card on the car's card reader, then confirm on the car's screen."
                    context.vibrate(0, 200)
                    awaitApproval(client)
                }
            }
            settings.carAddress = address
        } finally {
            GestureEvents.carPairing.value = false
        }
        "Your car is connected"
    }

    private fun awaitApproval(client: CarClient) {
        repeat(APPROVAL_CHECKS) {
            Thread.sleep(APPROVAL_CHECK_MS)
            try {
                if (client.isPaired()) return
            } catch (e: CarException) {
                Log.i(TAG, "The car didn't say yet whether the key card was tapped", e)
            }
        }
        throw CarException("The car didn't get a key card in time. Tap Connect to car to try again.")
    }

    private fun client(connection: CarTransport, vin: String) =
        CarClient(connection, vin, watchCarKey(), log = { Log.w(TAG, it) })

    /** Runs [task] in the background, then shows its result and vibrates: 2 short for done, 1 long for failed. */
    private fun work(startMessage: String, task: () -> String) {
        if (!busy.tryLock()) {
            Log.i(TAG, "Ignored a request because the car is still busy with the last one")
            context.vibrate(*FAILED)
            return
        }
        scope.launch(Dispatchers.IO) {
            // Keeps the processor awake if the screen turns off halfway.
            val wakeLock = context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WristGestures:car")
            wakeLock.acquire(MAX_WORK_MS)
            GestureEvents.carMessage.value = startMessage
            try {
                GestureEvents.carMessage.value = task()
                context.vibrate(*DONE)
            } catch (e: CarException) {
                fail(e.message, e)
            } catch (e: SecurityException) {
                fail("Allow Nearby devices and Location: tap Connect to car on the watch.", e)
            } catch (e: GeneralSecurityException) {
                fail("The watch couldn't use its car key.", e)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                busy.unlock()
            }
        }
    }

    private fun fail(message: String, cause: Exception) {
        Log.w(TAG, message, cause)
        GestureEvents.carMessage.value = message
        context.vibrate(*FAILED)
    }

    private companion object {
        const val TAG = "CarController"
        const val GAP_MS = 1000L
        const val APPROVAL_CHECKS = 12
        const val APPROVAL_CHECK_MS = 5000L
        const val MAX_WORK_MS = 120_000L
        val DONE = longArrayOf(0, 80, 100, 80)
        val FAILED = longArrayOf(0, 700)
    }
}
