# TapShield

An Android app that blocks accidental touches while another app (a game, a video, a map) keeps running.

- A floating lock button; tap it to cover the screen with a touch-blocking layer (drag it to move it).
- Unlock by double-tapping, triple-tapping, or holding for 1.5 seconds.
- Black, dimmed, or see-through lock screen, and an option to lower the brightness while locked.
- Pocket mode: uses the proximity sensor to lock automatically and turn the screen fully black.
- Unlocks automatically when a call comes in.
- Can show the button only in the apps you choose (needs usage access).
- A Quick Settings tile and a "Lock now" action in the notification.

Android does not let any app block the status bar or navigation gestures, so those still work while the screen is locked.

APKs are built by GitHub Actions on every push to `main`. Get the newest one from the latest release: `TapShield.apk`.
