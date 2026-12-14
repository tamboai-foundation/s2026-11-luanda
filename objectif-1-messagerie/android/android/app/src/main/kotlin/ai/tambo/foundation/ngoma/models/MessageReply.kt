package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

/**
 * "This message answers that message" (the quote shown above a reply).
 * `Message` has no field for it, and TModeler cannot add a column to a table
 * that already exists on the phones, so this is a new table.
 */
class MessageReply : TModel<MessageReply>() {

    var replyId = TextField().default("")
    var createdAt = TimeField()

    // Relationships
    var message = ModelField(Message::class)   // the reply
    var repliedTo = ModelField(Message::class) // the message it answers

    @TMignore var replyId_ by replyId
    @TMignore var createdAt_ by createdAt

    @TMignore var message_ by message
    @TMignore var repliedTo_ by repliedTo

    companion object {
        val tms by lazy { Tms(MessageReply::class) }
    }
}
