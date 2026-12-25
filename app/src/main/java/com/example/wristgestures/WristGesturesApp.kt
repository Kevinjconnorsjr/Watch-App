package com.example.wristgestures

import android.app.Application
import com.example.wristgestures.link.StatePublisher
import kotlinx.coroutines.MainScope

/** Keeps the phone up to date for as long as the watch app's process is alive. */
class WristGesturesApp : Application() {
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        StatePublisher(this).start(scope)
    }
}
