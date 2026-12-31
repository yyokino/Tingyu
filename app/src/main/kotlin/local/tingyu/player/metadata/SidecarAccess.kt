package local.tingyu.player.metadata

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import local.tingyu.player.db.*

class SidecarAccess(context: Context, private val db: TingyuDatabase) {
    private val resolver = context.contentResolver

    companion object {
        fun belongs(name: String, audio: String, shared: Boolean): Boolean {
            val stem = name.substringBeforeLast('.')
            val ext = name.substringAfterLast('.').lowercase()
            val same = stem.equals(audio.substringBeforeLast('.'), true)
            return when (ext) {
                "lrc" -> same
                "jpg","jpeg","png","webp" -> same || shared && stem.lowercase() in setOf("cover","folder")
                else -> false
            }
        }
    }

    suspend fun find(file: MediaFileEntity, track: TrackEntity): Map<Field,Uri> {
        val dir = file.relativeDir ?: return emptyMap()
        val prefix = if (file.volume == "external_primary") "primary" else file.volume
        val id = "$prefix:" + dir.trimEnd('/')
        val artist = track.albumArtist ?: track.artist
        for (permission in resolver.persistedUriPermissions) {
            val tree = permission.uri
            if (!permission.isReadPermission || !Docs.isTreeUri(tree) ||
                tree.authority != "com.android.externalstorage.documents" ||
                !Docs.getTreeDocumentId(tree).equals(id,true)) continue
            val shared = track.album != null && artist != null &&
                db.metadata().differentAlbums(file.volume,dir,track.album,artist) == 0
            val children = Docs.buildChildDocumentsUriUsingTree(tree,Docs.getTreeDocumentId(tree))
            val matches = mutableListOf<Triple<Field,Uri,Boolean>>()
            resolver.query(children,arrayOf(Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_DOCUMENT_ID),
                null,null,null)?.use { rows ->
                while (rows.moveToNext()) {
                    val name = rows.getString(0) ?: continue
                    if (!belongs(name,file.displayName,shared)) continue
                    matches += Triple(if (name.endsWith(".lrc",true)) Field.Lyrics else Field.Cover,
                        Docs.buildDocumentUriUsingTree(tree,rows.getString(1)),belongs(name,file.displayName,false))
                }
            }
            return matches.groupBy { it.first }.mapNotNull { (key, list) ->
                list.filter { it.third }.ifEmpty { list }.singleOrNull()?.let { key to it.second }
            }.toMap()
        }
        return emptyMap()
    }
}
