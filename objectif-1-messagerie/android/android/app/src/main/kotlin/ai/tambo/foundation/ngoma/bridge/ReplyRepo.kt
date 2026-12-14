package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.MessageReaction
import ai.tambo.foundation.ngoma.models.MessageReply
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.text.BreakIterator
import java.util.UUID

/**
 * Replies (a message that quotes another one) and reactions under a message.
 * Same conventions as MessagingRepo: ids are Long read with lid(), lists through IdIndex + iget,
 * optional relations read with .get()?. (the `_` property throws when the field is empty).
 * Rules:
 *  - a reply quotes a message of the same conversation (NOT_FOUND otherwise)
 *  - one reaction per user and per message: reacting again replaces it, no key removes it
 *  - only a participant can react, and nobody can react in a blocked conversation (FORBIDDEN)
 *  - a reaction key is a name from REACTION_KEYS or one emoji (VALIDATION_FAILED otherwise)
 */
object ReplyRepo {

    private val replyIndex = IdIndex { id -> MessageReply.tms.iget(id) }
    private val reactionIndex = IdIndex { id -> MessageReaction.tms.iget(id) }

    /** The reactions shown in the picker (Dart reads them from getCapabilities). */
    val REACTION_KEYS = listOf("like", "heart", "laugh", "wow", "sad", "fire")

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    // ---------- Replies ----------
    /** Saves "reply answers repliedToLid". The quoted message must be in the same conversation. */
    fun linkReply(reply: Message, repliedToLid: Long, conversationLid: Long): MessageReply {
        MessagingRepo.requireInConversation(repliedToLid, conversationLid)
        val link = MessageReply().apply {
            replyId_ = UUID.randomUUID().toString()
            createdAt_ = now()
            message_ = reply
            repliedTo_ = MessagingRepo.getMessage(repliedToLid)
        }
        link.create()
        replyIndex.add(link.lid()!!)
        return link
    }

    /** The link of this reply, or null when the message is not a reply. */
    fun replyOf(messageLid: Long): MessageReply? =
        replyIndex.all().firstOrNull { it.message.get()?.lid() == messageLid }

    // ---------- Reactions ----------
    fun reactionsOf(messageLid: Long): List<MessageReaction> =
        reactionIndex.all().filter { it.message.get()?.lid() == messageLid }

    /** A name from the list, or a single emoji (one symbol, even if it is made of several chars). */
    private fun isValidKey(key: String): Boolean {
        if (key in REACTION_KEYS) return true
        val symbols = BreakIterator.getCharacterInstance().apply { setText(key) }
        var count = 0
        while (symbols.next() != BreakIterator.DONE) count++
        return count == 1 && !key[0].isLetterOrDigit() && !key[0].isWhitespace()
    }

    /** Sets, replaces or (key null or empty) removes the user's reaction. */
    fun react(conversationLid: Long, messageLid: Long, userLid: Long, key: String?) {
        MessagingRepo.requireInConversation(messageLid, conversationLid)
        val conversation = MessagingRepo.getConversation(conversationLid)
        if (!MessagingRepo.isVisibleTo(conversation, userLid)) {
            throw NgomaException("FORBIDDEN", "not a participant")
        }
        if (MessagingRepo.isBlocked(conversationLid)) {
            throw NgomaException("FORBIDDEN", "this conversation is blocked")
        }
        val existing = reactionsOf(messageLid).firstOrNull { it.user.get()?.lid() == userLid }

        if (key.isNullOrEmpty()) {
            existing?.let { deleteReaction(it) }
            return
        }
        if (!isValidKey(key)) throw NgomaException("VALIDATION_FAILED", "unknown reaction $key")

        if (existing != null) {
            existing.reactionKey_ = key
            existing.updatedAt_ = now()
            existing.update()
            return
        }
        val reaction = MessageReaction().apply {
            reactionId_ = UUID.randomUUID().toString()
            reactionKey_ = key
            createdAt_ = now()
            message_ = MessagingRepo.getMessage(messageLid)
            user_ = UserRepo.get(userLid)
        }
        reaction.create()
        reactionIndex.add(reaction.lid()!!)
    }

    private fun deleteReaction(r: MessageReaction) {
        val id = r.lid()!!
        r.idelete()
        reactionIndex.remove(id)
    }

    // ---------- Clean up ----------
    /**
     * Called before a message is deleted: its reactions and its own reply link go away.
     * Replies that quoted it stay, and show "Message supprimé" as the quote.
     */
    fun forgetMessage(messageLid: Long) {
        reactionsOf(messageLid).forEach { deleteReaction(it) }
        replyOf(messageLid)?.let {
            val id = it.lid()!!
            it.idelete()
            replyIndex.remove(id)
        }
    }
}
