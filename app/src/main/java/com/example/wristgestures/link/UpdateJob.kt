package com.example.wristgestures.link

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.example.wristgestures.update.App
import com.example.wristgestures.update.AppUpdater
import kotlin.concurrent.thread

/** Updates the watch app. As a job, it keeps going while the app is closed and the download is slow. */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "update") {
            AppUpdater(this, App.WATCH).update()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        Log.w("UpdateJob", "Android stopped the update, reason ${params.stopReason}")
        AppUpdater.message.value = "The update took too long. Connect the watch to Wi-Fi and try again."
        return false
    }

    companion object {
        private const val JOB_ID = 1

        /** Starts the update as soon as the watch has internet. */
        fun start(context: Context) {
            AppUpdater.message.value = "Waiting for an internet connection"
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setExpedited(true)
                .build()
            val result = context.getSystemService(JobScheduler::class.java).schedule(job)
            if (result != JobScheduler.RESULT_SUCCESS) AppUpdater.message.value = "Android didn't start the update. Try again."
        }
    }
}
