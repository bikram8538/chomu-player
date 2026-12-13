package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.widget.*

/** Offline scoped-storage file manager; never requests unrestricted file access. */
class FolderBrowserActivity : Activity() {
    private data class Entry(val id:String,val name:String,val mime:String,val size:Long)
    private var tree:Uri?=null
    private var folderId:String?=null
    private val path=mutableListOf<String>()
    private lateinit var rows:LinearLayout
    private lateinit var subtitle:TextView
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val root=column().apply {background=backdrop()}
        val bar=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(12),dp(12),dp(12))}
        bar.addView(glassButton("‹"){onBackPressed()},LinearLayout.LayoutParams(dp(48),dp(48)))
        bar.addView(text("Media Manager",22,bold=true).apply{setPadding(dp(12),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(glassButton("Folder"){pickFolder()},LinearLayout.LayoutParams(-2,dp(48)))
        root.addView(bar)
        subtitle=text("Choose a local folder",13,muted).apply{setPadding(dp(18),dp(4),dp(18),dp(10))}
        root.addView(subtitle)
        rows=column().apply{setPadding(dp(16),dp(4),dp(16),dp(24))}
        root.addView(ScrollView(this).apply{addView(rows)},LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root);safeInsets(root)
        tree=state?.getString("tree")?.let(Uri::parse) ?: options().getString("saf_tree",null)?.let(Uri::parse)
        folderId=state?.getString("folder")
        if(tree!=null) {
            if(folderId==null)folderId=try{DocumentsContract.getTreeDocumentId(tree)}catch(_:Exception){null}
            render()
        } else pickFolder()
    }
    private fun pickFolder(){
        try{startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply{
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            putExtra(Intent.EXTRA_LOCAL_ONLY,true)
        },72)}catch(_:Exception){Toast.makeText(this,"Folder picker unavailable",Toast.LENGTH_SHORT).show()}
    }
    @Deprecated("Document picker")
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(code!=72 || result!=RESULT_OK)return
        tree=data?.data ?:return
        try{contentResolver.takePersistableUriPermission(tree!!,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)}
        catch(_:Exception){try{contentResolver.takePersistableUriPermission(tree!!,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}}
        options().edit().putString("saf_tree",tree.toString()).apply()
        folderId=DocumentsContract.getTreeDocumentId(tree!!)
        path.clear();render()
    }
    private fun render(){
        rows.removeAllViews()
        val t=tree ?:return
        val id=folderId ?:return
        subtitle.text="Browsing "+id.substringAfterLast(':')+" • Local files"
        val results=mutableListOf<Entry>()
        try{
            val uri=DocumentsContract.buildChildDocumentsUriUsingTree(t,id)
            val columns=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE)
            contentResolver.query(uri,columns,null,null,null)?.use{cursor->
                while(cursor.moveToNext()) {
                    val name=cursor.getString(1) ?: "File"
                    if(!options().getBoolean("showHidden",false) && name.startsWith('.'))continue
                    results.add(Entry(cursor.getString(0),name,cursor.getString(2) ?: "",if(cursor.isNull(3))0 else cursor.getLong(3)))
                }
            }
        }catch(e:Exception){Toast.makeText(this,"Cannot read this folder: "+e.message,Toast.LENGTH_LONG).show()}
        val sorted=results.sortedWith(compareBy<Entry>{it.mime!=DocumentsContract.Document.MIME_TYPE_DIR}.thenBy{it.name.lowercase()})
        if(sorted.isEmpty())rows.addView(text("No accessible files in this folder.",14,muted))
        sorted.forEach { file->
            val folder=file.mime==DocumentsContract.Document.MIME_TYPE_DIR
            val content=column().apply {background=glass();setPadding(dp(16),dp(14),dp(16),dp(14))}
            content.addView(text((if(folder)"▱  " else "▶  ")+file.name,15,bold=true).apply{maxLines=2})
            content.addView(text(if(folder)"Folder" else "%.1f MB".format(file.size/1048576.0),12,muted))
            rows.addView(content,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
            content.setOnClickListener {
                if(folder){path.add(id);folderId=file.id;render()} else open(file)
            }
            content.setOnLongClickListener { fileActions(file);true }
        }
    }
    private fun docUri(file:Entry):Uri=DocumentsContract.buildDocumentUriUsingTree(tree ?: error("Select a folder first"),file.id)
    private fun open(file:Entry){
        val ext=file.name.substringAfterLast('.', "").lowercase()
        if(!file.mime.startsWith("video/") && ext !in setOf("mp4","mkv","webm","avi","mov","3gp","ts","m4v","flv","wmv")){
            Toast.makeText(this,"Not a recognized video",Toast.LENGTH_SHORT).show();return
        }
        try{
            startActivity(Intent(this,PlayerActivity::class.java).apply{
                data=docUri(file);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);putExtra("title",file.name)
            })
        }catch(e:Exception){Toast.makeText(this,"Cannot open: "+e.message,Toast.LENGTH_LONG).show()}
    }
    private fun fileActions(file:Entry){
        val names=arrayOf("Rename", "Delete")
        AlertDialog.Builder(this).setTitle(file.name).setItems(names){_,i->
            if(i==0){
                val input=EditText(this).apply{setSingleLine(true);setText(file.name)}
                AlertDialog.Builder(this).setTitle("Rename").setView(input).setPositiveButton("Rename"){_,_->
                    try{DocumentsContract.renameDocument(contentResolver,docUri(file),input.text.toString());render()}
                    catch(e:Exception){Toast.makeText(this,"Rename failed: "+e.message,Toast.LENGTH_LONG).show()}
                }.setNegativeButton("Cancel",null).show()
            } else {
                AlertDialog.Builder(this).setTitle("Delete "+file.name+"?").setMessage("This removes the selected file or folder from the document provider. This action may be permanent.")
                    .setPositiveButton("Delete"){_,_->
                        try{DocumentsContract.deleteDocument(contentResolver,docUri(file));render()}
                        catch(e:Exception){Toast.makeText(this,"Delete failed: "+e.message,Toast.LENGTH_LONG).show()}
                    }.setNegativeButton("Cancel",null).show()
            }
        }.show()
    }
    @Deprecated("Back navigation")
    override fun onBackPressed(){
        if(path.isNotEmpty()){folderId=path.removeAt(path.lastIndex);render()}else super.onBackPressed()
    }
    override fun onSaveInstanceState(state:Bundle){
        state.putString("tree",tree?.toString());state.putString("folder",folderId);super.onSaveInstanceState(state)
    }
}