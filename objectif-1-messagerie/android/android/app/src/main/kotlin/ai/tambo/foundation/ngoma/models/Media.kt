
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
    var mimeType = TextField().default("")
    var durationMs = TextField().default("")
    var waveform = TextField().default("")
    var createdAt = TextField().default("")

    // Relationships: a media belongs to a post or a message.
    var post = ModelField(Post::class)
    var message = ModelField(Message::class)

    @TMignore var mediaId_ by mediaId
    @TMignore var mediaType_ by mediaType
    @TMignore var mediaUrl_ by mediaUrl
    @TMignore var fileName_ by fileName
    @TMignore var fileSize_ by fileSize
    @TMignore var mimeType_ by mimeType
    @TMignore var durationMs_ by durationMs
    @TMignore var waveform_ by waveform
    @TMignore var createdAt_ by createdAt

    @TMignore var post_ by post
    @TMignore var message_ by message

    companion object {
        val tms by lazy { Tms(Media::class) }
    }
}
