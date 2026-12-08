package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Message : TModel<Message>() {

    var messageId = TextField().default("")
    var content = TextField().default("")
    var sentAt = TimeField()
    var updatedAt = TimeField()
    var deletedAt = TimeField()

    // Relationships
    var messaging = ModelField(Conversation::class)
    var creator = ModelField(User::class)

    @TMignore var messageId_ by messageId
    @TMignore var content_ by content
    @TMignore var sentAt_ by sentAt
    @TMignore var updatedAt_ by updatedAt
    @TMignore var deletedAt_ by deletedAt

    @TMignore var messaging_ by messaging
    @TMignore var creator_ by creator

    companion object {
        val tms by lazy { Tms(Message::class) }
    }
}