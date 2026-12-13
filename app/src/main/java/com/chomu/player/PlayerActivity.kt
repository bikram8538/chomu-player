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
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
    private var shouldPlay = true
    private var speed = 1f
    private var repeat = false
    private var locked = false
    private var tracking = false
    private var seeking = false
    private var subtitle: MediaItem.SubtitleConfiguration? = null
    private var pickerPlaying = false
    private var zoomMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private val currentUri get() = Uri.parse(queue[index])
    private val hideControls = Runnable { if (player?.isPlaying == true && !locked) showControls(false) }
    private val hideHint = Runnable { hint.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() { updateUi(); handler.postDelayed(this, 400) }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val input = intent.data?.takeIf { it.scheme == "content" } ?: run { finish(); return }
        val inputQueue = intent.getStringArrayListExtra("queue").orEmpty()
        val inputNames = intent.getStringArrayListExtra("titles").orEmpty()
        inputQueue.forEachIndexed { i, uri -> if (Uri.parse(uri).scheme == "content") { queue.add(uri); names.add(inputNames.getOrNull(i) ?: "Video") } }
        if (!queue.contains(input.toString())) { queue = arrayListOf(input.toString()); names = arrayListOf(intent.getStringExtra("title") ?: "Video") }
        index = (state?.getInt("index") ?: queue.indexOf(input.toString())).coerceIn(0, queue.lastIndex)
        resumeAt = state?.getLong("position") ?: prefs.getLong(positionKey(), 0L)
        shouldPlay = state?.getBoolean("playing") ?: true
        speed = state?.getFloat("speed") ?: 1f
        zoomMode = state?.getInt("zoom") ?: AspectRatioFrameLayout.RESIZE_MODE_FIT
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        makeUi(); immersive()
    }
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 12f; minWidth = 0; minimumWidth = 0; setPadding(dp(9), 0, dp(9), 0)
        setOnClickListener { action(); armHide() }
    }
    private fun buttonRow(vararg buttons: Button) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; buttons.forEach { addView(it, LinearLayout.LayoutParams(0, dp(48), 1f)) }
    }
    private fun makeUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = PlayerView(this).apply { useController = false; resizeMode = zoomMode; setShutterBackgroundColor(Color.BLACK); setKeepContentOnPlayerReset(false) }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        gestureLayer = View(this).apply { contentDescription = "Video gestures: tap controls, swipe brightness, volume or seek"; isClickable = true }
        root.addView(gestureLayer, FrameLayout.LayoutParams(-1, -1)); installGestures()
        top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(0xC0101722.toInt()); setPadding(dp(6), dp(3), dp(8), dp(3)) }
        top.addView(button("Back") { finish() })
        title = text(names[index], 16, bold = true).apply { maxLines = 2 }
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("Audio") { chooseTrack(C.TRACK_TYPE_AUDIO) }); top.addView(button("Subs") { subtitlesMenu() })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        bottom = column().apply { setBackgroundColor(0xD0101722.toInt()); setPadding(dp(10), dp(8), dp(10), dp(6)) }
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
        bottom.addView(buttonRow(button("Prev") { changeVideo(-1) }, button("−10s") { skip(-10000) }, toggle, button("+10s") { skip(10000) }, button("Next") { changeVideo(1) }))
        bottom.addView(buttonRow(button("Speed") { chooseSpeed() }, button("Fit") { cycleZoom() }, button("Rotate") { rotate() }, button("Lock") { lock() }, button("More") { more() }))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        hint = text("", 19, Color.WHITE, true).apply { background = round(0xD01C2737.toInt()); setPadding(dp(22), dp(14), dp(22), dp(14)); gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        unlock = button("Unlock") { locked = false; unlock.visibility = View.GONE; showControls(true) }.apply { visibility = View.GONE }
        root.addView(unlock, FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
        setContentView(root); safeInsets(root)
    }
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onStart() {
        super.onStart()
        if (!::surface.isInitialized || player != null) return
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        val p = ExoPlayer.Builder(this, renderers).build()
        player = p; surface.player = p
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.setHandleAudioBecomingNoisy(true)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { updateUi(); if (isPlaying) armHide() else if (!locked && !isInPictureInPictureMode) showControls(true) }
            override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) { prefs.edit().remove(positionKey()).apply(); if (!repeat && index < queue.lastIndex) changeVideo(1) }; updateUi() }
            override fun onPlayerError(error: PlaybackException) { showControls(true); Toast.makeText(this@PlayerActivity, "Unable to play this video: ${error.errorCodeName}", Toast.LENGTH_LONG).show() }
        })
        prepare(resumeAt, shouldPlay); handler.post(ticker)
    }
    private fun prepare(position: Long, play: Boolean) {
        val p = player ?: return
        val builder = MediaItem.Builder().setUri(currentUri).setMediaId(currentUri.toString())
        subtitle?.let { builder.setSubtitleConfigurations(listOf(it)) }
        p.setMediaItem(builder.build(), position.coerceAtLeast(0)); p.setPlaybackSpeed(speed)
        p.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.prepare(); p.playWhenReady = play; title.text = names[index]; updateUi()
    }
    private fun positionKey() = "position:${queue[index]}"
    private fun save() {
        if (queue.isEmpty()) return
        player?.let { p -> resumeAt = if (p.playbackState == Player.STATE_ENDED) 0L else p.currentPosition; shouldPlay = p.playWhenReady; prefs.edit().putLong(positionKey(), resumeAt).apply() }
    }
    override fun onPause() { save(); super.onPause() }
    override fun onStop() {
        save(); handler.removeCallbacks(ticker); handler.removeCallbacks(hideControls)
        if (::surface.isInitialized) surface.player = null
        player?.release(); player = null; super.onStop()
    }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); player?.release(); player = null; super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { save(); outState.putInt("index", index); outState.putLong("position", resumeAt); outState.putBoolean("playing", shouldPlay); outState.putFloat("speed", speed); outState.putInt("zoom", zoomMode); super.onSaveInstanceState(outState) }
    private fun updateUi() {
        val p = player ?: return
        val d = p.duration.coerceAtLeast(0)
        if (!tracking && !seeking) { seek.progress = if (d > 0) (p.currentPosition.coerceIn(0, d) * 1000 / d).toInt() else 0; clock.text = "${duration(p.currentPosition)} / ${duration(d)}" }
        toggle.text = if (p.isPlaying) "Pause" else "Play"
        window.setFlags(if (p.isPlaying) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0, WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private fun changeVideo(delta: Int) {
        val target = index + delta
        if (target !in queue.indices) { message("No ${if (delta > 0) "next" else "previous"} video"); return }
        save(); index = target; subtitle = null; resumeAt = prefs.getLong(positionKey(), 0L); shouldPlay = true
        player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build() }
        prepare(resumeAt, true)
    }
    private fun skip(delta: Long) { player?.let { p -> if (p.duration > 0) { val t = (p.currentPosition + delta).coerceIn(0, p.duration); p.seekTo(t); message(duration(t)) } } }
    private fun showControls(show: Boolean) {
        val visible = show && !locked && !isInPictureInPictureMode
        top.visibility = if (visible) View.VISIBLE else View.GONE; bottom.visibility = top.visibility
        if (visible) armHide() else handler.removeCallbacks(hideControls)
    }
    private fun armHide() { handler.removeCallbacks(hideControls); if (!tracking && !locked && player?.isPlaying == true) handler.postDelayed(hideControls, 5000) }
    private fun message(value: String) { if (isInPictureInPictureMode) return; hint.text = value; hint.visibility = View.VISIBLE; handler.removeCallbacks(hideHint); handler.postDelayed(hideHint, 800) }
    private fun lock() { locked = true; showControls(false); unlock.visibility = View.VISIBLE; message("Controls locked") }
    private fun rotate() { requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    private fun setZoom(mode: Int) { zoomMode = mode; surface.resizeMode = mode; message(when (mode) { AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"; AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Stretch"; else -> "Fit" }) }
    private fun cycleZoom() { setZoom(when (zoomMode) { AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }) }
    private fun chooseSpeed() {
        val values = floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        AlertDialog.Builder(this).setTitle("Playback speed").setSingleChoiceItems(values.map { "${it}×" }.toTypedArray(), values.indexOfFirst { it == speed }) { d, i -> speed = values[i]; player?.setPlaybackSpeed(speed); d.dismiss(); armHide() }.setNegativeButton("Cancel", null).show()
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
        AlertDialog.Builder(this).setTitle("Subtitles").setItems(arrayOf("Select subtitle track", "Open local subtitle file", "Remove external subtitle")) { _, i ->
            when (i) { 0 -> chooseTrack(C.TRACK_TYPE_TEXT); 1 -> pickSubtitle(); 2 -> { val p = player ?: return@setItems; val pos = p.currentPosition; val play = p.playWhenReady; subtitle = null; prepare(pos, play) } }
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
        AlertDialog.Builder(this).setTitle("Playback").setItems(arrayOf(if (repeat) "Repeat: on" else "Repeat: off", "Picture-in-picture", "Start from beginning")) { _, i ->
            when (i) { 0 -> { repeat = !repeat; player?.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; message(if (repeat) "Repeat on" else "Repeat off") }; 1 -> pip(); 2 -> player?.seekTo(0) }
        }.show()
    }
    private fun pip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) { message("Picture-in-picture unavailable"); return }
        try { showControls(false); unlock.visibility = View.GONE; enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        catch (_: Exception) { showControls(true); message("Picture-in-picture unavailable") }
    }
    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) { super.onPictureInPictureModeChanged(inPip, config); gestureLayer.visibility = if (inPip) View.GONE else View.VISIBLE; hint.visibility = View.GONE; if (!inPip) { unlock.visibility = if (locked) View.VISIBLE else View.GONE; immersive() }; showControls(!inPip) }
    private fun installGestures() {
        var x = 0f; var y = 0f; var direction = 0; var startPosition = 0L; var startVolume = 0; var startBrightness = .5f; var target = 0L; var pinched = false; var zoomFactor = 1f
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean { if (locked) return false; pinched = true; zoomFactor = 1f; return true }
            override fun onScale(detector: ScaleGestureDetector): Boolean { zoomFactor *= detector.scaleFactor; if (zoomFactor > 1.15f) setZoom(AspectRatioFrameLayout.RESIZE_MODE_ZOOM) else if (zoomFactor < .85f) setZoom(AspectRatioFrameLayout.RESIZE_MODE_FIT); return true }
        })
        gestureLayer.setOnTouchListener { v, event ->
            val p = player ?: return@setOnTouchListener true
            scale.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x = event.x; y = event.y; direction = 0; pinched = false; seeking = false; startPosition = p.currentPosition; target = startPosition; startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC); startBrightness = window.attributes.screenBrightness.takeIf { it >= 0 } ?: .5f; handler.removeCallbacks(hideControls); true }
                MotionEvent.ACTION_MOVE -> {
                    if (locked || pinched || event.pointerCount > 1) return@setOnTouchListener true
                    val dx = event.x - x; val dy = event.y - y
                    if (direction == 0 && maxOf(abs(dx), abs(dy)) > dp(18)) direction = if (abs(dx) > abs(dy)) 1 else if (x < v.width / 2f) 2 else 3
                    when (direction) {
                        1 -> if (p.duration > 0) { seeking = true; target = (startPosition + (dx / v.width.coerceAtLeast(1) * 120000).toLong()).coerceIn(0, p.duration); message("Seek  ${duration(target)}") }
                        2 -> { val b = (startBrightness - dy / v.height.coerceAtLeast(1)).coerceIn(.03f, 1f); window.attributes = window.attributes.apply { screenBrightness = b }; message("Brightness  ${(b * 100).roundToInt()}%") }
                        3 -> { val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); val vol = (startVolume - dy / v.height.coerceAtLeast(1) * max).roundToInt().coerceIn(0, max); audio.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0); message("Volume  ${vol * 100 / max}%") }
                    }; true
                }
                MotionEvent.ACTION_UP -> { if (!locked && !pinched) { if (direction == 1 && seeking) p.seekTo(target) else if (direction == 0) { v.performClick(); showControls(top.visibility != View.VISIBLE) } }; seeking = false; armHide(); true }
                MotionEvent.ACTION_CANCEL -> { seeking = false; armHide(); true }
                else -> true
            }
        }
    }
}
