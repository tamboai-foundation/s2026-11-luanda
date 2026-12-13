package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

/**
 * A like on a comment. `Like` only points to a Post, and TModeler cannot add a
 * column to a table that already exists on the phones, so this is a new table.
 */
class CommentLike : TModel<CommentLike>() {

    var commentLikeId = TextField().default("")
    var createdAt = TimeField()

    // Relationships
    var creator = ModelField(User::class)
    var comment = ModelField(Comment::class)

    @TMignore var commentLikeId_ by commentLikeId
    @TMignore var createdAt_ by createdAt

    @TMignore var creator_ by creator
    @TMignore var comment_ by comment

    companion object {
        val tms by lazy { Tms(CommentLike::class) }
    }
}
