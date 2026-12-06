
package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Media : TModel<Media>() {

    var mediaId = TextField().default("")
    var mediaType = TextField().default("")
    var mediaUrl = TextField().default("")
    var fileName = TextField().default("")
    var fileSize = TextField().default("")
    var createdAt = TextField().default("")

    // Relationship
    var post = ModelField(Post::class)

    @TMignore var mediaId_ by mediaId
    @TMignore var mediaType_ by mediaType
    @TMignore var mediaUrl_ by mediaUrl
    @TMignore var fileName_ by fileName
    @TMignore var fileSize_ by fileSize
    @TMignore var createdAt_ by createdAt

    @TMignore var post_ by post

    companion object {
        val tms by lazy { Tms(Media::class) }
    }
}
