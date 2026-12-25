package com.example.wristgestures

import android.app.Application
import com.example.wristgestures.car.CarController
import com.example.wristgestures.link.StatePublisher
import kotlinx.coroutines.MainScope

/** Keeps the phone up to date and the car controls ready for as long as the watch app's process is alive. */
class WristGesturesApp : Application() {
    private val scope = MainScope()
    val car by lazy { CarController(this, scope) }

    override fun onCreate() {
        super.onCreate()
        StatePublisher(this).start(scope)
    }
}
