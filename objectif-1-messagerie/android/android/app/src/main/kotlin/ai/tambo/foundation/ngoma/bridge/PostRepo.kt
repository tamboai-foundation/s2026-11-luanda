package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Comment
import ai.tambo.foundation.ngoma.models.CommentLike
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Media
import ai.tambo.foundation.ngoma.models.Post
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.io.File
import java.util.UUID

/**
 * Post, Like, Comment, CommentLike and Media CRUD on TModeler. No Flutter code here.
 * Same conventions as MessagingRepo: ids are Long read with lid(), lists through IdIndex + iget.
 * Rules:
 *  - only the author can edit or delete a post or a comment (FORBIDDEN otherwise)
 *  - deleting a post deletes its likes, comments, comment likes and media
 *  - a deleted comment stays as "deleted" (empty text) so its replies keep their place
 *  - a like is a toggle: one like per user and per post (or comment)
 */
object PostRepo {

    private val postIndex = IdIndex { id -> Post.tms.iget(id) }
    private val likeIndex = IdIndex { id -> Like.tms.iget(id) }
    private val commentIndex = IdIndex { id -> Comment.tms.iget(id) }
    private val commentLikeIndex = IdIndex { id -> CommentLike.tms.iget(id) }
    private val mediaIndex = IdIndex { id -> Media.tms.iget(id) }
    private var mediaDirectory: File? = null

    fun configureMediaStorage(directory: File) {
        mediaDirectory = File(directory, "post-media").apply { mkdirs() }
    }

    private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    // ---------- Post: read ----------
    /** Every post, newest first (ids grow with time). */
    fun posts(): List<Post> = postIndex.all().sortedByDescending { it.lid() }

    fun getPost(postLid: Long): Post =
        Post.tms.iget(postLid) ?: throw NgomaException("NOT_FOUND", "post $postLid")

    /** True when the post was changed after it was published. get() is null when the date is empty. */
    fun isEdited(p: Post): Boolean = p.updatedAt.get() != null

    /** Path of the photo or video on the phone, "" for a text-only post. */
    fun mediaPath(postLid: Long): String =
        mediaIndex.all().firstOrNull { it.post.get()?.lid() == postLid }?.mediaUrl_.orEmpty()

    /** Ids of the users who liked the post. */
    fun likesOf(postLid: Long): Set<Long> =
        likeIndex.all().filter { it.post.get()?.lid() == postLid }.mapNotNull { it.creator.get()?.lid() }.toSet()

    // ---------- Post: create / edit / delete ----------
    fun publish(authorLid: Long, caption: String, mediaPath: String): Post {
        val text = caption.trim()
        val path = mediaPath.trim()
        if (text.isEmpty() && path.isEmpty()) {
            throw NgomaException("VALIDATION_FAILED", "a post needs a caption or a media")
        }
        val post = Post().apply {
            postId_ = UUID.randomUUID().toString()
            caption_ = text
            createdAt_ = now()
            creator_ = UserRepo.get(authorLid)
        }
        post.create()
        postIndex.add(post.lid()!!)
        if (path.isNotEmpty()) {
            try { addMedia(post, path) }
            catch (e: Exception) {
                post.idelete()
                postIndex.remove(post.lid()!!)
                throw e
            }
        }
        return post
    }

