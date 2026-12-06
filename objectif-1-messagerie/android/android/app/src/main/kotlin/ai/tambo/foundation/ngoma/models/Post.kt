
package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.ListField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Post : TModel<Post>() {

    var postId = TextField().default("")
    var caption = TextField().default("")
    var createdAt = TextField().default("")
    var updatedAt = TextField().default("")
    var deletedAt = TextField().default("")

    // Relationships
    var creator = ModelField(User::class)
    var likes = ListField(Like::class)
    var comments = ListField(Comment::class)
    var media = ModelField(Media::class)

    @TMignore var postId_ by postId
    @TMignore var caption_ by caption
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt
    @TMignore var deletedAt_ by deletedAt

    @TMignore var creator_ by creator
    @TMignore var likes_ by likes
    @TMignore var comments_ by comments
    @TMignore var media_ by media

    companion object {
        val tms by lazy { Tms(Post::class) }
    }
}
