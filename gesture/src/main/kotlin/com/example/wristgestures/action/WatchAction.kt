package com.example.wristgestures.action

import com.example.wristgestures.car.CarCommand

/** Things the watch can do when a gesture fires. Add a new entry here (and handle it in ActionRunner) to add an action. */
enum class WatchAction(
    val label: String,
    /** What to ask the car for, in order. Empty for things the watch does itself. */
    val carCommands: List<CarCommand> = emptyList(),
) {
    NONE("Do nothing"),
    BEEP("Beep"),
    CHIME("Chime"),
    FLASH("Flash screen"),
    VIBRATE("Vibrate"),
    FART("Fart noise"),
    LOCK_CAR("Lock car", listOf(CarCommand.LOCK)),
    CAR_LIGHTS("Flash car lights", listOf(CarCommand.FLASH_LIGHTS)),
    CAR_LIGHT_SHOW("Mini car light show", List(6) { CarCommand.FLASH_LIGHTS }),
    CAR_HORN("Honk car horn", listOf(CarCommand.HONK));

    fun next(): WatchAction = entries[(ordinal + 1) % entries.size]
}
