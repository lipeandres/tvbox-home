# tvbox-home

A small custom home screen for Android / Google TV boxes: two app grids (Streaming, Utilities) over Bing's photo of the day, with a Hidden-apps section (bottom left), a USB-debugging switch and a self-updater at the bottom right. Plain Java, no Gradle.

## Install on a new device
1. Turn on USB debugging once, then from a computer: `adb install tvbox-home.apk` (download it from the latest release).
2. Allow the USB-debug button: `adb shell pm grant local.tvbox.home android.permission.WRITE_SECURE_SETTINGS`
3. Optional, make it the default home: open **Custom Home** from the other launcher's app list, or long-press the gear. This uses the box's own adb on port 5555 (boxes without network adb: `adb shell cmd package set-home-activity local.tvbox.home/.Home` and disable the stock launcher from a computer).
4. The **Update** pill installs new releases from this repo; the first time it asks to allow installs from Home.

## Apps that reject USB debugging
DGO (and anything added to `NO_ADB_APPS`) gets debugging turned off when launched from the grid, and it comes back when you return Home.

## Build and release
`./build.sh [install]` needs the Android SDK build tools and a signing key at `~/.android/tvbox-release.jks` (password in `~/.android/tvbox-release.pass`):
`keytool -genkeypair -keystore ~/.android/tvbox-release.jks -alias tvbox -keyalg RSA -keysize 2048 -validity 36500`
`./release.sh "notes"` publishes a new version through `gh`.

## Account photo
On boxes with `su` (userdebug builds) the account button shows your Google profile photo, refreshed daily or with a long-press. It is read through the box's own adb; other boxes keep the generic icon.
