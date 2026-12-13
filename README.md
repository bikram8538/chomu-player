# Chomu Player

**Play offline. Update from GitHub.** Independent black-and-white glass-style Android video player.

## Download
- [Latest GitHub release](https://github.com/bikram8538/chomu-player/releases/latest)
- [Build status](https://github.com/bikram8538/chomu-player/actions)

## In-app updates (GitHub APK)
On app launch, Chomu checks the official public GitHub Releases API over HTTPS, no more than once every 15 minutes after a successful check. When a newer version is published, the app offers **Download & install** or **Later**. Settings > General provides **Check for updates now** and a switch to disable launch checks.

After approval, Chomu downloads the official GitHub APK into its private cache, enforces the release's size, verifies its SHA-256 against GitHub release metadata, and checks the APK package name, version code and signing certificate against the installed app. Only then does it open Android's package installer. Android still requires you to confirm installation and may request its **Install unknown apps** permission. Chomu cannot silently update itself.

**IMPORTANT — permanent signing required:** The GitHub workflow uses a temporary debug key if signing secrets are missing. Such previews may be signed with different certificates and **cannot update one another without uninstalling**. To preserve app data and have the in-app updater work, configure these four GitHub Actions secrets with one private signing keystore and reuse it forever:

- `CHOMU_KEYSTORE_BASE64`
- `CHOMU_KEYSTORE_PASSWORD`
- `CHOMU_KEY_ALIAS`
- `CHOMU_KEY_PASSWORD`

Never commit the keystore or passwords. Keep an offline backup of the keystore. An existing debug-signed install may require **one manual reinstall** when moving to the stable signing key; back up app data/settings first. Future releases using the same key can update in place.

An APK already installed without an updater cannot discover an update. Install this updater-enabled version once from GitHub. In-app update applies only to later releases.

## Offline behavior and privacy
Media playback, browsing, transcoding and local playlists work without internet. Chomu uses the `INTERNET` permission **only for optional GitHub release metadata and downloading an approved update**; no account, cloud library, ad/analytics SDK, streaming service or media upload is included. Turning off automatic checks stops launch-time GitHub requests. Manual update checks remain available. This is the GitHub-distributed APK; Google Play distribution would need Play's own update path and a separate permission review.

## Project features
MediaStore and user-granted folder browsing, hidden-file scans, list/grid sorting, favorites, playlists, audio/subtitle selection, playback speed, A–B loop, bookmarks, sleep timer, picture-in-picture, cover/trim tools and monochrome glass surfaces. Features are a development preview and do not equal complete MX Player feature parity. Advanced decoding, background audio and additional user-reference settings are still being developed.

## Build
Kotlin, AndroidX Media3, API 26+, Gradle 8.13, JDK 17, Android SDK 36. GitHub Actions compiles and publishes signed release APK/AAB when the four signing secrets are configured; otherwise a development APK is produced. Check the build result before installing.

See [privacy](PRIVACY.md) and [GitHub Actions](https://github.com/bikram8538/chomu-player/actions).


## Compact library and hidden folders

The home page uses a single horizontally scrollable row of icon-labelled shortcuts, an expandable search icon and denser glass-style list rows. Search, browsing, playlists and playback continue to work without network access.

To include dot-prefixed folders and `.nomedia` videos automatically on Android 11+, enable **Settings → List → Show hidden folders**, then approve **All files access** in Android settings once. Chomu recursively scans accessible shared internal/removable storage; it does not ask you to select every folder. The scan is bounded for performance. Android still prevents access to certain protected paths, including other apps' private data and `Android/data` or `Android/obb`. Existing Android folder-picker access remains as a fallback.

**Distribution:** `MANAGE_EXTERNAL_STORAGE` is a highly restricted permission under Google Play policies. This GitHub-distributed APK implements it for user-approved broad media scanning. Before publishing through Google Play, evaluate whether this use qualifies, remove/restrict the permission if not approved, and retain MediaStore/Storage Access Framework alternatives. Do not assume it is Play Store compliant merely because it compiles.

