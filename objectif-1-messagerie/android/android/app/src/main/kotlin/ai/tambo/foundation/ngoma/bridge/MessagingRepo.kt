package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.util.UUID
import kotlin.math.abs

/**
 * Conversation + Message CRUD on TModeler. No Flutter code here.
 * Conventions:
 *  - ids are Long, read with lid() (never id_)
 *  - single record: Model.tms.iget(id) (null if missing)
 *  - lists: IdIndex + iget (never filter(), never ibuild())
 *  - not found -> NgomaException("NOT_FOUND"), not author -> NgomaException("FORBIDDEN")
 */
object MessagingRepo {

    private val conversationIndex = IdIndex { id -> Conversation.tms.iget(id) }
    private val messageIndex = IdIndex { id -> Message.tms.iget(id) }

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    // ---------- Current user ----------
    /** The logged-in user, or a temporary local user when nobody is logged in. */
    fun currentUserLid(): Long {
        Session.userLid?.let { return it }
        UserRepo.all().firstOrNull { it.userId_ == "local-me" }?.let { return it.lid()!! }
        return UserRepo.create("local-me", "me").lid()!!
    }

    // ---------- Conversation ----------
    fun conversations(): List<Conversation> = conversationIndex.all()

    fun getConversation(conversationLid: Long): Conversation =
        Conversation.tms.iget(conversationLid)
            ?: throw NgomaException("NOT_FOUND", "conversation $conversationLid")

    /** Ids from participants.ids come back with a minus sign, so we use abs(). */
    fun participantLids(c: Conversation): Set<Long> = c.participants.ids.map { abs(it) }.toSet()

    /** Conversations with no participants (old test data) stay visible to everyone. */
    fun isVisibleTo(c: Conversation, userLid: Long): Boolean {
        val ids = participantLids(c)
        return ids.isEmpty() || userLid in ids
    }

    /** A private conversation between two people shows the other person's name. */
    fun titleFor(c: Conversation, viewerLid: Long): String {
        val others = participantLids(c) - viewerLid
        if (c.conversationType_ == "private" && others.size == 1) {
            return UserRepo.displayName(UserRepo.get(others.first()))
        }
        return c.title_
    }

    /** Returns the existing private conversation of the two users, or creates it. */
    fun openDirect(meLid: Long, otherLid: Long): Conversation {
        if (meLid == otherLid) throw NgomaException("VALIDATION_FAILED", "cannot talk to yourself")
        val me = UserRepo.get(meLid)
        val other = UserRepo.get(otherLid)
        val pair = setOf(meLid, otherLid)
        conversations()
            .firstOrNull { it.conversationType_ == "private" && participantLids(it) == pair }
            ?.let { return it }
        val c = Conversation().apply {
            conversationId_ = UUID.randomUUID().toString()
            conversationType_ = "private"
            title_ = UserRepo.displayName(other)
            createdAt_ = now()
        }
        c.create()
        c.participants.add(me)
        c.participants.add(other)
        c.update()
        conversationIndex.add(c.lid()!!)
        return c
    }

    fun createConversation(title: String): Conversation {
        if (title.isBlank()) throw NgomaException("VALIDATION_FAILED", "title is empty")
        val c = Conversation().apply {
            conversationId_ = UUID.randomUUID().toString()
            title_ = title
            createdAt_ = now()
        }
        c.create()
        c.participants.add(UserRepo.get(currentUserLid()))
        c.update()
        conversationIndex.add(c.lid()!!)
        return c
    }

    // Conversation has no owner field yet, so there is no permission check here.
    fun updateConversation(conversationLid: Long, newTitle: String): Conversation {
        if (newTitle.isBlank()) throw NgomaException("VALIDATION_FAILED", "title is empty")
        val c = getConversation(conversationLid)
        c.title_ = newTitle
        c.updatedAt_ = now()
        c.update()
        return c
    }

    /** Deletes the conversation and its messages. */
    fun deleteConversation(conversationLid: Long) {
        val c = getConversation(conversationLid)
        messagesOf(conversationLid).forEach {
            val id = it.lid()!!
            it.idelete()
            messageIndex.remove(id)
        }
        c.idelete()
        conversationIndex.remove(conversationLid)
    }

    // ---------- Message: read ----------
    fun messages(): List<Message> = messageIndex.all()

    fun messagesOf(conversationLid: Long): List<Message> =
        messages()
            .filter { it.messaging_?.lid() == conversationLid }
            .sortedBy { it.lid() }

    fun getMessage(messageLid: Long): Message =
        Message.tms.iget(messageLid) ?: throw NgomaException("NOT_FOUND", "message $messageLid")

    fun requireInConversation(messageLid: Long, conversationLid: Long) {
        if (getMessage(messageLid).messaging_?.lid() != conversationLid) {
            throw NgomaException("NOT_FOUND", "message $messageLid")
        }
    }

    // ---------- Message: create ----------
    fun sendMessage(conversationLid: Long, authorLid: Long, text: String): Message {
        if (text.isBlank()) throw NgomaException("VALIDATION_FAILED", "content is empty")
        val conv = getConversation(conversationLid)
        val author = UserRepo.get(authorLid)
        val msg = Message().apply {
            messageId_ = UUID.randomUUID().toString()
            content_ = text
            sentAt_ = now()
            creator_ = author
            messaging_ = conv
        }
        msg.create()
        messageIndex.add(msg.lid()!!)
        return msg
    }

    // ---------- Message: edit / delete (author only) ----------
    private fun requireAuthor(msg: Message, userLid: Long) {
        if (msg.creator_?.lid() != userLid) {
            throw NgomaException("FORBIDDEN", "only the author can change this message")
        }
    }

    fun editMessage(messageLid: Long, userLid: Long, newText: String): Message {
        if (newText.isBlank()) throw NgomaException("VALIDATION_FAILED", "content is empty")
        val msg = getMessage(messageLid)
        requireAuthor(msg, userLid)
        msg.content_ = newText
        msg.updatedAt_ = now()
        msg.update()
        return msg
    }

    fun deleteMessage(messageLid: Long, userLid: Long) {
        val msg = getMessage(messageLid)
        requireAuthor(msg, userLid)
        msg.idelete() // returns 0 even on success
        messageIndex.remove(messageLid)
    }
}
