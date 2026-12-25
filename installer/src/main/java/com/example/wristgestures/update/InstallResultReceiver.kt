package com.example.wristgestures.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat

/** Hears from Android how an install went, or that the user has to confirm it first. */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android ignores this while the app is in the background, so the message says what to do.
            AppUpdater.message.value = "Confirm the update on this device. If nothing shows, open the app there and update again."
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            context.startActivity(checkNotNull(confirm) { "Android sent no confirmation screen" }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i("InstallResultReceiver", "Install finished with status $status: $reason")
        AppUpdater.message.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> "Updated"
            PackageInstaller.STATUS_FAILURE_ABORTED -> "The update was cancelled"
            else -> "Android refused the update: $reason"
        }
    }
}
