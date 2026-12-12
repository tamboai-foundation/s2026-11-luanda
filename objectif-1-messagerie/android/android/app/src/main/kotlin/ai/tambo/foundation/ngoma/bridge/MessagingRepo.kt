package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.User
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

    // ---------- Users ----------
    fun users(): List<User> = userIndex.all()

    fun getUser(userLid: Long): User =
        User.tms.iget(userLid) ?: throw NgomaException("NOT_FOUND", "user $userLid")

    /** Temporary helper until the account module creates users. */
    fun createUser(userId: String, username: String): User {
        val u = User().apply { userId_ = userId; username_ = username; createdAt_ = now() }
        u.create()
        userIndex.add(u.lid()!!)
        return u
    }

    fun displayName(u: User): String =
        "${u.firstName_} ${u.lastName_}".trim().ifBlank { u.username_ }

    fun searchUsers(query: String, excludeLid: Long): List<User> =
        users().filter {
            it.lid() != excludeLid &&
                (query.isBlank() || displayName(it).contains(query, ignoreCase = true) ||
                    it.username_.contains(query, ignoreCase = true))
        }

    // ---------- Conversation ----------
    fun conversations(): List<Conversation> = conversationIndex.all()

    /** Ids from participants.ids come back with a minus sign, so we use abs(). */
    fun participantLids(c: Conversation): Set<Long> = c.participants.ids.map { abs(it) }.toSet()

    /** A private conversation between two people shows the other person's name. */
    fun titleFor(c: Conversation, viewerLid: Long): String {
        val others = participantLids(c) - viewerLid
        if (c.conversationType_ == "private" && others.size == 1) {
            return displayName(getUser(others.first()))
        }
        return c.title_
    }

    /** Returns the existing private conversation of the two users, or creates it. */
    fun openDirect(meLid: Long, otherLid: Long): Conversation {
        if (meLid == otherLid) throw NgomaException("VALIDATION_FAILED", "cannot talk to yourself")
        val me = getUser(meLid)
        val other = getUser(otherLid)
        val pair = setOf(meLid, otherLid)
        conversations()
            .firstOrNull { it.conversationType_ == "private" && participantLids(it) == pair }
            ?.let { return it }
        val c = Conversation().apply {
            conversationId_ = UUID.randomUUID().toString()
            conversationType_ = "private"
            title_ = displayName(other)
            createdAt_ = now()
        }
        c.create()
        c.participants.add(me)
        c.participants.add(other)
        c.update()
        conversationIndex.add(c.lid()!!)
        return c
    }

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
