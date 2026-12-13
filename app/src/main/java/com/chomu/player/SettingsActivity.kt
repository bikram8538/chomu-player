package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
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
        row.addView(Switch(this).apply { text = name; textSize = 16f; setTextColor(Color.WHITE); isChecked = prefs.getBoolean(key, default); setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(key, checked).apply()
            if(key=="showHidden" && checked && !DeviceVideoScanner.hasBroadAccess()) DeviceVideoScanner.prompt(this@SettingsActivity)
        } })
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
                flag("Show hidden folders","Include hidden and .nomedia videos automatically when all-files permission is granted.","showHidden",false)
                item("Automatic hidden video access", if(DeviceVideoScanner.hasBroadAccess()) "Allowed • scans shared storage automatically" else "Requires one-time Android All files access permission") { DeviceVideoScanner.prompt(this) }
                item("Additional folder access (optional)", "For folders inaccessible to broad scanning, use Android folder picker.") { pickScanFolder() }
                val scanFolders = LocalFolderScanner.registered(this)
                item("Manage scan folders", if (scanFolders.isEmpty()) "No folders selected" else "${scanFolders.size} selected") { manageScanFolders() }
                item("Storage limitations", "Android/data, Android/obb and restricted system/private folders remain protected.") { AlertDialog.Builder(this).setMessage("The optional All files access permission lets Chomu scan accessible shared storage, including hidden and .nomedia folders, without selecting each folder separately. Android still protects some folders and this permission may not be allowed for a Play Store release.").setPositiveButton("OK",null).show() }
                item("File extensions", prefs.getString("extensions", "")?.ifBlank { "All indexed video types" } ?: "All indexed video types") {
                    val input = EditText(this).apply { setSingleLine(true); hint = "mp4, mkv, webm"; setText(prefs.getString("extensions", "")) }
                    AlertDialog.Builder(this).setTitle("Included extensions").setMessage("Separate extensions with commas. Leave blank for all.").setView(input).setPositiveButton("Save") { _, _ -> prefs.edit().putString("extensions", input.text.toString()).apply(); show(page) }.setNegativeButton("Cancel", null).show()
                }
            }
            "Player" -> {
                section("Screen and controls")
                item("Screen", "Orientation and fullscreen") { show("Screen") }
                item("Controls", "Gestures and auto-hide interface") { show("Controls") }
                item("Navigation", "Seek interval") { show("Navigation") }
                section("Playback")
                choice("Resume", "resumeMode", arrayOf("yes","no","ask"), if(prefs.getBoolean("resume",true)) "yes" else "no", arrayOf("Yes","No","Ask at Startup"))
                flag("Resume only first video","Following queue files start at beginning","resumeFirst",false)
                flag("Return to library when finished","Return after last video ends","backToList",false)
                val speed = playback.getFloat("defaultSpeed",1f).coerceIn(.25f,4f)
                item("Default playback speed", "${speed}×") { speedEditor(speed) }
            }
            "Screen" -> {
                section("Display")
                choice("Default orientation","orientation",arrayOf("auto","landscape","portrait"),"auto",arrayOf("Automatic","Landscape","Portrait"))
                flag("Immersive fullscreen","Hide system bars during playback","fullscreen")
                flag("Clock in player","Show local time in the player header","showClock",false)
                flag("Battery level in player","Display the current battery percentage","showBattery",false)
                flag("Remaining playback time","Show remaining time next to elapsed position","showRemaining",false)
            }
            "Controls" -> {
                section("Gestures")
                flag("Brightness gesture","Swipe left side","brightness")
                flag("Volume gesture","Swipe right side","volume")
                flag("Seek gesture","Swipe horizontally","seek")
                flag("Double-tap actions","Seek sides, play or pause center","doubleTap")
                flag("Long press fast forward","Temporarily accelerate playback","holdSpeed")
                val hold = prefs.getFloat("holdSpeedValue",2f).coerceIn(.25f,4f)
                item("Long press playback speed","${hold}×") { speedEditor(hold,true) }
                flag("Pinch to zoom","Toggle fit and zoom","pinch")
                val timeout = prefs.getLong("controlsTimeoutMs",5000L).coerceIn(0L,60000L)
                item("Auto hide interface",if(timeout==0L) "Never" else "${timeout/1000.0} seconds") {
                    val input=EditText(this).apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; setText((timeout/1000.0).toString()) }
                    AlertDialog.Builder(this).setTitle("Auto hide (seconds, 0–60)").setView(input).setPositiveButton("Save") { _,_ ->
                        val n=input.text.toString().toDoubleOrNull(); if(n!=null && n in 0.0..60.0) prefs.edit().putLong("controlsTimeoutMs",(n*1000).toLong()).apply() else Toast.makeText(this,"Invalid delay",Toast.LENGTH_SHORT).show(); show(page)
                    }.setNegativeButton("Cancel",null).show()
                }
            }
            "Navigation" -> {
                section("Seeking")
                choice("Seek button interval","seekSeconds",arrayOf("5","10","15","30","60"),"10",arrayOf("5 seconds","10 seconds","15 seconds","30 seconds","60 seconds"))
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
                    AlertDialog.Builder(this).setTitle("Reset settings?").setPositiveButton("Reset") { _,_ -> val keep=prefs.getStringSet("favorites",emptySet())?.toSet() ?: emptySet(); prefs.edit().clear().putStringSet("favorites",keep).apply(); playback.edit().remove("defaultSpeed").remove("subtitleSize").remove("subtitleColor").remove("subtitleBottom").apply(); show(page) }.setNegativeButton("Cancel",null).show()
                }
                section("Settings backup")
                item("Export settings", "Save display and playback preferences to a local JSON file.") { selectSettingsFile(true) }
                item("Import settings", "Restore preferences from a Chomu settings JSON file.") { selectSettingsFile(false) }
                section("App updates • GitHub distribution")
                flag("Check for updates when opening","Checks public GitHub Releases. Playback works without internet.","checkUpdatesOnOpen",true)
                item("Check for updates now","Compare with the latest Chomu Player release.") { GithubUpdater.check(this,true) }
                item("Privacy", "No accounts, ads or analytics. GitHub releases are checked only for updates.") { show("About") }
            }
            "About" -> {
                section("CHOMU PLAYER")
                item("Just play. Stay offline.", "Independent monochrome player. App and playback data are local. No MX Player code or native libraries are bundled.") { }
                item("Version", packageManager.getPackageInfo(packageName,0).versionName ?: "Development preview") { }
            }
        }
    }

    private val exportKeys = setOf(
        "layout","viewMode","sort","descending","thumbnails","lastMarker","continue",
        "fieldDuration","fieldSize","fieldResolution","fieldExtension","newDays","extensions",
        "orientation","fullscreen","brightness","volume","seek","doubleTap","holdSpeed",
        "holdSpeedValue","pinch","seekSeconds","resumeMode","resumeFirst","backToList",
        "decoderFallback","audioLanguage","headset","volumePanel","subtitleLanguage",
        "showHidden","showClock","showBattery","showRemaining","controlsTimeoutMs","aspectRatio"
    )
    private val playbackKeys = setOf("defaultSpeed","subtitleSize","subtitleColor","subtitleBottom")
    private fun selectSettingsFile(export:Boolean) {
        val request=if(export) 81 else 82
        val intent=Intent(if(export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="application/json"
            putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            if(export) putExtra(Intent.EXTRA_TITLE,"Chomu-Settings.json")
        }
        try { startActivityForResult(intent,request) }
        catch(_:Exception){Toast.makeText(this,"No compatible document picker",Toast.LENGTH_LONG).show()}
    }
    @Deprecated("Document picker compatibility")
    override fun onActivityResult(request:Int,result:Int,data:Intent?) {
        super.onActivityResult(request,result,data)
        if(result!=RESULT_OK || request !in listOf(81,82,83)) return
        if(request==83) {
            val uri=data?.data?.takeIf { it.scheme=="content" } ?: return
            if(LocalFolderScanner.add(this,uri)) {
                Toast.makeText(this,"Folder added. Library will rescan when opened.",Toast.LENGTH_LONG).show()
                show(page)
            } else Toast.makeText(this,"Could not retain access to that folder.",Toast.LENGTH_LONG).show()
            return
        }
        val uri=data?.data?.takeIf {it.scheme=="content"} ?: return
        if(request==81) {
            val json=JSONObject().put("format","chomu-settings").put("version",1)
            val display=JSONObject()
            prefs.all.forEach { (key,value) ->
                if(key in exportKeys && value!=null) display.put(key,value)
            }
            val player=JSONObject()
            playback.all.forEach { (key,value) ->
                if(key in playbackKeys && value!=null)player.put(key,value)
            }
            json.put("display",display).put("playback",player)
            try {
                contentResolver.openOutputStream(uri,"w")?.bufferedWriter()?.use {it.write(json.toString(2))}
                    ?: error("Destination cannot be opened")
                Toast.makeText(this,"Settings exported",Toast.LENGTH_LONG).show()
            }catch(e:Exception){Toast.makeText(this,"Export failed: "+e.message,Toast.LENGTH_LONG).show()}
        } else {
            try {
                val text=contentResolver.openInputStream(uri)?.bufferedReader()?.use {it.readText().take(65537)}
                    ?: error("Cannot read selected file")
                require(text.length<=65536){"Settings file is too large"}
                val json=JSONObject(text)
                require(json.optString("format")=="chomu-settings" && json.optInt("version")==1){"Not a Chomu settings export"}
                val savedPrefs=json.optJSONObject("display") ?: JSONObject()
                val savedPlayer=json.optJSONObject("playback") ?: JSONObject()
                val boolKeys=setOf("descending","thumbnails","lastMarker","continue","fieldDuration",
                    "fieldSize","fieldResolution","fieldExtension","fullscreen","brightness",
                    "volume","seek","doubleTap","holdSpeed","pinch","resumeFirst","backToList",
                    "decoderFallback","headset","volumePanel","showHidden","showClock","showBattery","showRemaining")
                val longKeys=setOf("controlsTimeoutMs")
                val floatKeys=setOf("holdSpeedValue")
                val e=prefs.edit()
                for(key in exportKeys) {
                    if(!savedPrefs.has(key) || savedPrefs.isNull(key))continue
                    val value=savedPrefs.get(key)
                    when {
                        key in boolKeys && value is Boolean -> e.putBoolean(key,value)
                        key in longKeys && value is Number -> e.putLong(key,value.toLong().coerceIn(0L,60000L))
                        key in floatKeys && value is Number -> e.putFloat(key,value.toFloat().coerceIn(.25f,4f))
                        key !in boolKeys && key !in longKeys && key !in floatKeys && value is String -> e.putString(key,value.take(200))
                    }
                }
                e.apply()
                val p=playback.edit()
                savedPlayer.optDouble("defaultSpeed",Double.NaN).takeIf {it.isFinite()}?.let {
                    p.putFloat("defaultSpeed",it.toFloat().coerceIn(.25f,4f))
                }
                savedPlayer.optDouble("subtitleSize",Double.NaN).takeIf {it.isFinite()}?.let {
                    p.putFloat("subtitleSize",it.toFloat().coerceIn(.02f,.10f))
                }
                savedPlayer.optDouble("subtitleBottom",Double.NaN).takeIf {it.isFinite()}?.let {
                    p.putFloat("subtitleBottom",it.toFloat().coerceIn(0f,.4f))
                }
                if(savedPlayer.has("subtitleColor"))p.putInt("subtitleColor",savedPlayer.optInt("subtitleColor",android.graphics.Color.WHITE))
                p.apply()
                Toast.makeText(this,"Settings imported",Toast.LENGTH_LONG).show()
                show(page)
            }catch(e:Exception){Toast.makeText(this,"Import failed: "+e.message,Toast.LENGTH_LONG).show()}
        }
    }

    private fun pickScanFolder() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            },83)
        } catch (_: Exception) {
            Toast.makeText(this,"Android could not open a local folder picker",Toast.LENGTH_LONG).show()
        }
    }
    private fun manageScanFolders() {
        val folders=LocalFolderScanner.registered(this)
        if(folders.isEmpty()) {
            AlertDialog.Builder(this).setTitle("No scan folders").setMessage("Tap Choose folders to scan. Select the local folder containing your hidden videos, then grant access.").setPositiveButton("Choose folder"){_,_->pickScanFolder()}.setNegativeButton("Cancel",null).show()
            return
        }
        val labels=folders.map { uri ->
            val readable=try { android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':') }
                catch(_:Exception){ uri.lastPathSegment ?: "Folder" }
            readable.ifBlank { "Selected folder" } + if(LocalFolderScanner.hasGrant(this,uri)) "" else " (permission unavailable)"
        }
        AlertDialog.Builder(this).setTitle("Scan folders • tap to remove").setItems(labels.toTypedArray()) { _,i ->
            AlertDialog.Builder(this).setTitle("Remove scan folder?")
                .setMessage("This removes the folder from Chomu's video library scan. It does not delete any media.")
                .setPositiveButton("Remove"){_,_->
                    LocalFolderScanner.remove(this,folders[i])
                    show(page)
                }.setNegativeButton("Cancel",null).show()
        }.setPositiveButton("Add folder"){_,_->pickScanFolder()}.setNegativeButton("Close",null).show()
    }
    private fun speedEditor(current: Float, longPress: Boolean = false) {
        val bar=SeekBar(this).apply { max=375; progress=(current*100).toInt().coerceIn(25,400)-25 }
        val label=text("${current}×",16)
        val box=column().apply { setPadding(dp(20),dp(12),dp(20),dp(12)); addView(label); addView(bar) }
        bar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b:SeekBar, n:Int, fromUser:Boolean) { label.text="${(n+25)/100f}×" }
            override fun onStartTrackingTouch(b:SeekBar) {}
            override fun onStopTrackingTouch(b:SeekBar) {}
        })
        AlertDialog.Builder(this).setTitle("Playback speed • 25–400%").setView(box)
            .setPositiveButton("Save") { _,_ ->
                val v=(bar.progress+25)/100f
                if(longPress) prefs.edit().putFloat("holdSpeedValue",v).apply()
                else playback.edit().putFloat("defaultSpeed",v).apply()
                show(page)
            }.setNegativeButton("Cancel",null).show()
    }
    private fun goBack() { when(page) { "Settings" -> finish(); "Controls","Screen","Navigation" -> show("Player"); else -> show("Settings") } }
    override fun onBackPressed() { goBack() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("page",page); super.onSaveInstanceState(outState) }
}
