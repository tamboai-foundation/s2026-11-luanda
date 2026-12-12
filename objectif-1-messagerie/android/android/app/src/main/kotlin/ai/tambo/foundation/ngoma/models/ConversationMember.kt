package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.IntField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

/**
 * One row per (conversation, user): what this user chose for this conversation.
 * Mute, archive, pin, block and read state belong to one person, not to the
 * conversation: when Alice archives it, Bob still sees it in his list.
 */
class ConversationMember : TModel<ConversationMember>() {

    var memberId = TextField().default("")
    /** "owner" (created the conversation) or "member". */
    var role = TextField().default("member")
    var muted = BoolField().default(false)
    var archived = BoolField().default(false)
    var pinned = BoolField().default(false)
    var blocked = BoolField().default(false)
    var markedUnread = BoolField().default(false)
    /** lid() of the last message this user has read. 0 = nothing read yet. */
    var lastReadMessageId = IntField().default(0L)
    var createdAt = TimeField()
    var updatedAt = TimeField()

    // Relationships
    var conversation = ModelField(Conversation::class)
    var user = ModelField(User::class)

    @TMignore var memberId_ by memberId
    @TMignore var role_ by role
    @TMignore var muted_ by muted
    @TMignore var archived_ by archived
    @TMignore var pinned_ by pinned
    @TMignore var blocked_ by blocked
    @TMignore var markedUnread_ by markedUnread
    @TMignore var lastReadMessageId_ by lastReadMessageId
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt

    @TMignore var conversation_ by conversation
    @TMignore var user_ by user

    companion object {
        val tms by lazy { Tms(ConversationMember::class) }
    }
}
