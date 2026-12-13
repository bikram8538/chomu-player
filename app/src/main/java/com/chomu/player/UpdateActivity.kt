package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Downloads a release APK and hands it to Android's confirmed package installer. */
class UpdateActivity : Activity() {
    companion object {
        const val EXTRA_TAG = "tag"
        const val EXTRA_SHA256 = "sha256"
        const val EXTRA_SIZE = "size"
        const val EXTRA_VERSION = "version"
        private const val LIMIT = 200L * 1024L * 1024L
        private val TAG_REGEX = Regex("^build-[0-9]{1,9}-[0-9]{1,4}$")
        private val SHA_REGEX = Regex("^[a-fA-F0-9]{64}$")
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val cancelled = AtomicBoolean(false)
    private var downloaded: File? = null
    private var installing = false
    private lateinit var info: TextView
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = column().apply { background = backdrop(); setPadding(dp(20), dp(20), dp(20), dp(20)) }
        val heading = text("Chomu Player update", 24, Color.WHITE, true)
        root.addView(heading)
        info = text("Preparing verified update…", 15, muted).apply { setPadding(0, dp(16), 0, dp(16)) }
        root.addView(info)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(12)))
        root.addView(glassButton("Cancel") { finish() }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(18) })
        setContentView(root)
        safeInsets(root)
        val tag = intent.getStringExtra(EXTRA_TAG)
        val digest = intent.getStringExtra(EXTRA_SHA256)
        val size = intent.getLongExtra(EXTRA_SIZE, 0L)
        val version = intent.getLongExtra(EXTRA_VERSION, 0L)
        if (tag == null || digest == null ||
            !TAG_REGEX.matches(tag) || !SHA_REGEX.matches(digest) ||
            size !in 1..LIMIT || version <= BuildConfig.VERSION_CODE) {
            fail("Update metadata is invalid or already installed.")
            return
        }
        download(tag, digest.lowercase(Locale.ROOT), size, version)
    }

    private fun download(tag: String, expectedSha: String, expectedSize: Long, targetVersion: Long) {
        val link = "https://github.com/bikram8538/chomu-player/releases/download/" +
            tag + "/Chomu-Player.apk"
        val filename = "chomu-update-$tag.apk"
        val output = File(cacheDir, filename)
        downloaded = output
        worker.execute {
            var connection: HttpURLConnection? = null
            try {
                // Do not trust arbitrary URLs passed through an Intent.
                connection = (URL(link).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Chomu-Player-Android")
                }
                require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "Download returned HTTP " + connection.responseCode
                }
                require(connection.url.protocol == "https") { "Insecure download redirect" }
                val reportedSize = connection.contentLengthLong
                require(reportedSize <= 0L || reportedSize == expectedSize) {
                    "Download size differs from GitHub release metadata"
                }
                val hash = MessageDigest.getInstance("SHA-256")
                var received = 0L
                connection.inputStream.use { input ->
                    output.outputStream().use { stream ->
                        val buffer = ByteArray(64 * 1024)
                        var lastPercent = -1
                        while (true) {
                            if (cancelled.get()) throw InterruptedException("Download cancelled")
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count.toLong()
                            require(received <= expectedSize && received <= LIMIT) {
                                "Download exceeded expected size"
                            }
                            stream.write(buffer, 0, count)
                            hash.update(buffer, 0, count)
                            val percent = (100L * received / expectedSize).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                main.post {
                                    if (!cancelled.get()) {
                                        progress.isIndeterminate = false
                                        progress.progress = percent
                                        info.text = "Downloading… $percent%"
                                    }
                                }
                            }
                        }
                    }
                }
                require(received == expectedSize) { "Download was incomplete" }
                val actual = hash.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                require(actual == expectedSha) { "SHA-256 verification failed" }
                require(verifyPackage(output, targetVersion)) {
                    "APK identity or signing certificate does not match this installed app"
                }
                main.post {
                    if (!cancelled.get()) {
                        installing = true
                        info.text = "Verified APK — approve installation in Android."
                        install(output)
                    }
                }
            } catch (e: Exception) {
                output.delete()
                if (!cancelled.get()) main.post { fail(e.message ?: "Update download failed") }
            } finally {
                connection?.disconnect()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(apk: File, expectedVersion: Long): Boolean {
        val flag = if (Build.VERSION.SDK_INT >= 28)
            PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(flag.toLong()))
        } else packageManager.getPackageArchiveInfo(apk.absolutePath, flag)
        val archiveVersion = if (Build.VERSION.SDK_INT >= 28) archive?.longVersionCode
            else archive?.versionCode?.toLong()
        if (archive?.packageName != packageName || archiveVersion != expectedVersion) return false
        val installed = if (Build.VERSION.SDK_INT >= 33)
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flag.toLong()))
        else packageManager.getPackageInfo(packageName, flag)
        val candidateSignatures = if (Build.VERSION.SDK_INT >= 28)
            archive.signingInfo?.apkContentsSigners else archive.signatures
        val installedSignatures = if (Build.VERSION.SDK_INT >= 28)
            installed.signingInfo?.apkContentsSigners else installed.signatures
        val a = candidateSignatures?.map { it.toCharsString() }?.toSet() ?: emptySet()
        val b = installedSignatures?.map { it.toCharsString() }?.toSet() ?: emptySet()
        return a.isNotEmpty() && a == b
    }

    private fun install(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Allow Chomu to install updates")
                .setMessage("Android requires you to allow installing from Chomu Player once. This permission is only used after you choose to install an update.")
                .setPositiveButton("Open Android settings") { _, _ ->
                    startActivityForResult(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + packageName)), 91)
                }
                .setNegativeButton("Cancel") { _, _ -> finish() }.show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, packageName + ".updates", file)
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            info.text = "Complete installation in Android. You can cancel there."
        } catch (e: Exception) {
            fail("Cannot open Android installer: " + (e.message ?: "Unknown error"))
        }
    }

    @Deprecated("Legacy Android install-permission result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 91) {
            val file = downloaded
            if (file != null && file.isFile && packageManager.canRequestPackageInstalls()) install(file)
            else fail("Installation permission was not granted. You can retry later.")
        }
    }

    private fun fail(reason: String) {
        if (isFinishing || isDestroyed) return
        info.text = reason
        progress.isIndeterminate = false
        progress.progress = 0
        AlertDialog.Builder(this).setTitle("Update could not be installed")
            .setMessage(reason + "\n\nIf your current APK was signed with a temporary debug key, install a build signed with a permanent key once. Future updates must use that same key. Do not uninstall without backing up local data.")
            .setPositiveButton("OK", null).show()
    }

    override fun onDestroy() {
        cancelled.set(true)
        worker.shutdownNow()
        if (!installing) downloaded?.delete()
        super.onDestroy()
    }
}
