package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.util.UUID

/**
 * Conversation + Message CRUD on TModeler. No Flutter code here.
 * Conventions:
 *  - ids are Long, read with lid() (never id_)
 *  - single record: Model.tms.iget(id) (null if missing)
 *  - lists: IdIndex + iget (never filter(), never ibuild())
 *  - not found -> NgomaException("NOT_FOUND"), not author -> NgomaException("FORBIDDEN")
 */
object MessagingRepo {

    private val userIndex = IdIndex { id -> User.tms.iget(id) }
    private val conversationIndex = IdIndex { id -> Conversation.tms.iget(id) }
    private val messageIndex = IdIndex { id -> Message.tms.iget(id) }

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    // ---------- Current user ----------
    /** Temporary local user until the account module provides the logged-in one. */
    fun currentUserLid(): Long {
        userIndex.all().firstOrNull { it.userId_ == "local-me" }?.let { return it.lid()!! }
        val me = User().apply { userId_ = "local-me"; username_ = "me" }
        me.create()
        userIndex.add(me.lid()!!)
        return me.lid()!!
    }

    // ---------- Conversation ----------
    fun conversations(): List<Conversation> = conversationIndex.all()

    fun getConversation(conversationLid: Long): Conversation =
        Conversation.tms.iget(conversationLid)
            ?: throw NgomaException("NOT_FOUND", "conversation $conversationLid")

    fun createConversation(title: String): Conversation {
        if (title.isBlank()) throw NgomaException("VALIDATION_FAILED", "title is empty")
        val c = Conversation().apply {
            conversationId_ = UUID.randomUUID().toString()
            title_ = title
            createdAt_ = now()
        }
        c.create()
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
        val author = User.tms.iget(authorLid)
            ?: throw NgomaException("NOT_FOUND", "user $authorLid")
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
