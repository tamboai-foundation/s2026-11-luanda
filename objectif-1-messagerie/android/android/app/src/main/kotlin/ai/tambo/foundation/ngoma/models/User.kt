package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ListField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class User : TModel<User>() {

    var userId = TextField().default("")
    var username = TextField().default("")
    var firstName = TextField().default("")
    var lastName = TextField().default("")
    var email = TextField().default("")
    var phone = TextField().default("")
    var passwordHash = TextField().default("")
    var profilePicture = TextField().default("")
    var bio = TextField().default("")
    var accountStatus = TextField().default("")
    var createdAt = TimeField()
    var updatedAt = TimeField()

    // Relationships
    var conversations = ListField(Conversation::class)
    var messages = ListField(Message::class)
    var posts = ListField(Post::class)
    var likes = ListField(Like::class)
    var comments = ListField(Comment::class)

    @TMignore var userId_ by userId
    @TMignore var username_ by username
    @TMignore var firstName_ by firstName
    @TMignore var lastName_ by lastName
    @TMignore var email_ by email
    @TMignore var phone_ by phone
    @TMignore var passwordHash_ by passwordHash
    @TMignore var profilePicture_ by profilePicture
    @TMignore var bio_ by bio
    @TMignore var accountStatus_ by accountStatus
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt

    @TMignore var conversations_ by conversations
    @TMignore var messages_ by messages
    @TMignore var posts_ by posts
    @TMignore var likes_ by likes
    @TMignore var comments_ by comments

    companion object {
        val tms by lazy { Tms(User::class) }
    }
}