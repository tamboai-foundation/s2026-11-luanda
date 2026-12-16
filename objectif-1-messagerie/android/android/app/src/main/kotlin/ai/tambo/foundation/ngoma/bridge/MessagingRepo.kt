package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.ConversationMember
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.util.UUID
import kotlin.math.abs

/**
 * Conversation + Message CRUD on TModeler, and each user's state in a conversation
 * (ConversationMember). No Flutter code here.
 * Conventions:
 *  - ids are Long, read with lid() (never id_)
 *  - single record: Model.tms.iget(id) (null if missing)
 *  - lists: IdIndex + iget (never filter(), never ibuild())
 *  - not found -> NgomaException("NOT_FOUND"), not author -> NgomaException("FORBIDDEN")
 */
object MessagingRepo {

    private val conversationIndex = IdIndex { id -> Conversation.tms.iget(id) }
    private val messageIndex = IdIndex { id -> Message.tms.iget(id) }
    private val memberIndex = IdIndex { id -> ConversationMember.tms.iget(id) }

    val REPORT_REASONS = setOf("spam", "harassment", "fraud", "inappropriate", "other")

    /** Shown instead of the name of a user whose account was deleted. */
    const val DELETED_ACCOUNT = "Compte supprimé"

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

    /**
     * A private conversation between two people shows the other person's name.
     * If that account was deleted, the conversation stays and says so.
     */
    fun titleFor(c: Conversation, viewerLid: Long): String {
        val others = participantLids(c) - viewerLid
        if (c.conversationType_ == "private" && others.size == 1) {
            val other = User.tms.iget(others.first()) ?: return DELETED_ACCOUNT
            return UserRepo.displayName(other)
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
        // A private conversation has no owner: both people have the same rights.
        member(c, meLid)
        member(c, otherLid)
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
        val me = currentUserLid()
        c.participants.add(UserRepo.get(me))
        c.update()
        conversationIndex.add(c.lid()!!)
        val owner = member(c, me)
        owner.role_ = "owner"
        owner.update()
        return c
    }

    /**
     * Only the owner may rename or delete a conversation.
     * Conversations without an owner (private ones, old test data) stay open to every participant.
     */
    private fun requireOwner(c: Conversation, userLid: Long) {
        val owners = membersOf(c.lid()!!).filter { it.role_ == "owner" }.map { it.user.get()?.lid() }
        if (owners.isNotEmpty() && userLid !in owners) {
            throw NgomaException("FORBIDDEN", "only the owner can change this conversation")
        }
    }

    fun updateConversation(conversationLid: Long, userLid: Long, newTitle: String): Conversation {
        if (newTitle.isBlank()) throw NgomaException("VALIDATION_FAILED", "title is empty")
        val c = getConversation(conversationLid)
        requireOwner(c, userLid)
        c.title_ = newTitle
        c.updatedAt_ = now()
        c.update()
        return c
    }

    /** Deletes the conversation, its messages and the members' states. */
    fun deleteConversation(conversationLid: Long, userLid: Long) {
        val c = getConversation(conversationLid)
        requireOwner(c, userLid)
        membersOf(conversationLid).forEach {
            val id = it.lid()!!
            it.idelete()
            memberIndex.remove(id)
        }
        messagesOf(conversationLid).forEach {
            val id = it.lid()!!
            ReplyRepo.forgetMessage(id)
            it.idelete()
            messageIndex.remove(id)
        }
        c.idelete()
        conversationIndex.remove(conversationLid)
    }

    // ---------- Member state (mute, archive, pin, block, read) ----------
    fun membersOf(conversationLid: Long): List<ConversationMember> =
        memberIndex.all().filter { it.conversation.get()?.lid() == conversationLid }

    /**
     * The state of this user in this conversation. Created on first use, so
     * conversations made before this model existed also get one.
     */
    fun member(c: Conversation, userLid: Long): ConversationMember {
        val conversationLid = c.lid()!!
        membersOf(conversationLid).firstOrNull { it.user.get()?.lid() == userLid }?.let { return it }
        val m = ConversationMember().apply {
            memberId_ = UUID.randomUUID().toString()
            conversation_ = c
            user_ = UserRepo.get(userLid)
            createdAt_ = now()
        }
        m.create()
        memberIndex.add(m.lid()!!)
        return m
    }

    /** Only a participant can change their state in a conversation. */
    private fun myMember(conversationLid: Long, userLid: Long): ConversationMember {
        val c = getConversation(conversationLid)
        if (!isVisibleTo(c, userLid)) throw NgomaException("FORBIDDEN", "not a participant")
        return member(c, userLid)
    }

    /** Changes one state of the user and saves it. */
    private fun changeMember(conversationLid: Long, userLid: Long, change: ConversationMember.() -> Unit): ConversationMember {
        val m = myMember(conversationLid, userLid)
        m.change()
        m.updatedAt_ = now()
        m.update()
        return m
    }

    fun setMuted(conversationLid: Long, userLid: Long, value: Boolean) =
        changeMember(conversationLid, userLid) { muted_ = value }

    fun setArchived(conversationLid: Long, userLid: Long, value: Boolean) =
        changeMember(conversationLid, userLid) { archived_ = value }

    fun setPinned(conversationLid: Long, userLid: Long, value: Boolean) =
        changeMember(conversationLid, userLid) { pinned_ = value }

    fun setBlocked(conversationLid: Long, userLid: Long, value: Boolean) =
        changeMember(conversationLid, userLid) { blocked_ = value }

    /** Everything up to the last message is read. */
    fun markRead(conversationLid: Long, userLid: Long) {
        val last = messagesOf(conversationLid).lastOrNull()?.lid() ?: 0L
        changeMember(conversationLid, userLid) {
            lastReadMessageId_ = last
            markedUnread_ = false
        }
    }

    fun markUnread(conversationLid: Long, userLid: Long) =
        changeMember(conversationLid, userLid) { markedUnread_ = true }

    /** Messages from the other people sent after the last one I read. */
    fun unreadCount(conversationLid: Long, userLid: Long, member: ConversationMember?): Int {
        val lastRead = member?.lastReadMessageId_ ?: 0L
        return messagesOf(conversationLid).count {
            it.creator.get()?.lid() != userLid && it.lid()!! > lastRead
        }
    }

    /** Total for the badge. Archived conversations are not counted. */
    fun totalUnread(userLid: Long): Int =
        conversations().filter { isVisibleTo(it, userLid) }.sumOf { c ->
            val m = member(c, userLid)
            if (m.archived_) 0
            else unreadCount(c.lid()!!, userLid, m).let { if (it == 0 && m.markedUnread_) 1 else it }
        }

    /** True when one of the participants has blocked the conversation: nobody can write in it. */
    fun isBlocked(conversationLid: Long): Boolean = membersOf(conversationLid).any { it.blocked_ }

    /**
     * Reports are not stored yet (there is no Report model): the reason is only checked.
     * The Dart screen only needs the call to succeed.
     */
    fun report(conversationLid: Long, userLid: Long, reason: String, messageLid: Long?) {
        if (reason !in REPORT_REASONS) throw NgomaException("VALIDATION_FAILED", "unknown reason $reason")
        myMember(conversationLid, userLid)
        if (messageLid != null) requireInConversation(messageLid, conversationLid)
    }

    // ---------- Message: read ----------
    fun messages(): List<Message> = messageIndex.all()

    fun messagesOf(conversationLid: Long): List<Message> =
        messages()
            .filter { it.messaging.get()?.lid() == conversationLid }
            .sortedBy { it.lid() }

    fun getMessage(messageLid: Long): Message =
        Message.tms.iget(messageLid) ?: throw NgomaException("NOT_FOUND", "message $messageLid")

    /** Messages of the conversation that contain the text, newest first. */
    fun searchMessages(conversationLid: Long, query: String): List<Message> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return messagesOf(conversationLid).filter { it.content_.contains(term, ignoreCase = true) }.reversed()
    }

    fun requireInConversation(messageLid: Long, conversationLid: Long) {
        if (getMessage(messageLid).messaging.get()?.lid() != conversationLid) {
            throw NgomaException("NOT_FOUND", "message $messageLid")
        }
    }

    // ---------- Message: create ----------
    fun sendMessage(conversationLid: Long, authorLid: Long, text: String, allowEmpty: Boolean = false): Message {
        if (text.isBlank() && !allowEmpty) throw NgomaException("VALIDATION_FAILED", "content is empty")
        val conv = getConversation(conversationLid)
        if (isBlocked(conversationLid)) throw NgomaException("FORBIDDEN", "this conversation is blocked")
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
        if (msg.creator.get()?.lid() != userLid) {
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
        ReplyRepo.forgetMessage(messageLid)
        msg.idelete() // returns 0 even on success
        messageIndex.remove(messageLid)
    }
}
