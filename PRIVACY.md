# Chomu Player — draft privacy notice (GitHub distribution)

Chomu Player plays videos stored on your device. Video-library access is used to display local videos; Android's document and folder pickers provide user-selected access to other local files. Playback positions, app settings, playlists and scan folder choices stay in app-local storage. Chomu does not upload local files, subtitles, playback history or scan results.

**Network access:** the GitHub-distributed version has Android's INTERNET permission to check `https://api.github.com/repos/bikram8538/chomu-player/releases/latest` for new app versions. By default, a check may run on app launch (subject to a 15-minute success interval). If a newer release exists, the user may approve downloading its APK from `github.com/bikram8538/chomu-player/releases/`. The app verifies checksum and APK identity before asking Android to install it. Settings > General can disable launch-time checks; manual checks remain available. GitHub and network providers may process ordinary connection metadata such as IP address according to their policies.

Media playback and browsing do not require network access. There are no ads, analytics SDKs, accounts or cloud-media features. Android's document providers and installer are separate apps and may have their own privacy practices.

This is a draft; review against the actual release, applicable policy, and platform requirements before distributing through app stores.

## Optional broad storage access

If the user enables **Show hidden folders** and explicitly grants Android **All files access**, Chomu reads filenames, paths and media information from accessible shared storage to populate its local video library, including dot-prefixed folders and `.nomedia` folders. No content is uploaded. This permission is optional; users can revoke it in Android settings. System-protected and other applications' private locations remain inaccessible.
