package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

internal object PlaylistStore {
    data class Video(val uri:String,val title:String)
    private fun prefs(activity:Activity)=activity.options()
    fun names(activity:Activity):List<String> {
        val a=try{JSONArray(prefs(activity).getString("playlist_names","[]"))}catch(_:Exception){JSONArray()}
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { x->x.isNotBlank() } }
    }
    private fun key(name:String)="playlist_"+name
    fun create(activity:Activity,name:String):Boolean {
        val clean=name.trim().take(60)
        if(clean.isEmpty() || names(activity).contains(clean))return false
        val next=names(activity)+clean
        prefs(activity).edit().putString("playlist_names",JSONArray(next).toString()).putString(key(clean),"[]").apply()
        return true
    }
    fun get(activity:Activity,name:String):List<Video> {
        val a=try{JSONArray(prefs(activity).getString(key(name),"[]"))}catch(_:Exception){JSONArray()}
        return (0 until a.length()).mapNotNull { i->
            val j=a.optJSONObject(i) ?: return@mapNotNull null
            val uri=j.optString("uri")
            if(uri.startsWith("content://") || uri.startsWith("file://")) Video(uri,j.optString("title","Video")) else null
        }
    }
    private fun save(activity:Activity,name:String,items:List<Video>) {
        val a=JSONArray()
        items.forEach { a.put(JSONObject().put("uri",it.uri).put("title",it.title)) }
        prefs(activity).edit().putString(key(name),a.toString()).apply()
    }
    fun add(activity:Activity,name:String,uri:Uri,title:String) {
        val current=get(activity,name)
        if(current.none { it.uri==uri.toString() })save(activity,name,current+Video(uri.toString(),title))
    }
    fun remove(activity:Activity,name:String,uri:String){save(activity,name,get(activity,name).filterNot { it.uri==uri })}
    fun delete(activity:Activity,name:String) {
        prefs(activity).edit().putString("playlist_names",JSONArray(names(activity).filterNot { it==name }).toString()).remove(key(name)).apply()
    }
    fun choosePlaylist(activity:Activity,uri:Uri,title:String,created:()->Unit={}) {
        val all=names(activity)
        val choices=all+listOf("+ New playlist")
        AlertDialog.Builder(activity).setTitle("Add to video playlist").setItems(choices.toTypedArray()) { _, i ->
            if (i<all.size) { add(activity,all[i],uri,title);Toast.makeText(activity,"Added to "+all[i],Toast.LENGTH_SHORT).show();created() }
            else {
                val input=EditText(activity).apply {hint="Playlist name";setSingleLine(true)}
                AlertDialog.Builder(activity).setTitle("New video playlist").setView(input)
                    .setPositiveButton("Create") { _,_ ->
                        val name=input.text.toString().trim()
                        if(create(activity,name)) { add(activity,name,uri,title);created() }
                        else Toast.makeText(activity,"Enter a unique name",Toast.LENGTH_SHORT).show()
                    }.setNegativeButton("Cancel",null).show()
            }
        }.show()
    }
}

class PlaylistsActivity : Activity() {
    private lateinit var content:LinearLayout
    private var selectedName:String?=null
    private val addCode=61
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val root=column().apply { background=backdrop() }
        val bar=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(12),dp(16),dp(10))}
        bar.addView(glassButton("‹") { finish() },LinearLayout.LayoutParams(dp(50),dp(48)))
        bar.addView(text("Video Playlists",22,bold=true).apply {setPadding(dp(14),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(glassButton("+ New") {newPlaylist()},LinearLayout.LayoutParams(-2,dp(46)))
        root.addView(bar)
        content=column().apply {setPadding(dp(16),dp(10),dp(16),dp(24))}
        root.addView(ScrollView(this).apply {addView(content)},LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root);safeInsets(root);render()
    }
    private fun row(title:String,detail:String,action:()->Unit) {
        val box=column().apply {background=glass();setPadding(dp(16),dp(16),dp(16),dp(16));setOnClickListener{action()}}
        box.addView(text(title,17,bold=true))
        box.addView(text(detail,13,muted).apply {setPadding(0,dp(5),0,0)})
        content.addView(box,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
    }
    private fun render() {
        content.removeAllViews()
        val playlists=PlaylistStore.names(this)
        if(playlists.isEmpty()) content.addView(text("No playlists yet. Create one, then add local videos.",14,muted))
        playlists.forEach { name -> row(name,PlaylistStore.get(this,name).size.toString()+" videos") {openPlaylist(name)} }
    }
    private fun newPlaylist() {
        val input=EditText(this).apply {hint="Playlist name";setSingleLine(true)}
        AlertDialog.Builder(this).setTitle("New video playlist").setView(input).setPositiveButton("Create") { _,_->
            if(!PlaylistStore.create(this,input.text.toString()))Toast.makeText(this,"Enter a unique name",Toast.LENGTH_SHORT).show()
            render()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun openPlaylist(name:String) {
        selectedName=name
        val entries=PlaylistStore.get(this,name)
        val actions= arrayOf("Play all","Add local video","View & remove videos","Delete playlist")
        AlertDialog.Builder(this).setTitle(name+" ("+entries.size+")").setItems(actions) { _,action ->
            when(action) {
                0 -> playAll(entries)
                1 -> pickVideo()
                2 -> listVideos(name)
                3 -> AlertDialog.Builder(this).setTitle("Delete playlist?").setMessage("The actual video files are not deleted.")
                    .setPositiveButton("Delete") { _,_ -> PlaylistStore.delete(this,name);render() }.setNegativeButton("Cancel",null).show()
            }
        }.show()
    }
    private fun listVideos(name:String) {
        val list=PlaylistStore.get(this,name)
        if(list.isEmpty()){Toast.makeText(this,"No videos added",Toast.LENGTH_SHORT).show();return}
        AlertDialog.Builder(this).setTitle("Tap to play • long-press unavailable").setItems(list.map { it.title }.toTypedArray()) { _,i ->
            val chosen=list[i]
            AlertDialog.Builder(this).setTitle(chosen.title).setItems(arrayOf("Play","Remove from playlist")) { _,action ->
                if(action==0) playAll(list.drop(i)+list.take(i))
                else {PlaylistStore.remove(this,name,chosen.uri);render()}
            }.show()
        }.show()
    }
    private fun playAll(items:List<PlaylistStore.Video>) {
        if(items.isEmpty()) {Toast.makeText(this,"Playlist is empty",Toast.LENGTH_SHORT).show();return}
        try {
            startActivity(Intent(this,PlayerActivity::class.java).apply {
                data=Uri.parse(items.first().uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra("title",items.first().title)
                putStringArrayListExtra("queue",ArrayList(items.map {it.uri}))
                putStringArrayListExtra("titles",ArrayList(items.map {it.title}))
            })
        } catch(_:Exception){Toast.makeText(this,"Cannot open that video",Toast.LENGTH_SHORT).show()}
    }
    private fun pickVideo() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type="video/*";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        },addCode) }catch(_:Exception){Toast.makeText(this,"File picker unavailable",Toast.LENGTH_SHORT).show()}
    }
    @Deprecated("Document picker compatibility")
    override fun onActivityResult(code:Int,result:Int,data:Intent?) {
        super.onActivityResult(code,result,data)
        if(code!=addCode || result!=RESULT_OK)return
        val uri=data?.data?.takeIf {it.scheme=="content"} ?: return
        try {contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}
        val name=try{contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {if(it.moveToFirst())it.getString(0) else null}}catch(_:Exception){null}
        selectedName?.let {PlaylistStore.add(this,it,uri,name ?: "Video")}
        render()
    }
}