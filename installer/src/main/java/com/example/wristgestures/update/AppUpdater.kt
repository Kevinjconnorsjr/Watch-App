package com.example.wristgestures.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow

/** Updates the app it runs in to the newest published build. Calls block, so use it off the main thread. */
class AppUpdater(private val context: Context, private val app: App) {

    /** This installed app's build number. */
    val currentBuild: Int = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()

    /**
     * Installs the newest build if this one is older, and reports how it goes in [message]. Android
     * closes the app when the update succeeds, and refuses an update that isn't signed with the same key.
     */
    fun update() {
        if (!busy.compareAndSet(false, true)) {
            Log.i(TAG, "Ignored a second request, because an update is already running")
            return
        }
        message.value = "Looking for an update"
        try {
            val release = latest()
            if (release.build <= currentBuild) {
                message.value = "Up to date (build $currentBuild)"
                return
            }
            message.value = "Downloading build ${release.build}"
            install(release)
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't update", e)
            message.value = "The update didn't work: ${e.message}. Check the internet connection and try again."
        } finally {
            busy.set(false)
        }
    }

    private fun latest(): Release {
        val text = open(Release.URL).use { it.readBytes().decodeToString() }
        return try {
            Release.decode(text, app)
        } catch (e: IllegalArgumentException) {
            throw IOException("the published build is incomplete", e)
        }
    }

    private fun install(release: Release) {
        val installer = context.packageManager.packageInstaller
        // A download that was interrupted earlier leaves its half-filled session behind.
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            val digest = MessageDigest.getInstance("SHA-256")
            session.openWrite("app.apk", 0, -1).use { out ->
                DigestInputStream(open(app.downloadUrl), digest).use { it.copyTo(out) }
                session.fsync(out)
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
                session.abandon()
                throw IOException("the download was damaged")
            }
            message.value = "Installing build ${release.build}"
            val result = Intent(context, InstallResultReceiver::class.java)
            // Android adds the result to this intent, so it has to be changeable.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            session.commit(PendingIntent.getBroadcast(context, id, result, flags).intentSender)
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        useCaches = false
        if (responseCode != HttpURLConnection.HTTP_OK) throw IOException("the server answered $responseCode")
        inputStream
    }

    companion object {
        private const val TAG = "AppUpdater"
        private const val TIMEOUT_MS = 30_000
        private val busy = AtomicBoolean()

        /** What the current or last update is doing, for the user. */
        val message = MutableStateFlow<String?>(null)
    }
}
