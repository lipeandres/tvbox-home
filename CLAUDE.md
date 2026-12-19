# tvbox-home

Custom Android TV home screen for the Onn knock-off box (R69-1, RK3528, Android 16, 32-bit). Plain Java, no Gradle or AndroidX: `./build.sh [install]` uses the Android build tools in `~/Library/Android/sdk/build-tools/35.0.0` and signs with the debug keystore.

- Two app grids (Streaming / Utilities) over a Bing photo-of-the-day background that crossfades every 5 min (`Wallpapers.java` fetches the last 8 images daily into the app's files dir).
- Long-press OK on a card: move group, reorder, hide, app info. Layout lives in SharedPreferences (`home`); defaults and the hidden vendor apps are the arrays at the top of `Home.java`.
- Test hook: `am start -n local.tvbox.home/.Home --el rotate_ms 15000` shortens the rotation.
- It is the box's Home: `cmd package set-home-activity local.tvbox.home/.Home` plus `pm disable-user --user 0 com.google.android.tvlauncher` (undo with `pm enable`).
- Find the box (its DHCP IP changes every reboot): `~/.local/bin/tvbox-connect`. Free space on `/data` is only ~3.7 GB; the vendor bug collector (`persist.abc_switch`) must stay 0 or it fills the disk with logs.
- DGO refuses to run while USB debugging is on, so adb work needs it switched on in TV Settings first.
