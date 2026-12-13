package com.chomu.player

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.concurrent.Executors

@UnstableApi
class EditorActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var source: Uri
    private lateinit var image: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var message: TextView
    private lateinit var saveCover: Button
    private lateinit var saveClip: Button
    private var length = 0L
    private var at = 0L
    private var from = 0L
    private var to = 0L
    private var working = false
    private var transformer: Transformer? = null
    private var temp: File? = null
    private var frameRequest = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        source = intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" } ?: run { finish();return }
        length = intent.getLongExtra("duration",0L).coerceAtLeast(0)
        at = intent.getLongExtra("position",0L).coerceIn(0L,length.coerceAtLeast(1L))
        from = state?.getLong("from") ?: 0L
        to = state?.getLong("to") ?: length
        val root = column().apply { background = backdrop() }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12),dp(10),dp(12),dp(10)) }
        bar.addView(glassButton("‹") { finish() },LinearLayout.LayoutParams(dp(48),dp(48)))
        bar.addView(text("Cover & Trim",22,bold=true).apply { setPadding(dp(16),0,0,0) })
        root.addView(bar)
        val fields=column().apply { setPadding(dp(18),dp(12),dp(18),dp(24)) }
        root.addView(ScrollView(this).apply { addView(fields) },LinearLayout.LayoutParams(-1,0,1f))
        fields.addView(text("Cover image",18,bold=true))
        image=ImageView(this).apply { scaleType=ImageView.ScaleType.FIT_CENTER; background=glass() }
        fields.addView(image,LinearLayout.LayoutParams(-1,dp(230)).apply { topMargin=dp(12) })
        val current=text(duration(at),14,muted).apply { gravity=Gravity.CENTER }
        fields.addView(current)
        val frameBar=SeekBar(this).apply { max=1000; progress=toScale(at);isEnabled=length>0 }
        fields.addView(frameBar)
        frameBar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b:SeekBar,p:Int,user:Boolean) { if(user){at=fromScale(p);current.text=duration(at)} }
            override fun onStartTrackingTouch(b:SeekBar){}
            override fun onStopTrackingTouch(b:SeekBar){ loadFrame() }
        })
        saveCover=glassButton("Save frame as JPEG") { chooseFile(41,"image/jpeg","Chomu_Cover.jpg") }
        fields.addView(saveCover,LinearLayout.LayoutParams(-1,dp(54)))
        fields.addView(text("Trim MP4",18,bold=true).apply { setPadding(0,dp(28),0,dp(10)) })
        val beginLabel=text("Start: "+duration(from),14)
        fields.addView(beginLabel)
        val begin=SeekBar(this).apply { max=1000;progress=toScale(from);isEnabled=length>0 };fields.addView(begin)
        val endLabel=text("End: "+duration(to),14)
        fields.addView(endLabel)
        val end=SeekBar(this).apply { max=1000;progress=toScale(to);isEnabled=length>0 };fields.addView(end)
        begin.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b:SeekBar,p:Int,user:Boolean){if(user){from=fromScale(p).coerceAtMost((to-1000).coerceAtLeast(0));beginLabel.text="Start: "+duration(from)}}
            override fun onStartTrackingTouch(b:SeekBar){}
            override fun onStopTrackingTouch(b:SeekBar){}
        })
        end.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b:SeekBar,p:Int,user:Boolean){if(user){to=fromScale(p).coerceAtLeast((from+1000).coerceAtMost(length));endLabel.text="End: "+duration(to)}}
            override fun onStartTrackingTouch(b:SeekBar){}
            override fun onStopTrackingTouch(b:SeekBar){}
        })
        saveClip=glassButton("Export selected segment") {
            if(length<=0 || to<=from+500) Toast.makeText(this,"Choose a valid segment",Toast.LENGTH_SHORT).show()
            else chooseFile(42,"video/mp4","Chomu_Trim.mp4")
        }
        fields.addView(saveClip,LinearLayout.LayoutParams(-1,dp(54)))
        fields.addView(text("Keep this screen open until the export finishes. Processing is completely offline. Format support varies by device.",12,muted).apply{setPadding(0,dp(12),0,0)})
        val footer=column().apply { background=glass(true);setPadding(dp(18),dp(8),dp(18),dp(12)) }
        progress=ProgressBar(this).apply { visibility=View.GONE };footer.addView(progress)
        message=text("",14,muted);footer.addView(message);root.addView(footer)
        setContentView(root);safeInsets(root);loadFrame()
    }
    private fun toScale(t:Long)=if(length>0) (t*1000/length).toInt().coerceIn(0,1000) else 0
    private fun fromScale(p:Int)=if(length>0) length*p/1000 else 0L
    private fun busy(b:Boolean,status:String) {
        working=b;progress.visibility=if(b) View.VISIBLE else View.GONE
        saveCover.isEnabled=!b;saveClip.isEnabled=!b;message.text=status
    }
    private fun loadFrame() {
        val token=++frameRequest;val time=at
        worker.execute {
            val bitmap=try {
                val r=MediaMetadataRetriever()
                try{
                    r.setDataSource(this,source)
                    if(Build.VERSION.SDK_INT>=27) r.getScaledFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,640,360)
                    else r.getFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {r.release()}
            } catch(_:Exception){null}
            main.post { if(!isDestroyed && token==frameRequest && bitmap!=null) image.setImageBitmap(bitmap) else bitmap?.recycle() }
        }
    }
    private fun chooseFile(code:Int,mime:String,title:String) {
        if(working)return
        try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE);type=mime;putExtra(Intent.EXTRA_TITLE,title)
        },code) } catch(_:Exception){ message.text="File picker unavailable" }
    }
    @Deprecated("Uses Android's document picker")
    override fun onActivityResult(code:Int,result:Int,data:Intent?) {
        super.onActivityResult(code,result,data)
        if(result!=RESULT_OK) return
        val output=data?.data ?: return
        if(code==41) exportCover(output)
        else if(code==42) exportVideo(output)
    }
    private fun exportCover(output:Uri) {
        busy(true,"Saving selected frame…");val time=at
        worker.execute {
            val error=try {
                val r=MediaMetadataRetriever()
                try {
                    r.setDataSource(this,source)
                    val frame=r.getFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: error("Frame unavailable")
                    try {
                        contentResolver.openOutputStream(output,"w")?.use { check(frame.compress(Bitmap.CompressFormat.JPEG,95,it)) } ?: error("Destination unavailable")
                    } finally { frame.recycle() }
                } finally {r.release()}
                null
            } catch(e:Exception){e.message ?: "Unsupported video"}
            main.post { if(!isDestroyed)busy(false,if(error==null)"Cover saved" else "Save failed: "+error) }
        }
    }
    private fun exportVideo(output:Uri) {
        busy(true,"Exporting MP4…")
        val file=File(cacheDir,"chomu_trim_"+System.currentTimeMillis()+".mp4");temp=file
        try {
            val item=MediaItem.Builder().setUri(source).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build()
            ).build()
            transformer=Transformer.Builder(this).addListener(object:Transformer.Listener {
                override fun onCompleted(composition:Composition,result:ExportResult) { copyOutput(file,output) }
                override fun onError(composition:Composition,result:ExportResult,error:ExportException) {
                    file.delete();temp=null;transformer=null
                    busy(false,"Export failed: "+(error.message ?: "Device does not support this media"))
                }
            }).build()
            transformer!!.start(EditedMediaItem.Builder(item).build(),file.absolutePath)
        } catch(e:Exception){file.delete();temp=null;transformer=null;busy(false,"Export failed: "+e.message)}
    }
    private fun copyOutput(file:File,output:Uri) {
        message.text="Writing output…"
        worker.execute {
            val err=try {
                contentResolver.openOutputStream(output,"w")?.use { target -> file.inputStream().use {it.copyTo(target,128*1024)} } ?: error("Could not open destination")
                null
            }catch(e:Exception){e.message ?: "Write failed"}
            file.delete()
            main.post {temp=null;transformer=null;if(!isDestroyed)busy(false,if(err==null)"Trimmed MP4 saved" else "Save failed: "+err)}
        }
    }
    override fun onSaveInstanceState(out:Bundle){out.putLong("from",from);out.putLong("to",to);super.onSaveInstanceState(out)}
    override fun onDestroy(){frameRequest++;transformer?.cancel();temp?.delete();worker.shutdownNow();super.onDestroy()}
}