
package ai.tambo.foundation.ngoma.models
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.ListField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Conversation : TModel<Conversation>() {

    var conversationId = TextField().default("")
    var conversationType = TextField().default("")
    var title = TextField().default("")
    var createdAt = TextField().default("")
    var updatedAt = TextField().default("")

    // Relationships
    var participants = ListField(User::class)
    var messages = ListField(Message::class)

    @TMignore var conversationId_ by conversationId
    @TMignore var conversationType_ by conversationType
    @TMignore var title_ by title
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt

    @TMignore var participants_ by participants
    @TMignore var messages_ by messages

    companion object {
        val tms by lazy { Tms(Conversation::class) }
    }
}
