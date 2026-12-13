package com.chomu.player

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    data class Video(val uri: Uri, val name: String, val folder: String, val duration: Long, val size: Long)
    private val executor = Executors.newSingleThreadExecutor()
    private var videos = listOf<Video>()
    private var folder: String? = null
    private var all = false
    private var filter = ""
    private var newest = true
    private lateinit var list: LinearLayout
    private lateinit var heading: TextView
    private lateinit var status: TextView
    private var queryGeneration = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column().apply { setBackgroundColor(ink) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(12), dp(12), dp(8)) }
        val brand = column().apply {
            addView(text("CHOMU", 25, accent, true)); addView(text("Your offline cinema", 12, muted))
        }
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Button(this).apply { text = "Open file"; setOnClickListener { pickFile() } })
        root.addView(top)
        val search = EditText(this).apply {
            hint = "Search local videos"; setSingleLine(true); setTextColor(android.graphics.Color.WHITE); setHintTextColor(muted)
            background = round(panel); setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(16), dp(8), dp(16), dp(8)) })
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { filter = s.toString(); render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        val tabs = LinearLayout(this).apply { setPadding(dp(12), 0, dp(12), 0) }
        fun tab(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { action() } }
        tabs.addView(tab("Folders") { all = false; folder = null; render() }, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(tab("Videos") { all = true; folder = null; render() }, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(tab("Sort") { newest = !newest; render() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(tabs)
        heading = text("Folders", 20, bold = true).apply { setPadding(dp(18), dp(10), dp(18), dp(2)) }
        status = text("", 13, muted).apply { setPadding(dp(18), 0, dp(18), dp(12)) }
        root.addView(heading); root.addView(status)
        list = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root); safeInsets(root)
        handleViewIntent(intent)
        if (!hasPermission() && intent.action != Intent.ACTION_VIEW) requestAccess() else loadVideos()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleViewIntent(intent) }
    private fun handleViewIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) intent.data?.takeIf { it.scheme == "content" }?.let { play(it, nameOf(it), emptyList()) }
    }
    private fun hasPermission(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 -> checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 -> checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else -> checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    private fun requestAccess() {
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(permissions, 11)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); if (requestCode == 11) loadVideos()
    }
    override fun onResume() { super.onResume(); if (::list.isInitialized) loadVideos() }
    private fun loadVideos() {
        val generation = ++queryGeneration
        if (!hasPermission()) { videos = emptyList(); render(); return }
        status.text = "Scanning your local videos..."
        executor.execute {
            val found = mutableListOf<Video>()
            val base = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE)
            try {
                contentResolver.query(base, columns, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
                    while (c.moveToNext()) found.add(Video(ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "Video", c.getString(2) ?: "Other", c.getLong(3), c.getLong(4)))
                }
            } catch (_: Exception) { }
            runOnUiThread { if (!isFinishing && !isDestroyed && generation == queryGeneration) { videos = found; render() } }
        }
    }
    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val selected = videos.filter { (folder == null || it.folder == folder) && (filter.isBlank() || it.name.contains(filter, true) || it.folder.contains(filter, true)) }
        val ordered = if (newest) selected else selected.sortedBy { it.name.lowercase() }
        heading.text = folder?.let { "‹  $it" } ?: if (all || filter.isNotBlank()) "Videos" else "Folders"
        heading.setOnClickListener { folder = null; render() }
        status.text = "${ordered.size} video${if (ordered.size == 1) "" else "s"}  •  Offline"
        if (!hasPermission()) {
            list.addView(text("Allow video access to browse your library, or use Open file without granting library access.", 15, muted))
            list.addView(Button(this).apply { text = "Allow video access"; setOnClickListener { requestAccess() } })
            return
        }
        if (ordered.isEmpty()) { list.addView(text("No matching videos. Open a file or change video access.", 15, muted)); list.addView(Button(this).apply { text = "Change access"; setOnClickListener { requestAccess() } }); return }
        if (!all && folder == null && filter.isBlank()) {
            ordered.groupBy { it.folder }.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (name, items) ->
                row("▣", name, "${items.size} videos") { folder = name; render() }
            }
        } else ordered.forEach { v -> row("▶", v.name, "${duration(v.duration)}  •  ${"%.1f".format(v.size / 1048576.0)} MB") { play(v.uri, v.name, ordered) } }
    }
    private fun row(icon: String, title: String, detail: String, click: () -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = round(panel); setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true; isFocusable = true; setOnClickListener { click() } }
        row.addView(text(icon, 24, accent, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(52), dp(48)))
        val labels = column().apply { addView(text(title, 16, bold = true).apply { maxLines = 2 }); addView(text(detail, 12, muted)) }
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(text("›", 24, muted))
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    private fun pickFile() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "video/*"; addCategory(Intent.CATEGORY_OPENABLE); putExtra(Intent.EXTRA_LOCAL_ONLY, true); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }, 12) }
        catch (_: Exception) { Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show() }
    }
    private fun nameOf(uri: Uri): String = try { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Video" } catch (_: Exception) { "Video" }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 12 && resultCode == RESULT_OK) data?.data?.takeIf { it.scheme == "content" }?.let { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            play(uri, nameOf(uri), emptyList())
        }
    }
    private fun play(uri: Uri, name: String, queue: List<Video>) {
        val index = queue.indexOfFirst { it.uri == uri }; val subset = if (index < 0) emptyList() else queue.subList((index - 100).coerceAtLeast(0), (index + 101).coerceAtMost(queue.size))
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            data = uri; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); putExtra("title", name)
            putStringArrayListExtra("queue", ArrayList(subset.map { it.uri.toString() })); putStringArrayListExtra("titles", ArrayList(subset.map { it.name }))
        })
    }
    @Deprecated("Legacy back navigation") override fun onBackPressed() { if (folder != null) { folder = null; render() } else super.onBackPressed() }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
