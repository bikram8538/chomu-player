package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Checks only public GitHub Releases; never sends local media or playback data. */
internal object GithubUpdater {
    private const val API = "https://api.github.com/repos/bikram8538/chomu-player/releases/latest"
    // Freshness interval for resumed app; manual checks ignore this guard.
    private const val MIN_INTERVAL_MS = 2L * 60L * 1000L
    private const val MAX_JSON_BYTES = 256 * 1024
    private const val MAX_APK_BYTES = 200L * 1024L * 1024L
    private val serial = Executors.newSingleThreadExecutor()
    private val checking = AtomicBoolean(false)
    private val tagPattern = Regex("^build-([0-9]{1,9})-([0-9]{1,4})$")
    private val shaPattern = Regex("^[a-fA-F0-9]{64}$")

    data class Release(
        val tag: String, val versionCode: Long, val versionName: String,
        val sha256: String, val size: Long, val notes: String
    ) {
        fun apkUrl(): String = "https://github.com/bikram8538/chomu-player/releases/download/" +
            tag + "/Chomu-Player.apk"
    }

    fun check(activity: Activity, manual: Boolean = false) {
        if (!BuildConfig.GITHUB_UPDATES) {
            if (manual) Toast.makeText(activity,
                "GitHub updates are available only in the GitHub APK.", Toast.LENGTH_LONG).show()
            return
        }
        val prefs = activity.options()
        if (!manual && !prefs.getBoolean("checkUpdatesOnOpen", true)) return
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong("lastSuccessfulUpdateCheck", 0L) in 0 until MIN_INTERVAL_MS) return
        if (!checking.compareAndSet(false, true)) {
            if (manual) Toast.makeText(activity,"An update check is already running",Toast.LENGTH_SHORT).show()
            return
        }
        if (manual) Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        serial.execute {
            val result = runCatching { latest() }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { release ->
                    prefs.edit().putLong("lastSuccessfulUpdateCheck", System.currentTimeMillis()).apply()
                    if (release.versionCode > BuildConfig.VERSION_CODE) {
                        showUpdateAvailable(activity, release)
                    } else if (manual) {
                        AlertDialog.Builder(activity)
                            .setTitle("You're up to date")
                            .setMessage("Chomu Player " + BuildConfig.VERSION_NAME +
                                " is the latest published GitHub version.")
                            .setPositiveButton("OK", null).show()
                    }
                }.onFailure { failure ->
                    if (manual) AlertDialog.Builder(activity)
                        .setTitle("Couldn't check for updates")
                        .setMessage("Connect to the internet and try again.\n\n" +
                            (failure.message ?: "GitHub did not respond."))
                        .setPositiveButton("OK", null).show()
                }
            }
            checking.set(false)
        }
    }

    private fun latest(): Release {
        val connection = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 9000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Chomu-Player-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK)
                error("GitHub returned HTTP " + connection.responseCode)
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > MAX_JSON_BYTES) error("Release metadata is too large")
                }
                output.toByteArray()
            }
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val tag = json.optString("tag_name")
            val match = tagPattern.matchEntire(tag)
                ?: error("Unexpected release version: " + tag)
            val versionCode = match.groupValues[1].toLong()
            val assets = json.optJSONArray("assets") ?: error("Release has no downloads")
            var digest: String? = null
            var size = 0L
            var downloadLink = ""
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                if (item.optString("name") == "Chomu-Player.apk" &&
                    item.optString("state") == "uploaded") {
                    digest = item.optString("digest").removePrefix("sha256:")
                    size = item.optLong("size", 0L)
                    downloadLink = item.optString("browser_download_url")
                    break
                }
            }
            val expected = "https://github.com/bikram8538/chomu-player/releases/download/" +
                tag + "/Chomu-Player.apk"
            require(downloadLink == expected) { "APK URL does not match the official repository" }
            require(size in 1..MAX_APK_BYTES) { "APK size is outside supported bounds" }
            require(digest != null && shaPattern.matches(digest)) {
                "Release APK has no valid SHA-256 digest"
            }
            return Release(tag, versionCode, json.optString("name", "Chomu Player"),
                digest.lowercase(Locale.ROOT), size, json.optString("body").take(500))
        } finally {
            connection.disconnect()
        }
    }

    private fun showUpdateAvailable(activity: Activity, release: Release) {
        val detail = buildString {
            append("Current: " + BuildConfig.VERSION_NAME + "\n")
            append("Available: " + release.versionName + "\n")
            append("Size: " + (release.size / (1024 * 1024)) + " MB\n\n")
            append("Download the verified APK inside Chomu, then confirm installation in Android.")
            if (release.notes.isNotBlank()) append("\n\nWhat's new:\n" + release.notes)
        }
        AlertDialog.Builder(activity)
            .setTitle("Chomu update available")
            .setMessage(detail)
            .setPositiveButton("Download & install") { _, _ ->
                activity.startActivity(Intent(activity, UpdateActivity::class.java).apply {
                    putExtra(UpdateActivity.EXTRA_TAG, release.tag)
                    putExtra(UpdateActivity.EXTRA_SHA256, release.sha256)
                    putExtra(UpdateActivity.EXTRA_SIZE, release.size)
                    putExtra(UpdateActivity.EXTRA_VERSION, release.versionCode)
                })
            }
            .setNegativeButton("Later", null)
            .show()
    }
}
