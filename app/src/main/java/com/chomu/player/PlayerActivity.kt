package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.os.SystemClock
import androidx.media3.ui.CaptionStyleCompat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.BatteryManager
import android.text.format.DateFormat
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.roundToInt

@UnstableApi
class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var surface: PlayerView
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var title: TextView
    private lateinit var clock: TextView
    private lateinit var statusOverlay: TextView
    private lateinit var hint: TextView
    private lateinit var toggle: Button
    private lateinit var seek: SeekBar
    private lateinit var gestureLayer: View
    private lateinit var unlock: Button
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private var queue = arrayListOf<String>()
    private var names = arrayListOf<String>()
    private var index = 0
    private var resumeAt = 0L
    private var pendingResume = -1L
    private var shouldPlay = true
    private var speed = 1f
    private val hideDelay get() = config.getLong("controlsTimeoutMs",5000L).coerceIn(0L,60000L)
    private val config by lazy { options() }
    private val skipMs get() = (config.getString("seekSeconds", "10")?.toLongOrNull() ?: 10L) * 1000L
    private var repeat = false
    private var shuffle = false
    private var pointA = -1L
    private var pointB = -1L
    private var sleepDeadline = 0L
    private var equalizer: Equalizer? = null
    private var equalizerPreset = -1
    private var audioOnly = false
    private var subtitleSize = .0533f
    private var subtitleColor = Color.WHITE
    private var subtitleBottom = .08f
    private val singleTap = Runnable { if (!locked && !isInPictureInPictureMode) showControls(top.visibility != View.VISIBLE) }
    private var speedBoost = false
    private val holdSpeed = Runnable {
        if (!locked && !isInPictureInPictureMode && player?.isPlaying == true) {
            speedBoost = true
            player?.setPlaybackSpeed(config.getFloat("holdSpeedValue",2f).coerceIn(.25f,4f))
            message("Fast speed")
        }
    }
    private var locked = false
    private var tracking = false
    private var seeking = false
    private var subtitle: MediaItem.SubtitleConfiguration? = null
    private var pickerPlaying = false
    private var zoomMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var aspectName = "Default"
    private var nightMode = false
    private val currentUri get() = Uri.parse(queue[index])
    private val hideControls = Runnable { if (player?.isPlaying == true && !locked) showControls(false) }
    private val hideHint = Runnable { hint.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && pointA >= 0 && pointB > pointA && p.isPlaying && p.currentPosition >= pointB) p.seekTo(pointA)
            if (sleepDeadline > 0 && SystemClock.elapsedRealtime() >= sleepDeadline) {
                sleepDeadline = 0L; p?.pause(); shouldPlay = false; message("Sleep timer ended")
            }
            updateUi()
            handler.postDelayed(this, if (pointB > pointA && pointA >= 0) 120L else 400L)
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val input = intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" } ?: run { finish(); return }
        val inputQueue = intent.getStringArrayListExtra("queue").orEmpty()
        val inputNames = intent.getStringArrayListExtra("titles").orEmpty()
        inputQueue.forEachIndexed { i, uri -> if (Uri.parse(uri).scheme == "content" || Uri.parse(uri).scheme == "file") { queue.add(uri); names.add(inputNames.getOrNull(i) ?: "Video") } }
        if (!queue.contains(input.toString())) { queue = arrayListOf(input.toString()); names = arrayListOf(intent.getStringExtra("title") ?: "Video") }
        index = (state?.getInt("index") ?: queue.indexOf(input.toString())).coerceIn(0, queue.lastIndex)
        resumeAt = state?.getLong("position") ?: 0L
        pendingResume = state?.getLong("pendingResume") ?: -1L
        if (state == null) chooseResumeStart(true)
        shouldPlay = state?.getBoolean("playing") ?: true
        speed = (state?.getFloat("speed") ?: prefs.getFloat("defaultSpeed",1f)).coerceIn(.25f,4f)
        shuffle = state?.getBoolean("shuffle") ?: false
        repeat = state?.getBoolean("repeat") ?: false
        sleepDeadline = state?.getLong("sleep") ?: 0L
        pointA = state?.getLong("pointA") ?: -1L
        pointB = state?.getLong("pointB") ?: -1L
        audioOnly = state?.getBoolean("audioOnly") ?: false
        subtitleSize = prefs.getFloat("subtitleSize", .0533f)
        subtitleColor = prefs.getInt("subtitleColor", Color.WHITE)
        subtitleBottom = prefs.getFloat("subtitleBottom", .08f)
        zoomMode = state?.getInt("zoom") ?: AspectRatioFrameLayout.RESIZE_MODE_FIT
        aspectName = config.getString("aspectRatio","Default") ?: "Default"
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = when(config.getString("orientation","auto")) { "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT; else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        makeUi(); applySubtitleStyle(); immersive()
        if(aspectName!="Default") {
            val pieces=aspectName.split(":"); val w=pieces.getOrNull(0)?.toFloatOrNull();val h=pieces.getOrNull(1)?.toFloatOrNull()
            if(w!=null && h!=null && h>0) surface.post { surface.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)?.setAspectRatio(w/h) }
        }
    }
    private fun chooseResumeStart(first: Boolean) {
        val mode = config.getString("resumeMode", if (config.getBoolean("resume",true)) "yes" else "no")
        val saved = if (!first && config.getBoolean("resumeFirst",false)) 0L else prefs.getLong(positionKey(),0L).coerceAtLeast(0L)
        pendingResume = if (mode == "ask" && saved > 0L) saved else -1L
        resumeAt = if (mode == "no") 0L else saved
    }
    private fun showResume() {
        if (pendingResume < 0L || isFinishing) return
        val saved = pendingResume
        AlertDialog.Builder(this).setTitle("Resume playback?")
            .setMessage("Continue from " + duration(saved) + "?")
            .setPositiveButton("Yes") { _,_ -> finishResume(saved) }
            .setNegativeButton("No") { _,_ -> finishResume(0L) }
            .setNeutralButton("Cancel") { _,_ -> finish() }
            .setOnCancelListener { finish() }.show()
    }
    private fun finishResume(position: Long) {
        pendingResume = -1L; resumeAt = position
        player?.seekTo(position); player?.playWhenReady = shouldPlay
    }
    private fun button(label: String, action: () -> Unit) = glassButton(label) { action(); armHide() }.apply { textSize = 12f; setPadding(dp(5), 0, dp(5), 0); ControlIcons.decorate(this,label) }
    private fun buttonRow(vararg buttons: Button) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; buttons.forEach { addView(it, LinearLayout.LayoutParams(0, dp(48), 1f)) }
    }
    private fun makeUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = PlayerView(this).apply { useController = false; resizeMode = zoomMode; setShutterBackgroundColor(Color.BLACK); setKeepContentOnPlayerReset(false) }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        gestureLayer = View(this).apply { contentDescription = "Video gestures: tap controls, swipe brightness, volume or seek"; isClickable = true }
        root.addView(gestureLayer, FrameLayout.LayoutParams(-1, -1)); installGestures()
        top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = glass(true, 18); setPadding(dp(6), dp(3), dp(8), dp(3)) }
        top.addView(button("Back") { finish() })
        title = text(names[index], 16, bold = true).apply { maxLines = 2 }
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        statusOverlay=text("",11,muted).apply{gravity=Gravity.CENTER;setPadding(dp(4),0,dp(4),0)}
        top.addView(statusOverlay)
        top.addView(button("Audio") { audioMenu() }); top.addView(button("Subs") { subtitlesMenu() }); top.addView(button("Tools") { shortcuts() })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        bottom = column().apply { background = glass(true, 18); setPadding(dp(10), dp(8), dp(10), dp(6)) }
        clock = text("0:00 / 0:00", 12, muted).apply { gravity = Gravity.CENTER }
        bottom.addView(clock)
        seek = SeekBar(this).apply { max = 1000; contentDescription = "Playback position" }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) { if (fromUser) player?.let { if (it.duration > 0) clock.text = "${duration(it.duration * progress / 1000)} / ${duration(it.duration)}" } }
            override fun onStartTrackingTouch(bar: SeekBar) { tracking = true; handler.removeCallbacks(hideControls) }
            override fun onStopTrackingTouch(bar: SeekBar) { player?.let { if (it.duration > 0) it.seekTo(it.duration * bar.progress / 1000) }; tracking = false; armHide() }
        })
        bottom.addView(seek)
        toggle = button("Play") { player?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.play() } }; updateUi() }
        bottom.addView(buttonRow(button("Prev") { changeVideo(-1) }, button("−${skipMs/1000}s") { skip(-skipMs) }, toggle, button("+${skipMs/1000}s") { skip(skipMs) }, button("Next") { changeVideo(1) }))
        bottom.addView(buttonRow(button("Speed") { chooseSpeed() }, button("Fit") { cycleZoom() }, button("Rotate") { rotate() }, button("Lock") { lock() }, button("More") { more() }))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        hint = text("", 19, Color.WHITE, true).apply { background = glass(true, 18); setPadding(dp(22), dp(14), dp(22), dp(14)); gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        unlock = button("Unlock") { locked = false; unlock.visibility = View.GONE; showControls(true) }.apply { visibility = View.GONE }
        root.addView(unlock, FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
        setContentView(root); safeInsets(root)
    }
    private fun immersive() {
        if (!config.getBoolean("fullscreen",true)) return
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onStart() {
        super.onStart()
        if (!::surface.isInitialized || player != null) return
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(config.getBoolean("decoderFallback",true))
        val p = ExoPlayer.Builder(this, renderers).build()
        player = p; surface.player = p
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.setHandleAudioBecomingNoisy(config.getBoolean("headset",true))
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { updateUi(); if (isPlaying) armHide() else if (!locked && !isInPictureInPictureMode) showControls(true) }
            override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) { prefs.edit().remove(positionKey()).apply(); if (pointA >= 0 && pointB > pointA) { player?.seekTo(pointA); player?.play() } else if (!repeat && (shuffle && queue.size > 1 || index < queue.lastIndex)) changeVideo(1) else if (config.getBoolean("backToList",false)) finish() }; updateUi() }
            override fun onPlayerError(error: PlaybackException) { showControls(true); Toast.makeText(this@PlayerActivity, "Unable to play this video: ${error.errorCodeName}", Toast.LENGTH_LONG).show() }
        })
        if (sleepDeadline > 0 && SystemClock.elapsedRealtime() >= sleepDeadline) { sleepDeadline = 0L; shouldPlay = false }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly).setPreferredAudioLanguage(config.getString("audioLanguage","")?.ifBlank { null }).setPreferredTextLanguage(config.getString("subtitleLanguage","")?.ifBlank { null }).build()
        prepare(resumeAt, shouldPlay && pendingResume < 0L); if (pendingResume >= 0L) showResume(); handler.post(ticker)
    }
    private fun prepare(position: Long, play: Boolean) {
        val p = player ?: return
        val builder = MediaItem.Builder().setUri(currentUri).setMediaId(currentUri.toString())
        subtitle?.let { builder.setSubtitleConfigurations(listOf(it)) }
        p.setMediaItem(builder.build(), position.coerceAtLeast(0)); p.setPlaybackSpeed(speed)
        p.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.prepare(); p.playWhenReady = play; title.text = names[index]; updateUi()
        prefs.edit().putLong("recent:" + currentUri, System.currentTimeMillis()).apply()
    }
    private fun positionKey() = "position:${queue[index]}"
    private fun save() {
        if (queue.isEmpty() || pendingResume >= 0L) return
        player?.let { p -> resumeAt = if (p.playbackState == Player.STATE_ENDED) 0L else p.currentPosition; shouldPlay = p.playWhenReady; prefs.edit().putLong(positionKey(), resumeAt).apply() }
    }
    override fun onPause() { save(); super.onPause() }
    override fun onStop() {
        handler.removeCallbacks(holdSpeed); handler.removeCallbacks(singleTap); stopBoost()
        save(); handler.removeCallbacks(ticker); handler.removeCallbacks(hideControls)
        equalizer?.release(); equalizer = null; equalizerPreset = -1
        if (::surface.isInitialized) surface.player = null
        player?.release(); player = null; super.onStop()
    }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); player?.release(); player = null; super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { save(); outState.putInt("index", index); outState.putLong("position", resumeAt); outState.putLong("pendingResume", pendingResume); outState.putBoolean("playing", shouldPlay); outState.putFloat("speed", speed); outState.putInt("zoom", zoomMode); outState.putBoolean("shuffle", shuffle); outState.putBoolean("repeat", repeat); outState.putLong("sleep", sleepDeadline); outState.putLong("pointA", pointA); outState.putLong("pointB", pointB); outState.putBoolean("audioOnly", audioOnly); super.onSaveInstanceState(outState) }
    private fun updateUi() {
        val p = player ?: return
        val overlays=mutableListOf<String>()
        if (config.getBoolean("showClock",false)) overlays.add(DateFormat.getTimeFormat(this).format(java.util.Date()))
        if (config.getBoolean("showBattery",false)) {
            val battery=(getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (battery in 0..100) overlays.add(battery.toString()+"%")
        }
        statusOverlay.text=overlays.joinToString(" • ")
        statusOverlay.visibility=if(overlays.isEmpty()) View.GONE else View.VISIBLE
        val d = p.duration.coerceAtLeast(0)
        if (!tracking && !seeking) { seek.progress = if (d > 0) (p.currentPosition.coerceIn(0, d) * 1000 / d).toInt() else 0; clock.text = if(config.getBoolean("showRemaining",false)) duration(p.currentPosition)+" / −"+duration((d-p.currentPosition).coerceAtLeast(0)) else duration(p.currentPosition)+" / "+duration(d) }
        ControlIcons.decorate(toggle,if(p.isPlaying) "Pause" else "Play")
        window.setFlags(if (p.isPlaying) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0, WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private fun changeVideo(delta: Int) {
        val target = if (shuffle && delta > 0 && queue.size > 1) queue.indices.filter { it != index }.random() else index + delta
        if (target !in queue.indices) { message("No ${if (delta > 0) "next" else "previous"} video"); return }
        save(); index = target; subtitle = null; pointA = -1L; pointB = -1L; chooseResumeStart(false); shouldPlay = true
        player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build() }
        prepare(resumeAt, pendingResume < 0L); if (pendingResume >= 0L) showResume()
    }
    private fun skip(delta: Long) { player?.let { p -> if (p.duration > 0) { val t = (p.currentPosition + delta).coerceIn(0, p.duration); p.seekTo(t); message(duration(t)) } } }
    private fun showControls(show: Boolean) {
        val visible = show && !locked && !isInPictureInPictureMode
        top.visibility = if (visible) View.VISIBLE else View.GONE; bottom.visibility = top.visibility
        if (visible) armHide() else handler.removeCallbacks(hideControls)
    }
    private fun armHide() { handler.removeCallbacks(hideControls); if (!tracking && !locked && player?.isPlaying == true) if (hideDelay > 0L) handler.postDelayed(hideControls, hideDelay) }
    private fun message(value: String) { if (isInPictureInPictureMode) return; hint.text = value; hint.visibility = View.VISIBLE; handler.removeCallbacks(hideHint); handler.postDelayed(hideHint, 800) }
    private fun lock() { locked = true; showControls(false); unlock.visibility = View.VISIBLE; message("Controls locked") }
    private fun rotate() { requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    private fun setZoom(mode: Int) { zoomMode = mode; surface.resizeMode = mode; message(when (mode) { AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"; AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Stretch"; else -> "Fit" }) }
    private fun cycleZoom() { setZoom(when (zoomMode) { AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }) }
    private fun chooseSpeed() {
        val slider = SeekBar(this).apply { max = 375; progress = (speed*100).toInt().coerceIn(25,400)-25 }
        val label = text("Speed: " + ((slider.progress+25)/100f) + "×", 16)
        val content = column().apply { setPadding(dp(20),dp(12),dp(20),dp(12)); addView(label); addView(slider) }
        slider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b:SeekBar, value:Int, fromUser:Boolean) { label.text = "Speed: " + ((value+25)/100f) + "×" }
            override fun onStartTrackingTouch(b:SeekBar) {}
            override fun onStopTrackingTouch(b:SeekBar) {}
        })
        AlertDialog.Builder(this).setTitle("Playback speed • 25–400%").setView(content)
            .setPositiveButton("Apply") { _,_ -> speed = (slider.progress+25)/100f; player?.setPlaybackSpeed(speed); prefs.edit().putFloat("defaultSpeed",speed).apply() }
            .setNegativeButton("Cancel",null).show()
    }
    private fun chooseTrack(type: Int) {
        val p = player ?: return
        val options = mutableListOf<Pair<androidx.media3.common.Tracks.Group, Int>>()
        val labels = mutableListOf(if (type == C.TRACK_TYPE_TEXT) "Off" else "Automatic")
        var checked = 0
        p.currentTracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) if (g.isTrackSupported(i)) {
                val f = g.getTrackFormat(i); options.add(g to i)
                labels.add(listOfNotNull(f.label, f.language?.takeUnless { it == "und" }, f.sampleMimeType).distinct().joinToString(" · ").ifBlank { "Track ${options.size}" })
                if (g.isTrackSelected(i)) checked = options.size
            }
        }
        AlertDialog.Builder(this).setTitle(if (type == C.TRACK_TYPE_AUDIO) "Audio tracks" else "Subtitle tracks").setSingleChoiceItems(labels.toTypedArray(), checked) { d, item ->
            val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, type == C.TRACK_TYPE_TEXT && item == 0)
            if (item > 0) { val (g, i) = options[item - 1]; b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, listOf(i))) }
            p.trackSelectionParameters = b.build(); d.dismiss(); armHide()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun subtitlesMenu() {
        AlertDialog.Builder(this).setTitle("Subtitles").setItems(arrayOf("Select subtitle track", "Open local subtitle file", "Remove external subtitle", "Subtitle appearance")) { _, i ->
            when (i) { 0 -> chooseTrack(C.TRACK_TYPE_TEXT); 1 -> pickSubtitle(); 2 -> { val p = player ?: return@setItems; val pos = p.currentPosition; val play = p.playWhenReady; subtitle = null; prepare(pos, play) }; 3 -> subtitleAppearance() }
        }.show()
    }
    private fun pickSubtitle() {
        pickerPlaying = player?.playWhenReady ?: false; player?.pause()
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE); putExtra(Intent.EXTRA_LOCAL_ONLY, true); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }, 21) }
        catch (_: Exception) { message("No file picker"); if (pickerPlaying) player?.play() }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 21) return
        if (resultCode == RESULT_OK) data?.data?.takeIf { it.scheme == "content" }?.let { uri ->
            val filename = try { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: Exception) { null }
            val mime = when (filename?.substringAfterLast('.')?.lowercase()) { "srt" -> MimeTypes.APPLICATION_SUBRIP; "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> null }
            if (mime == null) Toast.makeText(this, "Choose an SRT, VTT, ASS or SSA subtitle", Toast.LENGTH_SHORT).show()
            else {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                subtitle = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(mime).setLabel(filename ?: "External subtitles").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
                player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build(); prepare(p.currentPosition, pickerPlaying) }
            }
        }
        shouldPlay = pickerPlaying; player?.playWhenReady = pickerPlaying
    }
    private fun more() {
        val entries = arrayOf(
            if (repeat) "Repeat one: on" else "Repeat one: off",
            if (shuffle) "Shuffle: on" else "Shuffle: off",
            "A–B repeat", "Bookmarks", "Sleep timer", "Playback queue",
            "Picture-in-picture", "Start from beginning", "Video information",
            if (audioOnly) "Restore video" else "Play as audio (while open)", "Aspect ratio", "Cover / Trim", "Quick shortcuts"
        )
        AlertDialog.Builder(this).setTitle("Playback tools").setItems(entries) { _, i ->
            when (i) {
                0 -> { repeat = !repeat; player?.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; message(if (repeat) "Repeat on" else "Repeat off") }
                1 -> { shuffle = !shuffle; message(if (shuffle) "Shuffle on" else "Shuffle off") }
                2 -> abMenu()
                3 -> bookmarks()
                4 -> sleepMenu()
                5 -> queueMenu()
                6 -> pip()
                7 -> player?.seekTo(0)
                8 -> videoInfo()
                9 -> { audioOnly = !audioOnly; player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly).build() }; message(if (audioOnly) "Audio only" else "Video enabled") }
                10 -> aspectMenu()
                11 -> launchEditor()
                12 -> shortcuts()
            }
        }.show()
    }

    private fun launchEditor() {
        val p=player ?: return
        startActivity(Intent(this,EditorActivity::class.java).apply {
            data=currentUri; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("duration",p.duration.coerceAtLeast(0)); putExtra("position",p.currentPosition.coerceAtLeast(0))
        })
    }
    private fun aspectMenu() {
        val choices=arrayOf("Default","1:1","4:3","16:9","Fit","Zoom","Stretch","Custom…")
        AlertDialog.Builder(this).setTitle("Aspect ratio").setItems(choices) { _,i ->
            when(i) {
                0 -> applyAspect(0f,"Default")
                1 -> applyAspect(1f,"1:1")
                2 -> applyAspect(4f/3f,"4:3")
                3 -> applyAspect(16f/9f,"16:9")
                4 -> setZoom(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                5 -> setZoom(AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
                6 -> setZoom(AspectRatioFrameLayout.RESIZE_MODE_FILL)
                7 -> {
                    val input=EditText(this).apply{ hint="21:9";setSingleLine(true) }
                    AlertDialog.Builder(this).setTitle("Custom aspect ratio").setView(input).setPositiveButton("Apply") { _,_ ->
                        val parts=input.text.toString().split(':')
                        val width=parts.getOrNull(0)?.toFloatOrNull()
                        val height=parts.getOrNull(1)?.toFloatOrNull()
                        if(width!=null && height!=null && width>0 && height>0 && width/height in .25f..5f) applyAspect(width/height,input.text.toString())
                        else Toast.makeText(this,"Enter a ratio such as 21:9",Toast.LENGTH_SHORT).show()
                    }.setNegativeButton("Cancel",null).show()
                }
            }
        }.show()
    }
    private fun applyAspect(ratio:Float,name:String) {
        aspectName=name
        val frame=surface.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        if(ratio>0f) {
            surface.resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT
            frame?.setAspectRatio(ratio)
        } else frame?.setAspectRatio(0f)
        message("Aspect: $name")
        AlertDialog.Builder(this).setMessage("Apply to all videos?")
            .setPositiveButton("All videos") { _,_ -> config.edit().putString("aspectRatio",name).apply() }
            .setNegativeButton("Current video",null).show()
    }
    private fun shortcuts() {
        val actions=arrayOf("Aspect ratio","Cover / Trim","Screenshot / frame capture","Night mode","Information","Playback speed","Audio tracks","Subtitles","A–B repeat","Bookmarks","Sleep timer","Shuffle","Repeat one","Rotate","Lock")
        AlertDialog.Builder(this).setTitle("Quick shortcuts").setItems(actions) { _,i ->
            when(i) {
                0 -> aspectMenu()
                1,2 -> launchEditor()
                3 -> { nightMode=!nightMode;surface.alpha=if(nightMode) .75f else 1f;message(if(nightMode)"Night mode" else "Normal mode") }
                4 -> videoInfo()
                5 -> chooseSpeed()
                6 -> audioMenu()
                7 -> subtitlesMenu()
                8 -> abMenu()
                9 -> bookmarks()
                10 -> sleepMenu()
                11 -> { shuffle=!shuffle;message(if(shuffle)"Shuffle on" else "Shuffle off") }
                12 -> { repeat=!repeat;player?.repeatMode=if(repeat)Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF;message(if(repeat)"Repeat on" else "Repeat off") }
                13 -> rotate()
                14 -> lock()
            }
        }.show()
    }
    private fun abMenu() {
        val p = player ?: return
        val a = if (pointA >= 0) duration(pointA) else "Not set"
        val b = if (pointB >= 0) duration(pointB) else "Not set"
        AlertDialog.Builder(this).setTitle("A–B repeat • $a to $b")
            .setItems(arrayOf("Set A at current position", "Set B at current position", "Clear loop")) { _, i ->
                when (i) {
                    0 -> { pointA = p.currentPosition; pointB = -1L; message("A: ${duration(pointA)}") }
                    1 -> if (pointA >= 0 && p.currentPosition >= pointA + 1000) { pointB = p.currentPosition; p.seekTo(pointA); message("A–B repeat enabled") } else message("Set A, then choose B at least one second later")
                    2 -> { pointA = -1L; pointB = -1L; message("A–B repeat cleared") }
                }
            }.show()
    }
    private fun bookmarks() {
        val p = player ?: return
        val key = "bookmarks:" + currentUri
        val saved = prefs.getStringSet(key, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.sorted()
        val labels = listOf("Add current position") + saved.map { "Jump to " + duration(it) } + listOf("Delete a bookmark")
        AlertDialog.Builder(this).setTitle("Bookmarks").setItems(labels.toTypedArray()) { _, i ->
            when {
                i == 0 -> { prefs.edit().putStringSet(key, (saved.map { it.toString() } + p.currentPosition.toString()).toSet()).apply(); message("Bookmark saved") }
                i <= saved.size -> p.seekTo(saved[i - 1])
                saved.isNotEmpty() -> AlertDialog.Builder(this).setTitle("Delete bookmark").setItems(saved.map { duration(it) }.toTypedArray()) { _, j ->
                    prefs.edit().putStringSet(key, saved.filterIndexed { k, _ -> k != j }.map { it.toString() }.toSet()).apply()
                    message("Bookmark deleted")
                }.show()
                else -> message("No bookmarks yet")
            }
        }.show()
    }
    private fun sleepMenu() {
        val remaining = if (sleepDeadline > 0) " • " + duration((sleepDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)) + " remaining" else ""
        val options = listOf(0, 15, 30, 45, 60, 90, 120)
        AlertDialog.Builder(this).setTitle("Sleep timer$remaining")
            .setItems(options.map { if (it == 0) "Off" else "$it minutes" }.toTypedArray()) { _, i ->
                sleepDeadline = if (options[i] == 0) 0L else SystemClock.elapsedRealtime() + options[i] * 60000L
                message(if (sleepDeadline == 0L) "Timer off" else "Timer set")
            }.show()
    }
    private fun queueMenu() {
        AlertDialog.Builder(this).setTitle("Playback queue").setSingleChoiceItems(names.toTypedArray(), index) { d, i ->
            if (i != index) {
                save(); index = i; subtitle = null; pointA = -1L; pointB = -1L
                player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build() }
                prepare(if (config.getBoolean("resume",true) && !config.getBoolean("resumeFirst",false)) prefs.getLong(positionKey(),0L) else 0L, true)
            }
            d.dismiss()
        }.setNegativeButton("Close", null).show()
    }
    private fun videoInfo() {
        val p = player ?: return
        val vf = p.videoFormat
        val af = p.audioFormat
        val detail = listOf(
            names[index],
            "Duration: " + duration(p.duration),
            "Video: " + (vf?.sampleMimeType ?: "Unknown"),
            "Resolution: " + (if (vf != null && vf.width > 0 && vf.height > 0) "${vf.width} × ${vf.height}" else "Unknown"),
            "Audio: " + (af?.sampleMimeType ?: "Unknown"),
            "Audio channels: " + (af?.channelCount?.takeIf { it > 0 }?.toString() ?: "Unknown"),
            "Frame rate: " + (vf?.frameRate?.takeIf { it > 0 }?.let { "%.2f fps".format(it) } ?: "Unknown"),
            "Video bitrate: " + (vf?.bitrate?.takeIf { it > 0 }?.let { (it/1000).toString()+" kbps" } ?: "Unknown"),
            "Codec profile: " + (vf?.codecs ?: "Unknown"),
            "Audio sample rate: " + (af?.sampleRate?.takeIf { it > 0 }?.let { it.toString()+" Hz" } ?: "Unknown"),
            "Audio bitrate: " + (af?.bitrate?.takeIf { it > 0 }?.let { (it/1000).toString()+" kbps" } ?: "Unknown")
        ).joinToString("\n")
        AlertDialog.Builder(this).setTitle("Video information").setMessage(detail).setPositiveButton("OK", null).show()
    }
    private fun audioMenu() {
        AlertDialog.Builder(this).setTitle("Audio").setItems(arrayOf("Audio tracks", "Equalizer presets", "Mute / unmute")) { _, i ->
            when (i) {
                0 -> chooseTrack(C.TRACK_TYPE_AUDIO)
                1 -> equalizerMenu()
                2 -> player?.let { p -> p.volume = if (p.volume == 0f) 1f else 0f; message(if (p.volume == 0f) "Muted" else "Unmuted") }
            }
        }.show()
    }
    private fun equalizerMenu() {
        val session = player?.audioSessionId ?: return
        if (session <= 0) { message("Audio session is not ready"); return }
        try {
            val eq = equalizer ?: Equalizer(0, session).also { equalizer = it }
            val count = eq.numberOfPresets.toInt()
            val choices = listOf("Off") + (0 until count).map { eq.getPresetName(it.toShort()) }
            AlertDialog.Builder(this).setTitle("Equalizer")
                .setSingleChoiceItems(choices.toTypedArray(), (equalizerPreset + 1).coerceIn(0, choices.lastIndex)) { d, i ->
                    try {
                        if (i == 0) eq.enabled = false else { eq.usePreset((i - 1).toShort()); eq.enabled = true }
                        equalizerPreset = i - 1
                    } catch (_: Exception) { message("Equalizer unavailable") }
                    d.dismiss()
                }.setNegativeButton("Cancel", null).show()
        } catch (_: Exception) { message("Equalizer is not supported on this device") }
    }
    private fun applySubtitleStyle() {
        surface.subtitleView?.let { view ->
            view.setApplyEmbeddedStyles(false)
            view.setApplyEmbeddedFontSizes(false)
            view.setStyle(CaptionStyleCompat(subtitleColor, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null))
            view.setFractionalTextSize(subtitleSize)
            view.setBottomPaddingFraction(subtitleBottom)
        }
    }
    private fun subtitleAppearance() {
        val panel = column().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
        panel.addView(text("Text size", 14))
        val sizes = SeekBar(this).apply { max = 80; progress = (subtitleSize * 1000).toInt().coerceIn(20, 100) - 20 }
        panel.addView(sizes)
        panel.addView(text("Vertical position", 14))
        val position = SeekBar(this).apply { max = 40; progress = (subtitleBottom * 100).toInt().coerceIn(0, 40) }
        panel.addView(position)
        val color = Spinner(this).apply {
            adapter = ArrayAdapter(this@PlayerActivity, android.R.layout.simple_spinner_dropdown_item, listOf("White", "Light gray", "Black"))
            setSelection(when (subtitleColor) { Color.LTGRAY -> 1; Color.BLACK -> 2; else -> 0 })
        }
        panel.addView(color)
        AlertDialog.Builder(this).setTitle("Subtitle appearance").setView(panel).setPositiveButton("Apply") { _, _ ->
            subtitleSize = (sizes.progress + 20) / 1000f
            subtitleBottom = position.progress / 100f
            subtitleColor = listOf(Color.WHITE, Color.LTGRAY, Color.BLACK)[color.selectedItemPosition.coerceIn(0, 2)]
            prefs.edit().putFloat("subtitleSize", subtitleSize).putFloat("subtitleBottom", subtitleBottom).putInt("subtitleColor", subtitleColor).apply()
            applySubtitleStyle()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun stopBoost() {
        if (speedBoost) { speedBoost = false; player?.setPlaybackSpeed(speed) }
    }
    private fun pip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) { message("Picture-in-picture unavailable"); return }
        try { showControls(false); unlock.visibility = View.GONE; enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        catch (_: Exception) { showControls(true); message("Picture-in-picture unavailable") }
    }
    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) { super.onPictureInPictureModeChanged(inPip, config); gestureLayer.visibility = if (inPip) View.GONE else View.VISIBLE; hint.visibility = View.GONE; if (!inPip) { unlock.visibility = if (locked) View.VISIBLE else View.GONE; immersive() }; showControls(!inPip) }
    private fun installGestures() {
        var lastTap = 0L; var lastTapX = 0f
        var x = 0f; var y = 0f; var direction = 0; var startPosition = 0L; var startVolume = 0; var startBrightness = .5f; var target = 0L; var pinched = false; var zoomFactor = 1f
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean { if (locked || !config.getBoolean("pinch",true)) return false; pinched = true; handler.removeCallbacks(holdSpeed); handler.removeCallbacks(singleTap); stopBoost(); zoomFactor = 1f; return true }
            override fun onScale(detector: ScaleGestureDetector): Boolean { zoomFactor *= detector.scaleFactor; if (zoomFactor > 1.15f) setZoom(AspectRatioFrameLayout.RESIZE_MODE_ZOOM) else if (zoomFactor < .85f) setZoom(AspectRatioFrameLayout.RESIZE_MODE_FIT); return true }
        })
        gestureLayer.setOnTouchListener { v, event ->
            val p = player ?: return@setOnTouchListener true
            scale.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x = event.x; y = event.y; direction = 0; pinched = false; seeking = false; startPosition = p.currentPosition; target = startPosition; startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC); startBrightness = window.attributes.screenBrightness.takeIf { it >= 0 } ?: .5f; handler.removeCallbacks(hideControls); if (!locked && config.getBoolean("holdSpeed",true)) handler.postDelayed(holdSpeed, 500L); true }
                MotionEvent.ACTION_MOVE -> {
                    if (locked || pinched || event.pointerCount > 1) return@setOnTouchListener true
                    val dx = event.x - x; val dy = event.y - y
                    if (direction == 0 && maxOf(abs(dx), abs(dy)) > dp(18)) { handler.removeCallbacks(holdSpeed); stopBoost(); direction = if (abs(dx) > abs(dy)) 1 else if (x < v.width / 2f) 2 else 3 }
                    when (direction) {
                        1 -> if (config.getBoolean("seek",true) && p.duration > 0) { seeking = true; target = (startPosition + (dx / v.width.coerceAtLeast(1) * 120000).toLong()).coerceIn(0, p.duration); message("Seek  ${duration(target)}") }
                        2 -> if (config.getBoolean("brightness",true)) { val b = (startBrightness - dy / v.height.coerceAtLeast(1)).coerceIn(.03f, 1f); window.attributes = window.attributes.apply { screenBrightness = b }; message("Brightness  ${(b * 100).roundToInt()}%") }
                        3 -> if (config.getBoolean("volume",true)) { val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); val vol = (startVolume - dy / v.height.coerceAtLeast(1) * max).roundToInt().coerceIn(0, max); audio.setStreamVolume(AudioManager.STREAM_MUSIC, vol, if (config.getBoolean("volumePanel",false)) AudioManager.FLAG_SHOW_UI else 0); message("Volume  ${vol * 100 / max}%") }
                    }; true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(holdSpeed)
                    val boosted = speedBoost; stopBoost()
                    if (!locked && !pinched && !boosted) {
                        if (direction == 1 && seeking) p.seekTo(target)
                        else if (direction == 0) {
                            val now = SystemClock.elapsedRealtime()
                            if (config.getBoolean("doubleTap",true) && now - lastTap < 330L && abs(event.x - lastTapX) < dp(80)) {
                                handler.removeCallbacks(singleTap); lastTap = 0L
                                when { event.x < v.width / 3f -> skip(-skipMs); event.x > v.width * 2f / 3f -> skip(skipMs); else -> if (p.isPlaying) p.pause() else p.play() }
                            } else {
                                lastTap = now; lastTapX = event.x
                                handler.removeCallbacks(singleTap); handler.postDelayed(singleTap, 330L)
                            }
                            v.performClick()
                        }
                    }
                    seeking = false; armHide(); true
                }
                MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(holdSpeed); stopBoost(); seeking = false; armHide(); true }
                else -> true
            }
        }
    }
}