    /** Copies selected/cache files into app-owned durable storage before persisting their path. */
    private fun addMedia(post: Post, path: String) {
        val source = File(path)
        if (!source.isFile || !source.canRead()) throw NgomaException("VALIDATION_FAILED", "media file is missing or unreadable")
        val extension = source.extension.lowercase()
        if (extension !in imageExtensions && extension !in videoExtensions) {
            throw NgomaException("VALIDATION_FAILED", "unsupported media type")
        }
        val directory = mediaDirectory ?: throw NgomaException("SERVER_ERROR", "media storage is not configured")
        val target = File(directory, "${UUID.randomUUID()}.$extension")
        try { source.copyTo(target, overwrite = true) }
        catch (e: Exception) { throw NgomaException("SERVER_ERROR", "could not store media: ${e.message}") }
        val media = Media().apply {
            mediaId_ = UUID.randomUUID().toString()
            mediaType_ = if (extension in imageExtensions) "image" else "video"
            mediaUrl_ = target.absolutePath
            fileName_ = source.name
            fileSize_ = target.length().toString()
            createdAt_ = now().toString() // Media.createdAt is a TextField
            this.post_ = post
        }
        try {
            media.create()
            mediaIndex.add(media.lid()!!)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    private val videoExtensions = setOf("mp4", "mov", "m4v", "3gp", "webm", "mkv")

    /** Deletes the TModeler record and only removes files owned by our media directory. */
    private fun deleteMedia(media: Media) {
        val id = media.lid()!!
        val file = File(media.mediaUrl_)
        val root = mediaDirectory?.canonicalFile
        val owned = root != null && file.canonicalFile.toPath().startsWith(root.toPath())
        media.idelete()
        mediaIndex.remove(id)
        if (owned) file.delete()
    }

    private fun requirePostAuthor(p: Post, userLid: Long) {
        if (p.creator.get()?.lid() != userLid) {
            throw NgomaException("FORBIDDEN", "only the author can change this post")
        }
    }

    fun editPost(postLid: Long, userLid: Long, caption: String, mediaPath: String?): Post {
        val p = getPost(postLid)
        requirePostAuthor(p, userLid)
        val text = caption.trim()
        val currentMedia = mediaIndex.all().filter { it.post.get()?.lid() == postLid }
        val willHaveMedia = mediaPath?.trim()?.isNotEmpty() ?: currentMedia.isNotEmpty()
        if (text.isEmpty() && !willHaveMedia) {
            throw NgomaException("VALIDATION_FAILED", "a post needs a caption or a media")
        }
        val replacement = mediaPath?.trim()
        if (!replacement.isNullOrEmpty()) addMedia(p, replacement)
        p.caption_ = text
        p.updatedAt_ = now()
        p.update()
        if (mediaPath != null) currentMedia.forEach(::deleteMedia)
        return p
    }

    /** Deletes the post and everything that belongs to it. */
    fun removePost(postLid: Long, userLid: Long) {
        val p = getPost(postLid)
        requirePostAuthor(p, userLid)
        commentsOf(postLid).forEach { deleteCommentForGood(it) }
        likeIndex.all().filter { it.post.get()?.lid() == postLid }.forEach {
            val id = it.lid()!!
            it.idelete()
            likeIndex.remove(id)
        }
        mediaIndex.all().filter { it.post.get()?.lid() == postLid }.forEach(::deleteMedia)
        p.idelete() // returns 0 even on success
        postIndex.remove(postLid)
    }

    /** Likes the post, or removes the like if the user already liked it. */
    fun toggleLike(postLid: Long, userLid: Long) {
        val post = getPost(postLid)
        val existing = likeIndex.all().firstOrNull { it.post.get()?.lid() == postLid && it.creator.get()?.lid() == userLid }
        if (existing != null) {
            val id = existing.lid()!!
            existing.idelete()
            likeIndex.remove(id)
            return
        }
        val like = Like().apply {
            likeId_ = UUID.randomUUID().toString()
            createdAt_ = now()
            creator_ = UserRepo.get(userLid)
            this.post_ = post
        }
        like.create()
        likeIndex.add(like.lid()!!)
    }

    // ---------- Comment: read ----------
    fun comments(): List<Comment> = commentIndex.all()

    /** Comments of the post, oldest first. */
    fun commentsOf(postLid: Long): List<Comment> =
        comments().filter { it.post.get()?.lid() == postLid }.sortedBy { it.lid() }

    fun getComment(commentLid: Long): Comment =
        Comment.tms.iget(commentLid) ?: throw NgomaException("NOT_FOUND", "comment $commentLid")

    fun isEdited(c: Comment): Boolean = c.updatedAt.get() != null

    fun isDeleted(c: Comment): Boolean = c.deletedAt.get() != null

    fun commentLikesOf(commentLid: Long): Set<Long> =
        commentLikeIndex.all().filter { it.comment.get()?.lid() == commentLid }.mapNotNull { it.creator.get()?.lid() }.toSet()

    // ---------- Comment: create / edit / delete ----------
    fun addComment(postLid: Long, authorLid: Long, text: String, parentLid: Long?): Comment {
        val content = text.trim()
        if (content.isEmpty()) throw NgomaException("VALIDATION_FAILED", "comment is empty")
        val post = getPost(postLid)
        // The screen shows one level of replies: a reply to a reply goes under the first comment.
        val parent = parentLid?.let { getComment(it) }?.let { p ->
            if (p.post.get()?.lid() != postLid) throw NgomaException("VALIDATION_FAILED", "parent is on another post")
            p.parentComment.get()?.lid()?.let { getComment(it) } ?: p
        }
        val comment = Comment().apply {
            commentId_ = UUID.randomUUID().toString()
            content_ = content
            createdAt_ = now()
            creator_ = UserRepo.get(authorLid)
            this.post_ = post
            if (parent != null) parentComment_ = parent
        }
        comment.create()
        commentIndex.add(comment.lid()!!)
        return comment
    }

    private fun requireCommentAuthor(c: Comment, userLid: Long) {
        if (c.creator.get()?.lid() != userLid) {
            throw NgomaException("FORBIDDEN", "only the author can change this comment")
        }
        if (isDeleted(c)) throw NgomaException("NOT_FOUND", "comment ${c.lid()} is deleted")
    }

    fun editComment(commentLid: Long, userLid: Long, text: String): Comment {
        val content = text.trim()
        if (content.isEmpty()) throw NgomaException("VALIDATION_FAILED", "comment is empty")
        val c = getComment(commentLid)
        requireCommentAuthor(c, userLid)
        c.content_ = content
        c.updatedAt_ = now()
        c.update()
        return c
    }

    /** Soft delete: the text is erased but the comment stays, so its replies keep their place. */
    fun removeComment(commentLid: Long, userLid: Long) {
        val c = getComment(commentLid)
        requireCommentAuthor(c, userLid)
        c.content_ = ""
        c.deletedAt_ = now()
        c.update()
    }

    /** Used when the whole post is deleted. */
    private fun deleteCommentForGood(c: Comment) {
        val id = c.lid()!!
        commentLikeIndex.all().filter { it.comment.get()?.lid() == id }.forEach {
            val likeId = it.lid()!!
            it.idelete()
            commentLikeIndex.remove(likeId)
        }
        c.idelete()
        commentIndex.remove(id)
    }

    fun toggleCommentLike(commentLid: Long, userLid: Long) {
        val comment = getComment(commentLid)
        if (isDeleted(comment)) throw NgomaException("NOT_FOUND", "comment $commentLid is deleted")
        val existing = commentLikeIndex.all()
            .firstOrNull { it.comment.get()?.lid() == commentLid && it.creator.get()?.lid() == userLid }
        if (existing != null) {
            val id = existing.lid()!!
            existing.idelete()
            commentLikeIndex.remove(id)
            return
        }
        val like = CommentLike().apply {
            commentLikeId_ = UUID.randomUUID().toString()
            createdAt_ = now()
            creator_ = UserRepo.get(userLid)
            this.comment_ = comment
        }
        like.create()
        commentLikeIndex.add(like.lid()!!)
    }
}
