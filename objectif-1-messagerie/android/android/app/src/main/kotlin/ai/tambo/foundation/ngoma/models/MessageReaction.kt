package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

/**
 * One user's reaction under a message. One reaction per user and per message:
 * reacting again replaces `reactionKey`. The key is a name (`like`, `heart`...) or one emoji.
 */
class MessageReaction : TModel<MessageReaction>() {

    var reactionId = TextField().default("")
    var reactionKey = TextField().default("")
    var createdAt = TimeField()
    var updatedAt = TimeField()

    // Relationships
    var message = ModelField(Message::class)
    var user = ModelField(User::class)

    @TMignore var reactionId_ by reactionId
    @TMignore var reactionKey_ by reactionKey
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt

    @TMignore var message_ by message
    @TMignore var user_ by user

    companion object {
        val tms by lazy { Tms(MessageReaction::class) }
    }
}
