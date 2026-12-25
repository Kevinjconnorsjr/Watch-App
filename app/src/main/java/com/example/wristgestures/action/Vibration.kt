package com.example.wristgestures.action

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager

/** Vibrates with [pattern]: a pause, a buzz, a pause, a buzz and so on, in milliseconds. */
fun Context.vibrate(vararg pattern: Long) {
    getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
}
