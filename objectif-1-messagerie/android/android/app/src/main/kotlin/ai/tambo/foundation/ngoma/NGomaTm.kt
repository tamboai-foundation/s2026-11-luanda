
package ai.tambo.foundation.ngoma

import ai.tambo.foundation.ngoma.models.User
import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.ConversationMember
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.MessageReaction
import ai.tambo.foundation.ngoma.models.MessageReply
import ai.tambo.foundation.ngoma.models.Post
import ai.tambo.foundation.ngoma.models.Media
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Comment
import ai.tambo.foundation.ngoma.models.CommentLike

import ai.tambo.tmodeler.db.Tcontext
import ai.tambo.tmodeler.db.Tdb
import ai.tambo.tmodeler.modeler.TModeler
import android.app.Application

object NGomaTm {

    const val DB_VERSION = 4

    private var started = false

    @Synchronized
    fun start(app: Application) {
        if (started) return
        started = true

        TModeler
            .start()
            .connect(
                Tdb.Builder()
                    .type(Tdb.Type.SQLITE)
                    .context(Tcontext(app))
                    .dbDir("db/")
                    .dbName("ngoma-$DB_VERSION")
                    .accept(User().clazz().getPackage())
                    .start()!!
            )

        User.tms.commit()
        Conversation.tms.commit()
        ConversationMember.tms.commit()
        Message.tms.commit()
        MessageReply.tms.commit()
        MessageReaction.tms.commit()
        Post.tms.commit()
        Media.tms.commit()
        Like.tms.commit()
        Comment.tms.commit()
        CommentLike.tms.commit()
    }
}
