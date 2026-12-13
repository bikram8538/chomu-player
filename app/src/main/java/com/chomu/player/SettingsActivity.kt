package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*

class SettingsActivity : Activity() {
    private val prefs by lazy { options() }
    private val playback by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private lateinit var rows: LinearLayout
    private lateinit var header: TextView
    private var page = "Settings"
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column().apply { background = backdrop() }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)) }
        bar.addView(glassButton("‹") { goBack() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        header = text("Settings", 24, bold = true).apply { setPadding(dp(16), 0, 0, 0) }
        bar.addView(header, LinearLayout.LayoutParams(0, -2, 1f)); root.addView(bar)
        rows = column().apply { setPadding(dp(16), dp(8), dp(16), dp(20)) }
        root.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root); safeInsets(root); show(state?.getString("page") ?: "Settings")
    }
    private fun section(s: String) { rows.addView(text(s.uppercase(), 12, muted, true).apply { setPadding(dp(8), dp(20), dp(8), dp(8)); letterSpacing = .12f }) }
    private fun item(name: String, detail: String = "", action: () -> Unit) {
        val row = column().apply { background = glass(); setPadding(dp(16), dp(15), dp(16), dp(15)); isClickable = true; isFocusable = true; setOnClickListener { action() } }
        row.addView(text(name, 16, bold = true))
        if (detail.isNotBlank()) row.addView(text(detail, 13, muted).apply { setPadding(0, dp(5), 0, 0) })
        rows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    private fun flag(name: String, detail: String, key: String, default: Boolean = true) {
        val row = column().apply { background = glass(); setPadding(dp(14), dp(8), dp(14), dp(12)) }
        row.addView(Switch(this).apply { text = name; textSize = 16f; setTextColor(Color.WHITE); isChecked = prefs.getBoolean(key, default); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() } })
        if (detail.isNotBlank()) row.addView(text(detail, 13, muted))
        rows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    private fun choice(name: String, key: String, values: Array<String>, def: String, labels: Array<String> = values) {
        val current = prefs.getString(key, def) ?: def
        item(name, labels.getOrElse(values.indexOf(current)) { current }) {
            AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(labels, values.indexOf(current)) { d, i ->
                prefs.edit().putString(key, values[i]).apply(); d.dismiss(); show(page)
            }.setNegativeButton("Cancel", null).show()
        }
    }
    private fun language(name: String, key: String) {
        choice(name, key, arrayOf("", "en", "hi", "bn", "ta", "te", "ml", "ja", "ko", "es", "fr"), "", arrayOf("Automatic", "English", "Hindi", "Bengali", "Tamil", "Telugu", "Malayalam", "Japanese", "Korean", "Spanish", "French"))
    }
    private fun show(name: String) {
        page = name; header.text = name; rows.removeAllViews()
        when (name) {
            "Settings" -> {
                section("CHOMU • MONOCHROME")
                listOf("List" to "Library layout, thumbnails and fields", "Player" to "Playback, display and touch controls", "Decoder" to "Android codec preferences", "Audio" to "Sound and track preferences", "Subtitle" to "Preferred language and appearance", "General" to "Privacy, history and local data", "About" to "Version and offline design").forEach { (a,b) -> item(a,b) { show(a) } }
            }
            "List" -> {
                section("Appearance")
                choice("Layout", "layout", arrayOf("list", "grid"), "list", arrayOf("List","Grid"))
                flag("Show thumbnails", "Preview local video frames in the library.", "thumbnails")
                flag("Last played marker", "Mark videos with saved playback progress.", "lastMarker")
                flag("Continue watching", "Show a shortcut to the most recent video.", "continue")
                flag("Show duration", "", "fieldDuration")
                flag("Show file size", "", "fieldSize")
                flag("Show resolution", "", "fieldResolution", false)
                flag("Show file extension", "", "fieldExtension")
                choice("New video indicator", "newDays", arrayOf("0","1","3","7","30"), "3", arrayOf("Off","1 day","3 days","7 days","30 days"))
                section("Scan")
                item("Media source", "Android MediaStore; only files accessible to Chomu. Android-indexed .nomedia and hidden file restrictions apply.") { AlertDialog.Builder(this).setMessage("Use Open file in the library to select a video outside the indexed library. Chomu does not request unrestricted storage access.").setPositiveButton("OK", null).show() }
                item("File extensions", prefs.getString("extensions", "")?.ifBlank { "All indexed video types" } ?: "All indexed video types") {
                    val input = EditText(this).apply { setSingleLine(true); hint = "mp4, mkv, webm"; setText(prefs.getString("extensions", "")) }
                    AlertDialog.Builder(this).setTitle("Included extensions").setMessage("Separate extensions with commas. Leave blank for all.").setView(input).setPositiveButton("Save") { _, _ -> prefs.edit().putString("extensions", input.text.toString()).apply(); show(page) }.setNegativeButton("Cancel", null).show()
                }
            }
            "Player" -> {
                section("Screen and controls")
                choice("Default orientation", "orientation", arrayOf("auto","landscape","portrait"), "auto", arrayOf("Automatic","Landscape","Portrait"))
                flag("Immersive fullscreen", "Hide the system bars during playback.", "fullscreen")
                flag("Brightness gesture", "Swipe vertically on the left side.", "brightness")
                flag("Volume gesture", "Swipe vertically on the right side.", "volume")
                flag("Seek gesture", "Swipe horizontally to seek.", "seek")
                flag("Double-tap actions", "Seek on the sides; play or pause in the center.", "doubleTap")
                flag("Hold for 2× speed", "Temporarily speed up playing video.", "holdSpeed")
                flag("Pinch to zoom", "Change between fit and zoom.", "pinch")
                choice("Seek button interval", "seekSeconds", arrayOf("5","10","15","30","60"), "10", arrayOf("5 seconds","10 seconds","15 seconds","30 seconds","60 seconds"))
                section("Playback")
                flag("Resume playback", "Continue from the stored position.", "resume")
                flag("Resume only first video", "Start subsequent queue entries from the beginning.", "resumeFirst", false)
                flag("Return to library when finished", "Return after the last video ends.", "backToList", false)
                val speeds = arrayOf(.25f,.5f,.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f)
                val speed = playback.getFloat("defaultSpeed", 1f)
                item("Default playback speed", "${speed}×") {
                    AlertDialog.Builder(this).setTitle("Playback speed").setSingleChoiceItems(speeds.map { "${it}×" }.toTypedArray(),speeds.indexOfFirst { it == speed }) { d,i -> playback.edit().putFloat("defaultSpeed",speeds[i]).apply(); d.dismiss(); show(page) }.setNegativeButton("Cancel",null).show()
                }
            }
            "Decoder" -> {
                section("Media3 / Android MediaCodec")
                flag("Decoder fallback", "Try another compatible Android decoder if initialization fails.", "decoderFallback")
                item("Decoder information", "Device codecs • no proprietary MX libraries") { AlertDialog.Builder(this).setMessage("Chomu uses Media3 and Android MediaCodec. Supported codecs vary by device. MX-specific HW+ and independent FFmpeg software video decoding are not implemented yet.").setPositiveButton("OK", null).show() }
            }
            "Audio" -> {
                section("Playback")
                language("Preferred audio language", "audioLanguage")
                flag("Pause on headset disconnect", "Pause when audio becomes noisy.", "headset")
                flag("Show system volume panel", "Show Android volume UI during volume gestures.", "volumePanel", false)
                item("Equalizer", "Available in playback → Audio. Device support varies.") { AlertDialog.Builder(this).setMessage("Open a video, then select Audio → Equalizer presets.").setPositiveButton("OK", null).show() }
            }
            "Subtitle" -> {
                section("Track selection")
                language("Preferred subtitle language", "subtitleLanguage")
                section("Appearance")
                val size = playback.getFloat("subtitleSize", .0533f)
                item("Text size", "${(size*100).toInt()}% of video view height") {
                    val seek = SeekBar(this).apply { max = 80; progress = (size*1000).toInt().coerceIn(20,100)-20 }
                    AlertDialog.Builder(this).setTitle("Subtitle text size").setView(seek).setPositiveButton("Apply") { _,_ -> playback.edit().putFloat("subtitleSize",(seek.progress+20)/1000f).apply(); show(page) }.setNegativeButton("Cancel",null).show()
                }
                val color = playback.getInt("subtitleColor",Color.WHITE)
                item("Text color", when(color) { Color.LTGRAY -> "Light gray"; Color.BLACK -> "Black"; else -> "White" }) {
                    AlertDialog.Builder(this).setTitle("Text color").setItems(arrayOf("White","Light gray","Black")) { _,i -> playback.edit().putInt("subtitleColor", listOf(Color.WHITE,Color.LTGRAY,Color.BLACK)[i]).apply(); show(page) }.show()
                }
                item("External subtitles", "Open local SRT, VTT, ASS or SSA files inside the player.") { AlertDialog.Builder(this).setMessage("Open a video and use Subs → Open local subtitle file. Subtitle timing offsets and additional text encodings are not yet implemented.").setPositiveButton("OK",null).show() }
            }
            "General" -> {
                section("Local data")
                item("Clear history", "Remove resume positions, recent video timestamps and bookmarks.") {
                    AlertDialog.Builder(this).setTitle("Clear history?").setMessage("Your videos will not be deleted.").setPositiveButton("Clear") { _,_ ->
                        val e=playback.edit(); playback.all.keys.filter { it.startsWith("position:") || it.startsWith("recent:") || it.startsWith("bookmarks:") }.forEach { e.remove(it) }; e.apply(); Toast.makeText(this,"History cleared",Toast.LENGTH_SHORT).show()
                    }.setNegativeButton("Cancel",null).show()
                }
                item("Reset settings", "Restore library and playback preferences without deleting videos or favorites.") {
                    AlertDialog.Builder(this).setTitle("Reset settings?").setPositiveButton("Reset") { _,_ -> prefs.edit().clear().apply(); playback.edit().remove("defaultSpeed").remove("subtitleSize").remove("subtitleColor").remove("subtitleBottom").apply(); show(page) }.setNegativeButton("Cancel",null).show()
                }
                item("Privacy", "No internet permission, ads, accounts or analytics.") { show("About") }
            }
            "About" -> {
                section("CHOMU PLAYER")
                item("Just play. Stay offline.", "Independent monochrome player. App and playback data are local. No MX Player code or native libraries are bundled.") { }
                item("Version", packageManager.getPackageInfo(packageName,0).versionName ?: "Development preview") { }
            }
        }
    }
    private fun goBack() { if (page == "Settings") finish() else show("Settings") }
    override fun onBackPressed() { goBack() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("page",page); super.onSaveInstanceState(outState) }
}
