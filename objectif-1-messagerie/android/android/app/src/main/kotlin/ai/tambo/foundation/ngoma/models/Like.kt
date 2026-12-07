package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Like : TModel<Like>() {

    var likeId = TextField().default("")
    var createdAt = TimeField()

    // Relationships
    var creator = ModelField(User::class)
    var post = ModelField(Post::class)

    @TMignore var likeId_ by likeId
    @TMignore var createdAt_ by createdAt

    @TMignore var creator_ by creator
    @TMignore var post_ by post

    companion object {
        val tms by lazy { Tms(Like::class) }
    }
}