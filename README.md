# Chomu Player

**Just play. Stay offline.**

Independent Android video player, built with Kotlin and AndroidX Media3. Package `com.chomu.player`; Android 8+.

This public repository contains original Chomu code, not MX Player's APK, assets, or proprietary libraries.

## Development preview

Local folder browser, search and sorting, playback gestures, audio tracks, subtitles, speed, resume position, screen lock and picture-in-picture. No ad SDKs, account system, analytics or internet permission. Codec support depends on the device; FFmpeg software decoding and full feature parity are not included.

## Downloads

After a successful build, download `Chomu-Player.apk` from [Releases](https://github.com/bikram8538/chomu-player/releases). Check [Actions](https://github.com/bikram8538/chomu-player/actions) for build status.

The initial development APK uses CI debug signing. A fresh runner may sign with a different key, requiring uninstall/reinstall. Before relying on seamless updates, configure a persistent signing key using repository secrets. Never commit keys or passwords. The release workflow accepts `CHOMU_KEYSTORE_BASE64`, `CHOMU_KEYSTORE_PASSWORD`, `CHOMU_KEY_ALIAS`, and `CHOMU_KEY_PASSWORD`.

This is a development preview; Android device testing and release readiness are pending.
