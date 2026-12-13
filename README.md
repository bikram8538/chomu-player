# Chomu Player

**Just play. Stay offline.** Independent Android video-player development preview, built with Kotlin and AndroidX Media3. Package: `com.chomu.player`. Android 8+ (API 26), compile/target API 36. This repository contains original Chomu source, not MX Player's APK or proprietary assets.

## Preview features
- Local MediaStore video and folder browser, search, sorting and Android file picker.
- Fullscreen playback, seek, speed, repeat, previous/next, and saved playback positions.
- Left-side brightness, right-side volume, horizontal seek gestures, tap controls, pinch fit/zoom, and fit/zoom/stretch.
- Audio and subtitle track selection; external SRT, VTT, ASS and SSA subtitles.
- Picture-in-picture, orientation toggle, and screen-control lock.
- Original dark interface, no ads, no account, no analytics, no Internet permission.

Codec support depends on the device. No bundled FFmpeg software video decoder, MX-specific HW+ mode, background audio service, private vault, subtitle timing adjustment, light theme, or thumbnail cache yet. MediaStore groups by display folder name. This is an untested development preview, not a production release. Android 16 may ignore orientation on large screens. Android document providers are separate apps; the file picker requests local-only documents.

## Downloads and CI
[Releases](https://github.com/bikram8538/chomu-player/releases) · [Actions](https://github.com/bikram8538/chomu-player/actions)

The build workflow compiles and verifies the APK, checks for unwanted network permissions, and publishes the result on GitHub Releases. Use Actions > Build Chomu Player > Run workflow to manually build.

## Stable signing for future updates
By default, preview builds use CI debug signing. Fresh runners may use different signing keys, so updating can require uninstall/reinstall and local data loss. Configure a permanent key before installing a build you want to keep. Generate and securely back up your own key; never commit it or share passwords.

```sh
keytool -genkeypair -v -keystore chomu-release.jks -alias chomu -keyalg RSA -keysize 4096 -validity 10000
```

Base64-encode the keystore locally. On macOS: `base64 -i chomu-release.jks | tr -d '\n'`. On Linux: `base64 -w 0 chomu-release.jks`. Set repository Actions secrets:
- CHOMU_KEYSTORE_BASE64
- CHOMU_KEYSTORE_PASSWORD
- CHOMU_KEY_ALIAS
- CHOMU_KEY_PASSWORD

Run the workflow again to produce signed APK and AAB. Keep the same signing key for sideloaded updates. Google Play App Signing may use a different distribution key; plan migration before publication.

## Local build
Install JDK 17, Gradle 8.13, Android SDK platform 36 and build tools 35.0.0. Set ANDROID_HOME or local.properties, then run `gradle :app:assembleDebug`. The CI uses a pinned Gradle installation rather than committing a binary wrapper.

## Before publishing
Verify build, installation, library permissions, SD card, subtitles, tracks, playback controls, rotation, PiP, gestures, airplane mode, large libraries, unsupported codecs and update signing on real devices. Review third-party licenses, privacy disclosures, accessibility, branding, and current Play Store policies.
