# Wrist Gestures

A Wear OS app for the Samsung Galaxy Watch6 Classic (it works on any Wear OS 4+ watch).
It recognizes your own wrist motions and does something for each one: plays a sound,
flashes the screen, vibrates, or asks your Tesla to lock.

| Gesture | How to do it | Default action |
|---|---|---|
| Flick | Snap your hand up quickly | Beep |
| Shake | Shake your wrist back and forth | Flash screen |
| Twist | Turn your wrist over and back | Vibrate |

On the watch, tap a gesture to change its action. The watch plays each choice as you
pick it. The options are Do nothing, Beep, Chime (the watch's notification sound),
Flash screen, Vibrate, Fart noise and the car actions below. Car actions aren't played as
you pick them. Set **Sensitivity** to High if gestures are hard to trigger,
or Low if they fire by accident. The top button shows the last gesture it detected,
which helps when you're practicing.

## Install it on your watch

1. Install [Android Studio](https://developer.android.com/studio) and open this folder.
2. On the watch, turn on developer mode: **Settings → About watch → Software
   information**, then tap **Software version** 5 times.
3. In **Settings → Developer options**, turn on **ADB debugging** and **Wireless
   debugging**. The watch and computer must be on the same Wi-Fi network.
4. In Android Studio, open the device menu, choose **Pair Devices Using Wi-Fi**, and
   enter the pairing code shown on the watch under Wireless debugging → Pair new device.
5. Select the watch and press **Run**. The app shows up in the watch's app list as
   **Wrist Gestures**.

## Record your own gestures

1. Tap **Record a gesture** on the watch or in the phone app.
2. Hold your wrist still for a second, do your motion, then hold still until the watch vibrates.
3. Repeat it until 3 repetitions are accepted. A repetition that looks too different has to be done again.
4. Choose an action for the new gesture. It does nothing until you do.

Rename or delete a recorded gesture in the phone app. Use **Test gestures** to see what the watch
recognises without running any actions. Motions between 0.2 and 3 seconds long work, and clear,
unusual ones work best. While you have recorded gestures, the built-in ones respond slightly
later, because the watch waits for the motion to end to see which gesture it was.

## Control your Tesla

The watch talks to the car directly over Bluetooth. It needs no internet, Tesla sign-in or server.

1. In the phone app, enter your car's VIN and tap **Save VIN**.
2. Sit in the car with a key card. On the watch, tap **Connect to car** and allow Nearby devices and
   Location. Android only lets an app find the car when it has both, and Location must be turned on.
3. When the watch vibrates, tap the key card on the car's card reader and confirm on the car's screen.
4. Give a gesture one of these actions: Lock car, Flash car lights, Mini car light show, Honk car horn.

Two short vibrations mean the car confirmed. One long vibration means it didn't work, and both apps
show why.

- **Security:** the watch gets a driver key, which Android keeps in secure storage. This app has no
  unlock action, but the key itself could unlock and drive the car. If you lose the watch, delete its
  key on the car's screen under **Controls, Locks**.
- **Light show:** Tesla doesn't let apps start its real light shows, so this flashes the headlights 6 times.
- **Fart noise** plays on the watch. Tesla's command library can't play it through the car's speaker.

## Phone app

The phone app shows the watch's settings and changes them for you. It also starts and stops
listening, and shows the last gesture the watch detected.

- Install both apps from the same build. They only talk to each other when they are signed
  with the same key.
- Android can refuse to start listening while the watch app is closed. The phone tells you
  when that happens: open the app on the watch and tap **Start listening**.

## Update both apps from your phone

GitHub builds both apps after every push and puts them on the
[latest build](https://github.com/kevinjconnorsjr/watch-app/releases/tag/latest-build) page. In the
phone app, tap **Update both apps**. The watch downloads its own update, so it needs Wi-Fi or its
phone connection. You can also tap **Update app** on the watch.

- Android may ask you to allow installs from Wrist Gestures or to confirm the update, on either device.
- The apps close while they update. Afterwards, open the watch app and tap **Start listening**.
- The first watch install still needs a computer. The phone app can be installed from the page above.

Android only accepts updates signed with the same key. To keep that key, add a repository secret
named `SIGNING_PASSWORD` with at least 32 random characters. The build then stores the key on the
latest build page, encrypted with that password. Without the secret, GitHub deletes the key after 7
days without a build, and both apps would have to be uninstalled and installed again.

## Good to know

- **Battery:** while listening, the app keeps the motion sensors and processor on so
  gestures work with the screen off. This drains the battery noticeably faster, so tap
  **Stop listening** (or Stop in the notification) when you don't need it.
- **Sounds** use the watch's media volume. If you can't hear anything, raise the volume.
- **Screen flash** opens straight away while the app is on screen. In the background it
  uses a full-screen notification, so allow notifications when the app asks. Flashes
  are kept to 2 per second, below the rate that can trigger photosensitive seizures.
- Samsung's built-in gestures (Settings → Accessibility → Interaction and dexterity →
  Universal gestures, and the double-pinch gesture) are separate from this app, and only
  Samsung can add to those.

## How to add your own gesture or action

- **New action:** add an entry to `WatchAction` in
  `gesture/src/main/kotlin/com/example/wristgestures/action/WatchAction.kt`, then handle it in
  `ActionRunner.run()`.
- **New gesture:** add an entry to `Gesture` in `gesture/src/main/kotlin/.../Gesture.kt`,
  detect it in `GestureDetector`, and give it a default in `GestureSettings.defaultAction`.
- **Tuning:** thresholds live in `DetectorConfig`. The detector is plain Kotlin with
  tests that use simulated sensor data: `./gradlew :gesture:test`.

## Project layout

- `gesture/`: gesture recognition and the messages between phone and watch, plain Kotlin, unit tested
- `phone/`: the phone app
- `app/.../service/GestureService.kt`: background sensor listening
- `app/.../action/ActionRunner.kt`: sounds, vibration, screen flash
- `app/.../car/`: the watch's Bluetooth connection to the car and its key
- `gesture/.../car/`: Tesla's signed command protocol, plain Kotlin, unit tested
- `app/.../link/`: shares the watch's state with the phone and carries out its commands
- `installer/`: downloads and installs updates, used by both apps
- `.github/scripts/`: keeps the signing key and publishes each build
- `app/.../ui/`: watch screens (settings list and the flash screen)
- `site/`: small static website for the Tesla developer app (home page and sign-in return page)
