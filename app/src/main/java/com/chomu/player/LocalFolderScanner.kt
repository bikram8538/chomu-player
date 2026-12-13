package com.chomu.player

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import java.util.ArrayDeque
import java.util.Locale

/** Scans only folders granted through the Android folder picker. */
internal object LocalFolderScanner {
    private const val KEY = "scan_folder_trees"
    private const val MAX_DEPTH = 24
    private const val MAX_DOCUMENTS = 12000
    private const val MAX_VIDEOS = 2500
    private const val METADATA_BUDGET = 100
    private val VIDEO_EXTENSIONS = setOf("mp4","m4v","mkv","webm","avi","mov","3gp","3g2","ts","m2ts","mts","mpg","mpeg","vob","flv","wmv","ogv","asf","divx")

    data class Clip(
        val uri: Uri, val name: String, val folder: String, val folderKey: String,
        val duration: Long, val size: Long, val modifiedSeconds: Long,
        val width: Int, val height: Int, val mime: String, val canonicalKey: String?
    )
    data class ScanResult(
        val files: List<Clip>, val documentsVisited: Int, val errorFolders: Int,
        val suppressedFolders: Set<String>, val limitReached: Boolean
    )
    private data class Folder(val documentId: String, val label: String, val depth: Int, val hidden: Boolean)
    private data class Child(val id: String, val name: String, val mime: String, val size: Long, val modified: Long)

    fun registered(context: Context): List<Uri> {
        val values = context.options().getStringSet(KEY, emptySet()).orEmpty() +
            listOfNotNull(context.options().getString("saf_tree", null))
        return values.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
            .filter { it.scheme == "content" }.distinct()
    }
    fun hasGrant(context: Context, uri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }

    fun granted(context: Context): List<Uri> = registered(context).filter { hasGrant(context, it) }

    fun add(context: Context, uri: Uri): Boolean {
        if (uri.scheme != "content") return false
        if (!hasGrant(context, uri)) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: Exception) { return false }
        }
        val current = context.options().getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        current.add(uri.toString())
        context.options().edit().putStringSet(KEY, current).apply()
        return true
    }
    fun remove(context: Context, uri: Uri) {
        val current = context.options().getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        current.remove(uri.toString())
        val edit=context.options().edit().putStringSet(KEY, current)
        if(context.options().getString("saf_tree",null)==uri.toString()) edit.remove("saf_tree")
        edit.apply()
        // Do not release permission: Media Manager/playlists might still use the folder.
    }
    fun isDotHidden(name: String) = name.startsWith(".") && name != "." && name != ".."
    fun pathHasHiddenSegment(path: String, name: String) =
        (path.split('/') + name).any { isDotHidden(it) }

    fun isVideoFile(name: String, mime: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in VIDEO_EXTENSIONS) return true
        return mime.startsWith("video/", ignoreCase = true) && name != ".nomedia"
    }
    fun canonicalDocument(tree: Uri, id: String): String? {
        if (tree.authority != "com.android.externalstorage.documents") return null
        val colon = id.indexOf(':')
        if (colon <= 0) return null
        val volume = id.substring(0, colon).lowercase(Locale.ROOT).let { if (it=="primary") "external_primary" else it }
        val path = id.substring(colon + 1).trimStart('/')
        return if (path.isBlank()) null else volume + ":" + path.lowercase(Locale.ROOT)
    }
    fun mediaCanonical(volume: String?, path: String?, name: String): String? {
        if (path.isNullOrBlank()) return null
        return (volume ?: "external_primary").lowercase(Locale.ROOT) + ":" +
            path.trim('/').lowercase(Locale.ROOT) + "/" + name.lowercase(Locale.ROOT)
    }
    fun mediaFolderKey(volume: String?, path: String?): String? {
        if (path.isNullOrBlank()) return null
        val normalized = path.trim('/').lowercase(Locale.ROOT)
        return if (normalized.isBlank()) null else "physical:" + (volume ?: "external_primary").lowercase(Locale.ROOT) + ":" + normalized
    }

    fun scan(context: Context, showHidden: Boolean): ScanResult {
        val clips=mutableListOf<Clip>()
        val blocked=mutableSetOf<String>()
        var visited=0
        var failures=0
        var limited=false
        var metadataRead=0
        for(tree in granted(context)) {
            val root=try { DocumentsContract.getTreeDocumentId(tree) } catch (_:Exception) {failures++;continue}
            val rootName=root.substringAfterLast('/').substringAfterLast(':').ifEmpty{"Selected folder"}
            val pending=ArrayDeque<Folder>()
            pending.add(Folder(root,rootName,0,isDotHidden(rootName)))
            val seen=mutableSetOf<String>()
            while(pending.isNotEmpty()) {
                if(visited>=MAX_DOCUMENTS || clips.size>=MAX_VIDEOS) {limited=true;break}
                val folder=pending.removeFirst()
                if(!seen.add(folder.documentId)) continue
                if(folder.depth>MAX_DEPTH) {limited=true;continue}
                val uri=DocumentsContract.buildChildDocumentsUriUsingTree(tree,folder.documentId)
                val columns=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val children=mutableListOf<Child>()
                try {
                    context.contentResolver.query(uri,columns,null,null,null)?.use { c ->
                        while(c.moveToNext()) {
                            if(++visited>MAX_DOCUMENTS){limited=true;break}
                            val id=c.getString(0) ?: continue
                            val name=c.getString(1) ?: continue
                            val mime=c.getString(2) ?: "application/octet-stream"
                            val size=if(c.isNull(3))0L else c.getLong(3)
                            val modified=if(c.isNull(4))0L else c.getLong(4)
                            children.add(Child(id,name,mime,size,modified))
                        }
                    } ?: run { failures++ }
                } catch (_:Exception) {failures++;continue}
                val hasNoMedia=children.any {it.name.equals(".nomedia",ignoreCase=true)}
                val hiddenFolder=folder.hidden || hasNoMedia
                val physicalFolder=canonicalDocument(tree,folder.documentId)?.let { "physical:"+it }
                if(!showHidden && hiddenFolder) {
                    if(physicalFolder!=null)blocked.add(physicalFolder)
                    continue
                }
                val folderKey=physicalFolder ?: "saf:"+tree+":"+folder.documentId
                for(child in children) {
                    if(clips.size>=MAX_VIDEOS){limited=true;break}
                    if(child.mime==DocumentsContract.Document.MIME_TYPE_DIR) {
                        if(folder.depth<MAX_DEPTH && (showHidden || !isDotHidden(child.name))) {
                            pending.add(Folder(child.id,child.name,folder.depth+1,hiddenFolder || isDotHidden(child.name)))
                        } else if(folder.depth>=MAX_DEPTH)limited=true
                        continue
                    }
                    if(!showHidden && (isDotHidden(child.name) || hiddenFolder))continue
                    if(!isVideoFile(child.name,child.mime))continue
                    val fileUri=DocumentsContract.buildDocumentUriUsingTree(tree,child.id)
                    var length=0L
                    var width=0
                    var height=0
                    if(metadataRead<METADATA_BUDGET) {
                        metadataRead++
                        try {
                            val r=MediaMetadataRetriever()
                            try {
                                r.setDataSource(context,fileUri)
                                length=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                                width=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                                height=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                            } finally {r.release()}
                        }catch (_:Exception){}
                    }
                    clips.add(Clip(fileUri,child.name,folder.label,folderKey,length,child.size,
                        child.modified/1000,width,height,child.mime,canonicalDocument(tree,child.id)))
                }
            }
        }
        return ScanResult(clips,visited,failures,blocked,limited)
    }
}
