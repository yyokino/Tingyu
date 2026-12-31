package local.tingyu.player.metadata

import androidx.room.withTransaction
import local.tingyu.player.db.*

class ChoiceRepository(private val db: TingyuDatabase, private val metadata: MetadataRepository) {
    suspend fun choose(trackId: String, field: Field, ref: SourceRef?) {
        require(ref == null || ref.value.isNotBlank())
        if (ref != null) require(when (field) {
            Field.Title,Field.Artist,Field.Album -> ref.type == "text" && ref.value.length <= MAX_METADATA_CHARS
            Field.Lyrics -> ref.type in setOf("file","embedded","text")
            Field.Cover -> ref.type in setOf("file","embedded")
        })
        db.withTransaction {
            val dao = db.metadata()
            val previous = dao.choices(trackId).singleOrNull { it.field == field.key }
            dao.put(FieldChoiceEntity(trackId,field.key,ref?.type ?: "auto",ref?.value,ref != null,
                (previous?.revision ?: 0)+1))
        }
        metadata.reindex(trackId)
    }
}
