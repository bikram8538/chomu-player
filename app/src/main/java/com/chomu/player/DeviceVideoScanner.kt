package com.chomu.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import java.io.File
import java.util.ArrayDeque
import java.util.Locale

/**
 * Optional, user-approved broad shared-storage scan for GitHub builds.
 * Do not include MANAGE_EXTERNAL_STORAGE in a Play Store build without policy approval.
 */
internal object DeviceVideoScanner {
    private const val MAX_VISITED = 100000
    private const val MAX_VIDEOS = 15000
    private const val MAX_DEPTH = 28
    private const val MAX_DIR_FILES = 10000
    private val excluded = setOf("data", "obb")
    data class Clip(val uri: Uri, val name: String, val folder: String, val group: String,
        val canonical: String, val bytes: Long, val modified: Long)
    data class Result(val clips: List<Clip>, val visited: Int, val limited: Boolean, val inaccessible: Int)

    fun canScanAll(): Boolean = Build.VERSION.SDK_INT >= 30
    fun hasBroadAccess(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    fun prompt(activity: Activity) {
        if (!canScanAll()) {
            AlertDialog.Builder(activity).setTitle("Storage access")
                .setMessage("On older Android versions, grant the normal video storage permission. Hidden videos may still depend on the media index.")
                .setPositiveButton("OK",null).show()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Find all accessible local videos")
            .setMessage("Android requires a one-time All files access approval for automatic scanning of hidden folders and .nomedia videos. Chomu scans files locally and never uploads them. This permission cannot open another app's protected Android/data or Android/obb folders.")
            .setPositiveButton("Open permission settings") { _,_ ->
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:"+activity.packageName)))
                } catch (_:Exception) {
                    try { activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    catch (_:Exception) { android.widget.Toast.makeText(activity,"Storage settings unavailable",android.widget.Toast.LENGTH_LONG).show() }
                }
            }.setNegativeButton("Not now",null).show()
    }

    private fun roots(activity: Activity): List<File> {
        val list=mutableListOf<File>()
        @Suppress("DEPRECATION")
        val primary=Environment.getExternalStorageDirectory()
        list.add(primary)
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val mgr=activity.getSystemService(StorageManager::class.java)
                mgr.storageVolumes.mapNotNullTo(list) { it.directory }
            } catch (_:Exception) { }
        }
        try {
            activity.getExternalFilesDirs(null).filterNotNull().forEach { appDir ->
                var root: File?=appDir
                repeat(4) { root=root?.parentFile }
                root?.let(list::add)
            }
        } catch (_:Exception) { }
        return list.mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
            .filter { it.isDirectory && it.absolutePath.startsWith("/storage/") }
            .distinctBy { it.absolutePath }
    }

    private fun canonicalKey(root: File, file: File): String {
        val rootPath=root.absolutePath
        val volume=if(rootPath.startsWith("/storage/emulated/") || rootPath=="/storage/self/primary") {
            "external_primary"
        } else root.name.lowercase(Locale.ROOT)
        return volume + ":" + file.absolutePath.substring(rootPath.length).trimStart('/')
            .lowercase(Locale.ROOT)
    }

    fun scan(activity: Activity): Result {
        if (!hasBroadAccess()) return Result(emptyList(),0,false,0)
        val clips=ArrayList<Clip>()
        val visitedFiles=HashSet<String>()
        val visitedFolders=HashSet<String>()
        val validRoots=roots(activity)
        var checked=0
        var failures=0
        var limited=false
        for(root in validRoots) {
            val pending=ArrayDeque<Pair<File,Int>>()
            pending.add(root to 0)
            while (pending.isNotEmpty()) {
                if(checked>=MAX_VISITED || clips.size>=MAX_VIDEOS) { limited=true;break }
                val (folder,depth)=pending.removeFirst()
                val location=runCatching { folder.canonicalFile }.getOrNull() ?: continue
                if(!location.path.startsWith(root.path+"/") && location!=root)continue
                if(!visitedFolders.add(location.absolutePath))continue
                if(depth>MAX_DEPTH){limited=true;continue}
                val name=folder.name.lowercase(Locale.ROOT)
                if (folder.parentFile?.name?.equals("Android",true)==true && name in excluded)continue
                val children=try {location.listFiles()}catch (_:Exception){ null }
                if(children==null){failures++;continue}
                if(children.size>MAX_DIR_FILES){limited=true}
                for(file in children.take(MAX_DIR_FILES)) {
                    checked++
                    if(checked>=MAX_VISITED){limited=true;break}
                    if(file.isDirectory) {
                        if(depth<MAX_DEPTH) pending.add(file to (depth+1))
                        else limited=true
                        continue
                    }
                    if(!file.isFile || !LocalFolderScanner.isVideoFile(file.name,""))continue
                    val canonical=runCatching{file.canonicalFile}.getOrNull() ?: continue
                    if(!canonical.path.startsWith(root.path+"/") || !visitedFiles.add(canonical.path))continue
                    val id=canonicalKey(root,canonical)
                    val parent=canonical.parentFile ?: continue
                    val folderKey="physical:"+canonicalKey(root,parent)
                    val uri=Uri.fromFile(canonical)
                    clips.add(Clip(uri,canonical.name,parent.name,folderKey,id,
                        canonical.length(),canonical.lastModified()/1000L))
                    if(clips.size>=MAX_VIDEOS){limited=true;break}
                }
            }
        }
        return Result(clips,checked,limited,failures)
    }
}
