package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Comment : TModel<Comment>() {

    var commentId = TextField().default("")
    var content = TextField().default("")
    var createdAt = TimeField()
    var updatedAt = TimeField()
    var deletedAt = TimeField()

    // Relationships
    var creator = ModelField(User::class)
    var post = ModelField(Post::class)
    var parentComment = ModelField(Comment::class)

    @TMignore var commentId_ by commentId
    @TMignore var content_ by content
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt
    @TMignore var deletedAt_ by deletedAt

    @TMignore var creator_ by creator
    @TMignore var post_ by post
    @TMignore var parentComment_ by parentComment

    companion object {
        val tms by lazy { Tms(Comment::class) }
    }
}