package ai.tambo.foundation.ngoma.bridge

import android.content.Context
import ai.tambo.foundation.ngoma.models.Comment
import ai.tambo.foundation.ngoma.models.Post

/**
 * Channel wiring for com.ngoma/posts (VideoBridge in Dart). Business rules live in PostRepo.
 * Dart keeps a copy of everything ("loadAll") and asks for it again after each change.
 */
class PostHandler(context: Context) : BaseHandler("com.ngoma/posts") {

    init { PostRepo.configureMediaStorage(context.applicationContext.filesDir) }

    override fun handle(method: String, args: Map<String, Any?>): Any? {
        val me = MessagingRepo.currentUserLid()
        return when (method) {
            "loadAll" -> loadAll(me)
            "publish" -> postMap(
                PostRepo.publish(me, (args["caption"] as? String).orEmpty(), (args["mediaPath"] as? String).orEmpty())
            )
            "editPost" -> { PostRepo.editPost(args.id("postId"), me, (args["caption"] as? String).orEmpty(), args["mediaPath"] as? String); null }
            "removePost" -> { PostRepo.removePost(args.id("postId"), me); null }
            "toggleLike" -> { PostRepo.toggleLike(args.id("postId"), me); null }
            "addComment" -> {
                PostRepo.addComment(
                    args.id("postId"), me, (args["text"] as? String).orEmpty(),
                    (args["parentId"] as? Number)?.toLong()
                )
                null
            }
            "editComment" -> { PostRepo.editComment(args.id("commentId"), me, (args["text"] as? String).orEmpty()); null }
            "removeComment" -> { PostRepo.removeComment(args.id("commentId"), me); null }
            "toggleCommentLike" -> { PostRepo.toggleCommentLike(args.id("commentId"), me); null }
            else -> throw NgomaException("NOT_IMPLEMENTED")
        }
    }

    private fun Map<String, Any?>.id(key: String): Long = int(key).toLong()

    /** Everything the screens need: who I am, all posts and all comments. */
    private fun loadAll(me: Long): Map<String, Any?> = mapOf(
        "me" to me,
        "posts" to PostRepo.posts().map { postMap(it) },
        "comments" to PostRepo.comments().sortedBy { it.lid() }.map { commentMap(it) }
    )

    private fun postMap(p: Post): Map<String, Any?> {
        val id = p.lid()!!
        return mapOf(
            "id" to id,
            "authorId" to p.creator.get()?.lid(),
            "caption" to p.caption_,
            "mediaPath" to PostRepo.mediaPath(id),
            "time" to p.createdAt.get()?.toString(),
            "edited" to PostRepo.isEdited(p),
            "likes" to PostRepo.likesOf(id).toList()
        )
    }

    private fun commentMap(c: Comment): Map<String, Any?> {
        val id = c.lid()!!
        return mapOf(
            "id" to id,
            "postId" to c.post.get()?.lid(),
            "authorId" to c.creator.get()?.lid(),
            "text" to c.content_,
            "time" to c.createdAt.get()?.toString(),
            "parentId" to c.parentComment.get()?.lid(),
            "edited" to PostRepo.isEdited(c),
            "deleted" to PostRepo.isDeleted(c),
            "likes" to PostRepo.commentLikesOf(id).toList()
        )
    }
}
