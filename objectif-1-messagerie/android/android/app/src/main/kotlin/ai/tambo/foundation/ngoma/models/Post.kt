package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.ListField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.media.FileField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Post : TModel<Post>() {

    var postId = TextField().default("")
    var caption = TextField().default("")
    var file = FileField()
    var createdAt = TimeField()
    var updatedAt = TimeField()
    var deletedAt = TimeField()

    // Relationships
    var creator = ModelField(User::class)
    var likes = ListField(Like::class)
    var comments = ListField(Comment::class)

    @TMignore var postId_ by postId
    @TMignore var caption_ by caption
    @TMignore var file_ by file
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt
    @TMignore var deletedAt_ by deletedAt

    @TMignore var creator_ by creator
    @TMignore var likes_ by likes
    @TMignore var comments_ by comments

    companion object {
        val tms by lazy { Tms(Post::class) }
    }
}