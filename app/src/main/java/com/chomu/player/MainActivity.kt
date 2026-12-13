package com.chomu.player

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    data class Video(val uri: Uri, val name: String, val folder: String, val folderKey: String, val duration: Long, val size: Long, val date: Long, val width: Int, val height: Int, val mime: String)
    private data class Entry(val title: String, val detail: String, val folderKey: String? = null, val video: Video? = null, val section: Boolean = false)
    private val scanner = Executors.newSingleThreadExecutor()
    private val thumbnails = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val prefs by lazy { options() }
    private val playback by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private var videos = emptyList<Video>()
    private var entries = emptyList<Entry>()
    private var queue = emptyList<Video>()
    private var folder: String? = null
    private var tab = "library"
    private var filter = ""
    private lateinit var grid: GridView
    private lateinit var adapter: BaseAdapter
    private lateinit var heading: TextView
    private lateinit var status: TextView
    private lateinit var continueButton: Button
    private lateinit var accessButton: Button
    private lateinit var scanFolderButton: Button
    private var generation = 0
    private var lastScanTime = 0L
    private var lastScanConfig = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        folder = state?.getString("folder")
        tab = state?.getString("tab") ?: "library"
        val root = column().apply { background = backdrop() }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12),dp(6),dp(12),dp(4)) }
        val brand = column().apply {
            addView(text("CHOMU", 21, accent, true).apply { letterSpacing = .12f })
            addView(text("OFFLINE PLAYER", 9, muted, true).apply { letterSpacing = .08f })
        }
        top.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        val searchRow=column().apply { setPadding(dp(12),dp(2),dp(12),dp(4)); visibility=View.GONE }
        val search=EditText(this).apply {
            hint="Search videos or folders"; setSingleLine(true); textSize=15f
            setTextColor(Color.WHITE);setHintTextColor(muted)
            background=glass(); setPadding(dp(14),dp(7),dp(14),dp(7))
        }
        searchRow.addView(search,LinearLayout.LayoutParams(-1,dp(43)))
        top.addView(iconButton(android.R.drawable.ic_menu_search,"Search") {
            searchRow.visibility=if(searchRow.visibility==View.VISIBLE)View.GONE else View.VISIBLE
            if(searchRow.visibility==View.VISIBLE){
                search.requestFocus()
                search.post { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search,InputMethodManager.SHOW_IMPLICIT) }
            } else {
                search.setText("")
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken,0)
            }
        },LinearLayout.LayoutParams(dp(40),dp(40)).apply{marginEnd=dp(4)})
        top.addView(iconButton(android.R.drawable.ic_menu_rotate,"Check for updates") {GithubUpdater.check(this,true)},
            LinearLayout.LayoutParams(dp(40),dp(40)).apply{marginEnd=dp(4)})
        top.addView(iconButton(android.R.drawable.ic_menu_sort_by_size,"View and sort") {showViewOptions()},
            LinearLayout.LayoutParams(dp(40),dp(40)).apply{marginEnd=dp(4)})
        top.addView(iconButton(android.R.drawable.ic_menu_preferences,"Settings") {
            startActivity(Intent(this@MainActivity,SettingsActivity::class.java))
        },LinearLayout.LayoutParams(dp(40),dp(40)))
        root.addView(top)
        root.addView(searchRow)
        val shortcuts=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(10),0,dp(10),dp(3))}
        fun nav(label:String, symbol:String, action:()->Unit) {
            val active=(label=="Library"&&tab=="library")||(label=="Recent"&&tab=="recent")||(label=="Saved"&&tab=="favorites")
            val view=text(symbol+"  "+label,12,if(active) Color.WHITE else muted,active).apply {
                gravity=Gravity.CENTER; background=glass(radius=12); minHeight=dp(36)
                setPadding(dp(12),dp(5),dp(12),dp(5))
                contentDescription=label; setOnClickListener {action()}
            }
            shortcuts.addView(view,LinearLayout.LayoutParams(-2,dp(38)).apply {marginEnd=dp(6)})
        }
        nav("Library","▤"){tab="library";folder=null;render()}
        nav("Recent","◷"){tab="recent";folder=null;render()}
        nav("Saved","☆"){tab="favorites";folder=null;render()}
        nav("Playlists","≡"){startActivity(Intent(this@MainActivity,PlaylistsActivity::class.java))}
        nav("Manager","▥"){startActivity(Intent(this@MainActivity,FolderBrowserActivity::class.java))}
        nav("Open","＋"){pickFile()}
        nav("Refresh","↻"){loadVideos()}
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false; addView(shortcuts)
        },LinearLayout.LayoutParams(-1,dp(42)))
        val titleLine=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(14),dp(4),dp(14),dp(3))}
        heading=text("Videos",17,bold=true).apply {
            setOnClickListener {folder=null;tab="library";render()}
        }
        status=text("",11,muted).apply {gravity=Gravity.END;setPadding(dp(8),0,0,0)}
        titleLine.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        titleLine.addView(status,LinearLayout.LayoutParams(-2,-2))
        root.addView(titleLine)
        continueButton=glassButton("▶  Continue") {
            videos.maxByOrNull {recent(it)}?.takeIf {recent(it)>0L}?.let {play(it.uri,it.name,listOf(it))}
        }.apply {textSize=12f;minHeight=0;setPadding(dp(8),0,dp(8),0)}
        root.addView(continueButton,LinearLayout.LayoutParams(-1,dp(36)).apply {setMargins(dp(12),0,dp(12),dp(3))})
        accessButton=glassButton("Allow video access") {requestAccess()}
        root.addView(accessButton,LinearLayout.LayoutParams(-1,dp(38)).apply {setMargins(dp(12),0,dp(12),dp(3))})
        scanFolderButton=glassButton("Allow automatic hidden-folder scan") {DeviceVideoScanner.prompt(this)}
        root.addView(scanFolderButton,LinearLayout.LayoutParams(-1,dp(38)).apply {setMargins(dp(12),0,dp(12),dp(3))})
        grid = GridView(this).apply {
            numColumns = 1; verticalSpacing = dp(3); horizontalSpacing = dp(5); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(dp(9), dp(2), dp(9), dp(9)); clipToPadding = false
            selector = android.graphics.drawable.ColorDrawable(0x22FFFFFF)
        }
        adapter = object : BaseAdapter() {
            override fun getCount() = entries.size
            override fun getItem(position: Int) = entries[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View = entryView(entries[position])
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ -> entries.getOrNull(position)?.let { e ->
            if (e.video != null) play(e.video.uri,e.video.name,queue)
            else if (e.folderKey != null) { folder = e.folderKey; render() }
        } }
        grid.setOnItemLongClickListener { _,_,position,_ -> entries.getOrNull(position)?.video?.let { showVideoMenu(it); true } ?: false }
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { filter = s.toString(); render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        setContentView(root); safeInsets(root)
        render()
        handleViewIntent(intent)
        if (!hasPermission() && intent.action != Intent.ACTION_VIEW) requestAccess()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleViewIntent(intent) }
    private fun handleViewIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) intent.data?.takeIf { it.scheme == "content" }?.let { play(it,nameOf(it),emptyList()) }
    }
    private fun hasPermission(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 -> checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 -> checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else -> checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    private fun iconButton(iconId:Int, label:String, click:()->Unit):ImageButton =
        ImageButton(this).apply {
            setImageResource(iconId)
            imageTintList=android.content.res.ColorStateList.valueOf(Color.WHITE)
            background=glass(radius=12); scaleType=ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10),dp(10),dp(10),dp(10))
            contentDescription=label; tooltipText=label; setOnClickListener {click()}
        }
    private fun requestAccess() {
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(permissions,11)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults); if (requestCode == 11) loadVideos()
    }
    override fun onResume() {
        super.onResume()
        GithubUpdater.check(this)
        if(!::grid.isInitialized) return
        val state=prefs.getBoolean("showHidden",false).toString()+":"+DeviceVideoScanner.hasBroadAccess()+":"+hasPermission()
        if(state!=lastScanConfig || System.currentTimeMillis()-lastScanTime>60000L) loadVideos()
        else render()
    }
    private fun pickScanFolder() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, 14) } catch (_:Exception) {Toast.makeText(this,"Folder picker unavailable",Toast.LENGTH_LONG).show()}
    }
    private fun loadVideos() {
        val current=++generation
        val showHidden=prefs.getBoolean("showHidden",false)
        val mediaAccess=hasPermission()
        val trees=LocalFolderScanner.granted(this)
        val broad=DeviceVideoScanner.hasBroadAccess()
        if(!mediaAccess && trees.isEmpty() && !broad) {
            videos=emptyList();render()
            if(showHidden) status.text="Choose a local folder to discover hidden or .nomedia videos."
            return
        }
        lastScanTime=System.currentTimeMillis()
        lastScanConfig=showHidden.toString()+":"+broad+":"+mediaAccess
        status.text="Scanning local folders…"
        scanner.execute {
            val indexed=linkedMapOf<String,Video>()
            var mediaFailed=false
            if(mediaAccess) {
                val base=if(Build.VERSION.SDK_INT>=29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                    else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val columns=mutableListOf(
                    MediaStore.Video.Media._ID,MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME,MediaStore.Video.Media.BUCKET_ID,
                    MediaStore.Video.Media.DURATION,MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.DATE_MODIFIED,MediaStore.Video.Media.WIDTH,
                    MediaStore.Video.Media.HEIGHT,MediaStore.Video.Media.MIME_TYPE
                )
                if(Build.VERSION.SDK_INT>=29) {
                    columns.add(MediaStore.MediaColumns.RELATIVE_PATH)
                    columns.add(MediaStore.MediaColumns.VOLUME_NAME)
                }
                try {
                    contentResolver.query(base,columns.toTypedArray(),null,null,null)?.use { c ->
                        while(c.moveToNext()) {
                            val name=c.getString(1) ?: "Video"
                            val folderName=c.getString(2) ?: "Other"
                            val relative=if(Build.VERSION.SDK_INT>=29) c.getString(10) else null
                            val volume=if(Build.VERSION.SDK_INT>=29) c.getString(11) else null
                            if(!showHidden && LocalFolderScanner.pathHasHiddenSegment(relative ?: "",name)) continue
                            val itemBase=if(Build.VERSION.SDK_INT>=29 && !volume.isNullOrEmpty())
                                MediaStore.Video.Media.getContentUri(volume) else base
                            val fileUri=ContentUris.withAppendedId(itemBase,c.getLong(0))
                            val fallback=(volume ?: "")+":"+(c.getString(3) ?: (relative ?: folderName))
                            val group=LocalFolderScanner.mediaFolderKey(volume,relative) ?: fallback
                            val video=Video(fileUri,name,folderName,group,c.getLong(4),c.getLong(5),
                                c.getLong(6),c.getInt(7),c.getInt(8),c.getString(9) ?: "video")
                            val key=LocalFolderScanner.mediaCanonical(volume,relative,name) ?: "media:"+fileUri
                            indexed[key]=video
                        }
                    }
                }catch(_:Exception){mediaFailed=true}
            }
            val full=if(broad && showHidden) DeviceVideoScanner.scan(this)
                else DeviceVideoScanner.Result(emptyList(),0,false,0)
            val treeData=if(!broad || !showHidden) LocalFolderScanner.scan(this,showHidden)
                else LocalFolderScanner.ScanResult(emptyList(),0,0,emptySet(),false)
            if(!showHidden && treeData.suppressedFolders.isNotEmpty()) {
                val blocked=treeData.suppressedFolders
                indexed.entries.removeAll { (_,video) ->
                    blocked.any { key->video.folderKey==key || video.folderKey.startsWith(key+"/") }
                }
            }
            var fromDevice=0
            full.clips.forEach { v ->
                if(!indexed.containsKey(v.canonical)) {
                    indexed[v.canonical]=Video(v.uri,v.name,v.folder,v.group,0L,v.bytes,v.modified,0,0,"video/*")
                    fromDevice++
                }
            }
            var fromFolders=0
            treeData.files.forEach { video ->
                val key=video.canonicalKey ?: "saf:"+video.uri
                if(!indexed.containsKey(key)) {
                    indexed[key]=Video(video.uri,video.name,video.folder,video.folderKey,
                        video.duration,video.size,video.modifiedSeconds,video.width,video.height,video.mime)
                    fromFolders++
                }
            }
            runOnUiThread {
                if(!isDestroyed && !isFinishing && current==generation) {
                    videos=indexed.values.toList()
                    render()
                    val notes=mutableListOf<String>()
                    if(showHidden) {
                        if(broad) notes.add("$fromDevice hidden or unindexed videos found")
                        else if(trees.isEmpty()) notes.add("Allow all files access for hidden folders")
                        else notes.add(fromFolders.toString()+" videos outside media index")
                    }
                    if(mediaFailed || treeData.errorFolders>0) notes.add("Some folders could not be scanned")
                    if(treeData.limitReached || full.limited) notes.add("Scan limit reached")
                    if(full.inaccessible>0) notes.add("Some protected folders skipped")
                    if(notes.isNotEmpty()) status.text=notes.joinToString(" • ")
                }
            }
        }
    }
    private fun recent(v: Video) = playback.getLong("recent:" + v.uri,0L)
    private fun position(v: Video) = playback.getLong("position:" + v.uri,0L)
    private fun favorites() = prefs.getStringSet("favorites",emptySet()).orEmpty()
    private fun sortedVideos(list: List<Video>): List<Video> {
        val sorted = when(prefs.getString("sort","date")) {
            "title" -> list.sortedBy { it.name.lowercase() }
            "played" -> list.sortedBy { recent(it) }
            "status" -> list.sortedWith(compareBy<Video> { position(it)>0L }.thenBy { recent(it) })
            "duration" -> list.sortedBy { it.duration }
            "size" -> list.sortedBy { it.size }
            "resolution" -> list.sortedBy { it.width.toLong()*it.height }
            "path" -> list.sortedBy { (it.folderKey+"/"+it.name).lowercase() }
            "type" -> list.sortedBy { it.name.substringAfterLast('.',it.mime).lowercase() }
            else -> list.sortedBy { it.date }
        }
        return if (prefs.getBoolean("descending",true)) sorted.asReversed() else sorted
    }
    private fun render() {
        if (!::grid.isInitialized) return
        val mode = prefs.getString("viewMode","folders") ?: "folders"
        val gridMode = prefs.getString("layout","list") == "grid" && mode != "grouped"
        grid.numColumns = if (gridMode) 2 else 1
        val ext = prefs.getString("extensions","").orEmpty().split(',').map { it.trim().trimStart('.').lowercase() }.filter { it.isNotBlank() }.toSet()
        val fav = favorites()
        val filtered = videos.filter { v ->
            (folder == null || v.folderKey == folder) &&
                (filter.isBlank() || v.name.contains(filter,true) || v.folder.contains(filter,true)) &&
                (ext.isEmpty() || v.name.substringAfterLast('.',"").lowercase() in ext) &&
                when(tab) { "recent" -> recent(v)>0; "favorites" -> v.uri.toString() in fav; else -> true }
        }
        queue = if(tab == "recent") filtered.sortedByDescending { recent(it) } else sortedVideos(filtered)
        val folderName = videos.firstOrNull { it.folderKey == folder }?.folder
        heading.text = when { folderName != null -> "‹  " + folderName; tab=="recent" -> "Recent"; tab=="favorites" -> "Favorites"; else -> "Videos" }
        status.text = "${queue.size} videos"
        accessButton.visibility=if(!hasPermission()&&!DeviceVideoScanner.hasBroadAccess()) View.VISIBLE else View.GONE
        scanFolderButton.visibility=if(prefs.getBoolean("showHidden",false) && !DeviceVideoScanner.hasBroadAccess()) View.VISIBLE else View.GONE
        continueButton.visibility = if(prefs.getBoolean("continue",true) && videos.any { recent(it)>0 }) View.VISIBLE else View.GONE
        val groups = queue.groupBy { it.folderKey }
        entries = when {
            tab=="library" && folder==null && filter.isBlank() && mode=="folders" ->
                groups.map { (key, items) -> Entry(items.first().folder,"${items.size} videos",folderKey=key) }
            tab=="library" && folder==null && filter.isBlank() && mode=="grouped" ->
                groups.flatMap { (key,items) -> listOf(Entry(items.first().folder,"${items.size} videos",folderKey=key,section=true)) + items.map { toEntry(it) } }
            else -> queue.map { toEntry(it) }
        }
        if(entries.isEmpty()) status.text="No matching videos"
        adapter.notifyDataSetChanged()
    }
    private fun toEntry(v: Video): Entry {
        val fields = mutableListOf<String>()
        if (prefs.getBoolean("fieldDuration",true)) fields.add(duration(v.duration))
        if (prefs.getBoolean("fieldSize",true)) fields.add("%.1f MB".format(v.size/1048576.0))
        if (prefs.getBoolean("fieldResolution",false) && v.width>0 && v.height>0) fields.add("${v.width} × ${v.height}")
        val days = prefs.getString("newDays","3")?.toLongOrNull() ?: 3L
        if(days>0 && v.date>0 && System.currentTimeMillis()/1000-v.date in 0..days*86400L) fields.add("NEW")
        if (prefs.getBoolean("lastMarker",true) && position(v)>0) fields.add("Resume ${duration(position(v))}")
        if(v.uri.toString() in favorites()) fields.add("★")
        val name = if(prefs.getBoolean("fieldExtension",true)) v.name else v.name.substringBeforeLast('.',v.name)
        return Entry(name,fields.joinToString("  •  "),video=v)
    }
    private fun entryView(e: Entry): View {
        val compact = grid.numColumns==1
        val row = LinearLayout(this).apply {
            orientation = if(compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL; background = glass(radius=12); setPadding(dp(7),dp(5),dp(7),dp(5))
            minimumHeight = dp(if(e.section)38 else 58)
        }
        val v = e.video
        if(v!=null && prefs.getBoolean("thumbnails",true)) {
            val image = ImageView(this).apply { scaleType=ImageView.ScaleType.CENTER_CROP; background=glass(radius=10); clipToOutline=true; contentDescription="Video thumbnail"; setImageResource(R.drawable.ic_chomu) }
            row.addView(image, if(compact) LinearLayout.LayoutParams(dp(86),dp(52)).apply { marginEnd=dp(9) } else LinearLayout.LayoutParams(-1,dp(86)).apply { bottomMargin=dp(5) })
            showThumbnail(v,image)
        } else {
            row.addView(text(if(v==null) "▱" else "▶",28,accent,true).apply { gravity=Gravity.CENTER },if(compact) LinearLayout.LayoutParams(dp(44),dp(44)) else LinearLayout.LayoutParams(-1,dp(58)))
        }
        val labels=column().apply {
            addView(text(e.title,13,bold=true).apply { maxLines=2; ellipsize=TextUtils.TruncateAt.END })
            if(e.detail.isNotBlank()) addView(text(e.detail,11,muted).apply { maxLines=2; setPadding(0,dp(5),0,0) })
        }
        row.addView(labels,if(compact) LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-1,-2))
        if(v!=null && compact) row.addView(text("⋮",22,muted).apply {
            gravity=Gravity.CENTER; contentDescription="Video options"; isClickable=true; setOnClickListener { showVideoMenu(v) }
        },LinearLayout.LayoutParams(dp(32),dp(44)))
        return row
    }
    private fun showThumbnail(v: Video, image: ImageView) {
        val key = v.uri.toString()+":"+v.date
        image.tag=key
        cache.get(key)?.let { image.setImageBitmap(it); return }
        thumbnails.execute {
            val bitmap = try {
                if(Build.VERSION.SDK_INT>=29 && v.uri.scheme=="content")
                    contentResolver.loadThumbnail(v.uri,Size(260,156),null)
                else {
                    val retriever=MediaMetadataRetriever()
                    try {
                        if(v.uri.scheme=="file") retriever.setDataSource(v.uri.path)
                        else retriever.setDataSource(this,v.uri)
                        retriever.getFrameAtTime(0)?.let { b ->
                            val scaled=Bitmap.createScaledBitmap(b,260,156,true)
                            if(scaled!==b) b.recycle()
                            scaled
                        }
                    } finally { retriever.release() }
                }
            } catch (_:Exception) { null }
            if(bitmap!=null) { cache.put(key,bitmap); runOnUiThread { if(!isDestroyed && image.tag==key) image.setImageBitmap(bitmap) } }
        }
    }
    private fun showVideoMenu(v: Video) {
        val fav = v.uri.toString() in favorites()
        AlertDialog.Builder(this).setTitle(v.name).setItems(arrayOf("Play",if(fav) "Remove from favorites" else "Add to favorites","Add to playlist","Cover / Trim","Properties")) { _, i ->
            when(i) {
                0 -> play(v.uri,v.name,queue)
                1 -> { val set=favorites().toMutableSet(); if(fav) set.remove(v.uri.toString()) else set.add(v.uri.toString()); prefs.edit().putStringSet("favorites",set).apply(); render() }
                2 -> PlaylistStore.choosePlaylist(this,v.uri,v.name)
                3 -> startActivity(Intent(this,EditorActivity::class.java).apply { data=v.uri;addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);putExtra("duration",v.duration) })
                4 -> AlertDialog.Builder(this).setTitle("Video properties").setMessage(listOf(v.name,"Folder: "+v.folder,"Duration: "+duration(v.duration),"Size: "+ "%.2f MB".format(v.size/1048576.0),"Resolution: ${v.width} × ${v.height}","Type: "+v.mime).joinToString("\n")).setPositiveButton("Close",null).show()
            }
        }.show()
    }
    private fun showViewOptions() {
        val body=column().apply { setPadding(dp(18),dp(6),dp(18),dp(12)) }
        fun label(name:String) { body.addView(text(name.uppercase(),12,muted,true).apply { setPadding(0,dp(14),0,dp(5)); letterSpacing=.1f }) }
        fun spinner(names: List<String>, index:Int):Spinner = Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,names); setSelection(index.coerceIn(0,names.lastIndex)); body.addView(this,LinearLayout.LayoutParams(-1,dp(48))) }
        val modes=listOf("grouped","files","folders")
        label("View mode"); val mode=spinner(listOf("All folders • grouped","Files","Folders"),modes.indexOf(prefs.getString("viewMode","folders")))
        val layouts=listOf("list","grid")
        label("Layout"); val layout=spinner(listOf("List","Grid"),layouts.indexOf(prefs.getString("layout","list")))
        val sorts=listOf("title","date","played","status","duration","size","resolution","path","type")
        label("Sort"); val sort=spinner(listOf("Title","Date modified","Played time","Playback status","Length","Size","Resolution","Path","File type"),sorts.indexOf(prefs.getString("sort","date")))
        val descending=CheckBox(this).apply { text="Descending / newest first"; isChecked=prefs.getBoolean("descending",true) }; body.addView(descending)
        label("Fields")
        val fields=listOf("fieldDuration" to "Duration","fieldSize" to "Size","fieldResolution" to "Resolution","fieldExtension" to "File extension","thumbnails" to "Thumbnails")
        val boxes=fields.map { (k,n) -> CheckBox(this).apply { text=n; isChecked=prefs.getBoolean(k,k!="fieldResolution"); body.addView(this) } }
        AlertDialog.Builder(this).setTitle("Library appearance").setView(ScrollView(this).apply { addView(body) }).setPositiveButton("Done") { _,_ ->
            val e=prefs.edit().putString("viewMode",modes[mode.selectedItemPosition]).putString("layout",layouts[layout.selectedItemPosition]).putString("sort",sorts[sort.selectedItemPosition]).putBoolean("descending",descending.isChecked)
            fields.forEachIndexed { i,p -> e.putBoolean(p.first,boxes[i].isChecked) }; e.apply(); tab="library"; folder=null; render()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun pickFile() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="video/*"; addCategory(Intent.CATEGORY_OPENABLE); putExtra(Intent.EXTRA_LOCAL_ONLY,true); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) },12) }
        catch (_:Exception) { Toast.makeText(this,"No file picker available",Toast.LENGTH_SHORT).show() }
    }
    private fun nameOf(uri: Uri):String = try { contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Video" } catch (_:Exception) { "Video" }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==14 && resultCode==RESULT_OK) data?.data?.takeIf { it.scheme=="content" }?.let { uri ->
            if(LocalFolderScanner.add(this,uri)) {
                Toast.makeText(this,"Folder added to video library",Toast.LENGTH_SHORT).show()
                loadVideos()
            } else Toast.makeText(this,"Folder access not retained; choose a local folder",Toast.LENGTH_LONG).show()
        }
        if(requestCode==12 && resultCode==RESULT_OK) data?.data?.takeIf { it.scheme=="content" }?.let { uri ->
            try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
            play(uri,nameOf(uri),emptyList())
        }
    }
    private fun play(uri:Uri,name:String,queue:List<Video>) {
        val index=queue.indexOfFirst { it.uri==uri }
        val subset=if(index<0) emptyList() else queue.subList((index-100).coerceAtLeast(0),(index+101).coerceAtMost(queue.size))
        startActivity(Intent(this,PlayerActivity::class.java).apply {
            data=uri; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); putExtra("title",name)
            putStringArrayListExtra("queue",ArrayList(subset.map { it.uri.toString() }))
            putStringArrayListExtra("titles",ArrayList(subset.map { it.name }))
        })
    }
    override fun onBackPressed() { if(folder!=null || tab!="library") { folder=null; tab="library"; render() } else super.onBackPressed() }
    override fun onSaveInstanceState(outState:Bundle) { outState.putString("folder",folder); outState.putString("tab",tab); super.onSaveInstanceState(outState) }
    override fun onDestroy() { scanner.shutdownNow(); thumbnails.shutdownNow(); cache.evictAll(); super.onDestroy() }
}
