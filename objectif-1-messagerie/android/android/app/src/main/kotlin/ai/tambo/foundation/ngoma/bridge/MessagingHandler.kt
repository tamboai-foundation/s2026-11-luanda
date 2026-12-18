package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget
import android.content.Context
import kotlin.math.abs

/** Channel wiring for com.ngoma/messaging. Business rules live in MessagingRepo. */
class MessagingHandler(context: Context, private val events: EventHub) : BaseHandler("com.ngoma/messaging") {

    init { MessageMediaRepo.configure(context.applicationContext.filesDir) }

    /** Lets Dart match its pending copy with the saved message (in memory only). */
    private val clientIds = mutableMapOf<Long, Long>()

    // Dart shows a button only when its feature is in this list.
    private val features = listOf(
        "edit", "deleteForEveryone", "newConversation",
        "mute", "archive", "pin", "markUnread", "block", "report", "search",
        "reply", "react"
    )

    override fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "getCapabilities" -> mapOf("features" to features, "reactions" to ReplyRepo.REACTION_KEYS)
        "loadConversations" -> loadConversations(args)
        "searchRecipients" -> searchRecipients(args)
        "openDirectConversation" -> openDirectConversation(args)
        "openConversation" -> openConversation(args)
        "loadMessages" -> loadMessages(args)
        "searchMessages" -> searchMessages(args)
        "setMuted" -> changeState(args) { id, me, value -> MessagingRepo.setMuted(id, me, value) }
        "setArchived" -> changeState(args) { id, me, value -> MessagingRepo.setArchived(id, me, value) }
        "setPinned" -> changeState(args) { id, me, value -> MessagingRepo.setPinned(id, me, value) }
        "setBlocked" -> setBlocked(args)
        "markConversationUnread" -> markConversationUnread(args)
        "markConversationRead" -> markConversationRead(args)
        "getUnreadCount" -> MessagingRepo.totalUnread(MessagingRepo.currentUserLid())
        "reportConversation" -> reportConversation(args)
        // Everything is returned on the first load.
        "loadMoreConversations", "loadMoreMessages" -> page(emptyList())
        // Not built yet: answer "nothing" so the screens keep working.
        "loadOutbox", "loadMoreOutbox" -> page(emptyList())
        "loadPeerStatus" -> emptyMap<String, Any>()
        "setTyping", "saveDraft", "loadActiveCall" -> null
        "getUnreadForSubject" -> 0
        "sendMessage" -> sendMessage(args)
        "prepareAttachment" -> MessageMediaRepo.prepare(
            args.int("conversationId").toLong(), MessagingRepo.currentUserLid(),
            (args["sourceUri"] as? String).orEmpty(), (args["type"] as? String).orEmpty(),
            (args["label"] as? String).orEmpty(), args["mimeType"] as? String,
            (args["sizeBytes"] as? Number)?.toLong(), (args["durationMs"] as? Number)?.toLong(),
            args["waveform"] as? List<*>
        )
        "discardAttachment" -> { MessageMediaRepo.discard(args.int("conversationId").toLong(), args.int("attachmentId").toLong(), MessagingRepo.currentUserLid()); null }
        "editMessage" -> editMessage(args)
        "deleteMessage" -> deleteMessage(args)
        "reactToMessage" -> reactToMessage(args)
        "getUnreadCountsByKind" -> emptyMap<String, Int>()
        else -> throw NgomaException("NOT_IMPLEMENTED")
    }

    private fun page(items: List<Map<String, Any?>>) = mapOf("items" to items, "hasMore" to false)

    // ---------- Conversation ----------
    /**
     * The list asked by the screen: archived ones or the others, optionally only the unread ones.
     * Pinned conversations come first, then the most recent activity.
     */
    private fun loadConversations(args: Map<String, Any?>): Map<String, Any> {
        val kind = args["kind"] as? String
        if (kind != null && kind != "direct") return page(emptyList())
        val archived = args["archived"] == true
        val unreadOnly = args["unreadOnly"] == true
        val search = (args["search"] as? String).orEmpty()
        val me = MessagingRepo.currentUserLid()
        val byConversation = MessagingRepo.messages().groupBy { it.messaging.get()?.lid() }
        val items = MessagingRepo.conversations()
            .filter { MessagingRepo.isVisibleTo(it, me) && MessagingRepo.titleFor(it, me).contains(search, ignoreCase = true) }
            .map { conversationMap(it, byConversation[it.lid()]?.lastOrNull(), me) }
            .filter { it["isArchived"] == archived }
            .filter { !unreadOnly || (it["unreadCount"] as Int) > 0 || it["isMarkedUnread"] == true }
            // Message ids grow with time, so the biggest id is the latest activity.
            .sortedWith(
                compareByDescending<Map<String, Any?>> { it["isPinned"] == true }
                    .thenByDescending { it["lastActivity"] as Long }
            )
            .map { it - "lastActivity" }
        return page(items)
    }

    private fun openConversation(args: Map<String, Any?>): Map<String, Any?> {
        val id = args.int("conversationId").toLong()
        return reload(id, MessagingRepo.currentUserLid())
    }

    private fun conversationMap(c: Conversation, last: Message?, me: Long): Map<String, Any?> {
        val id = c.lid()!!
        val state = MessagingRepo.member(c, me)
        val blocked = MessagingRepo.isBlocked(id)
        return mapOf(
            "id" to id,
            "service" to "other",
            "kind" to "direct",
            "title" to MessagingRepo.titleFor(c, me),
            "subtitle" to "",
            "lastMessage" to last?.content_,
            "lastMessageAt" to last?.sentAt_?.toString(),
            "lastMessageIsMine" to (last != null && last.creator.get()?.lid() == me),
            "unreadCount" to MessagingRepo.unreadCount(id, me, state),
            "isMarkedUnread" to state.markedUnread_,
            "isMuted" to state.muted_,
            "isArchived" to state.archived_,
            "isPinned" to state.pinned_,
            // Only the person who blocked sees "blocked" (and can unblock); nobody can send.
            "isBlocked" to state.blocked_,
            "canSend" to !blocked,
            // Used for sorting only, removed before sending to Dart.
            "lastActivity" to (last?.lid() ?: id),
            // Empty lists hide the attachment and call buttons.
            "inputMethods" to listOf("gallery", "document", "audio", "voice"),
            "callMethods" to emptyList<String>(),
            "features" to features
        )
    }

    /** Opens the conversation again so Dart gets the new state. */
    private fun reload(conversationId: Long, me: Long): Map<String, Any?> =
        conversationMap(
            MessagingRepo.getConversation(conversationId),
            MessagingRepo.messagesOf(conversationId).lastOrNull(),
            me
        ) - "lastActivity"

    /** setMuted, setArchived, setPinned: same arguments {conversationId, value}, same answer. */
    private fun changeState(
        args: Map<String, Any?>,
        change: (conversationId: Long, me: Long, value: Boolean) -> Unit
    ): Map<String, Any?> {
        val id = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        change(id, me, args["value"] == true)
        events.emit("conversations")
        events.emit("unread")
        return reload(id, me)
    }

    private fun setBlocked(args: Map<String, Any?>): Map<String, Any?> {
        val result = changeState(args) { id, me, value -> MessagingRepo.setBlocked(id, me, value) }
        events.emit("messages:${args.int("conversationId")}")
        return result
    }

    private fun markConversationUnread(args: Map<String, Any?>): Map<String, Any?> {
        val id = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        MessagingRepo.markUnread(id, me)
        events.emit("unread")
        events.emit("conversations")
        return reload(id, me)
    }

    private fun markConversationRead(args: Map<String, Any?>): Any? {
        MessagingRepo.markRead(args.int("conversationId").toLong(), MessagingRepo.currentUserLid())
        events.emit("unread")
        events.emit("conversations")
        return null
    }

    private fun reportConversation(args: Map<String, Any?>): Any? {
        MessagingRepo.report(
            args.int("conversationId").toLong(),
            MessagingRepo.currentUserLid(),
            (args["reason"] as? String).orEmpty(),
            (args["messageId"] as? Number)?.toLong()
        )
        return null
    }

    private fun searchRecipients(args: Map<String, Any?>): Map<String, Any> {
        val me = MessagingRepo.currentUserLid()
        return page(
            UserRepo.search((args["query"] as? String).orEmpty(), me).map {
                mapOf(
                    "id" to it.lid(),
                    "displayName" to UserRepo.displayName(it),
                    "subtitle" to "@${it.username_}"
                )
            }
        )
    }

    private fun openDirectConversation(args: Map<String, Any?>): Map<String, Any?> {
        val me = MessagingRepo.currentUserLid()
        val c = MessagingRepo.openDirect(me, args.int("recipientId").toLong())
        events.emit("conversations")
        return reload(c.lid()!!, me)
    }

    // ---------- Message ----------
    private fun searchMessages(args: Map<String, Any?>): Map<String, Any> {
        val conversationId = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        return page(
            MessagingRepo.searchMessages(conversationId, (args["query"] as? String).orEmpty())
                .map { messageMap(it, conversationId, me) }
        )
    }

    private fun loadMessages(args: Map<String, Any?>): Map<String, Any> {
        val conversationId = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        return page(MessagingRepo.messagesOf(conversationId).map { messageMap(it, conversationId, me) })
    }

    private fun sendMessage(args: Map<String, Any?>): Map<String, Any?> {
        val conversationId = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        val replyToId = (args["replyToId"] as? Number)?.toLong()
        val attachmentIds = (args["attachmentIds"] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }.orEmpty()
        if (attachmentIds.isNotEmpty()) MessageMediaRepo.validateDrafts(conversationId, attachmentIds, me)
        // Checked before sending, so a wrong quote does not leave a message behind.
        if (replyToId != null) MessagingRepo.requireInConversation(replyToId, conversationId)
        val message = MessagingRepo.sendMessage(conversationId, me, args["text"] as? String ?: "", allowEmpty = attachmentIds.isNotEmpty())
        MessageMediaRepo.attachDrafts(conversationId, attachmentIds, message)
        if (replyToId != null) ReplyRepo.linkReply(message, replyToId, conversationId)
        (args["clientMessageId"] as? Number)?.let { clientIds[message.lid()!!] = it.toLong() }
        changed(conversationId)
        return messageMap(message, conversationId, me)
    }

    private fun editMessage(args: Map<String, Any?>): Map<String, Any?> {
        val conversationId = args.int("conversationId").toLong()
        val messageId = args.int("messageId").toLong()
        val me = MessagingRepo.currentUserLid()
        MessagingRepo.requireInConversation(messageId, conversationId)
        val message = MessagingRepo.editMessage(messageId, me, args["text"] as? String ?: "")
        changed(conversationId)
        return messageMap(message, conversationId, me)
    }

    private fun deleteMessage(args: Map<String, Any?>): Any? {
        val conversationId = args.int("conversationId").toLong()
        val messageId = args.int("messageId").toLong()
        if (args["forEveryone"] != true) {
            throw NgomaException("VALIDATION_FAILED", "delete for me is not supported yet")
        }
        MessagingRepo.requireInConversation(messageId, conversationId)
        MessageMediaRepo.deleteForMessage(messageId)
        MessagingRepo.deleteMessage(messageId, MessagingRepo.currentUserLid())
        clientIds.remove(messageId)
        changed(conversationId)
        return null // the channel cannot encode Unit
    }

    /** Sets, replaces or (key null) removes my reaction, and returns the message. */
    private fun reactToMessage(args: Map<String, Any?>): Map<String, Any?> {
        val conversationId = args.int("conversationId").toLong()
        val messageId = args.int("messageId").toLong()
        val me = MessagingRepo.currentUserLid()
        ReplyRepo.react(conversationId, messageId, me, args["key"] as? String)
        events.emit("messages:$conversationId")
        return messageMap(MessagingRepo.getMessage(messageId), conversationId, me)
    }

    /** The quoted message above a reply. A deleted one shows "Message supprimé". */
    private fun quoteMap(messageId: Long, me: Long): Map<String, Any?>? {
        val link = ReplyRepo.replyOf(messageId) ?: return null
        val quoted = link.repliedTo.get()
            ?: return mapOf(
                // The relation keeps the id (with a minus sign) even after the message is deleted.
                "id" to abs(link.repliedTo.dep.get() ?: 0L),
                "senderLabel" to "",
                "preview" to "Message supprimé"
            )
        val authorId = quoted.creator.get()?.lid()
        val sender = when {
            authorId == me -> "Vous"
            authorId == null -> MessagingRepo.DELETED_ACCOUNT
            else -> User.tms.iget(authorId)?.let { UserRepo.displayName(it) } ?: MessagingRepo.DELETED_ACCOUNT
        }
        return mapOf("id" to quoted.lid(), "senderLabel" to sender, "preview" to quoted.content_)
    }

    /** One entry per key: how many people chose it, and whether I did. */
    private fun reactionsMap(messageId: Long, me: Long): List<Map<String, Any?>> =
        ReplyRepo.reactionsOf(messageId)
            .groupBy { it.reactionKey_ }
            .map { (key, list) ->
                mapOf(
                    "key" to key,
                    "count" to list.size,
                    "isMine" to list.any { it.user.get()?.lid() == me }
                )
            }

    private fun messageMap(m: Message, conversationId: Long, me: Long): Map<String, Any?> {
        val id = m.lid()!!
        val authorId = m.creator.get()?.lid()
        val mine = authorId == me
        val quote = quoteMap(id, me)
        return mapOf(
            "id" to id,
            "clientMessageId" to clientIds[id],
            "conversationId" to conversationId,
            "content" to m.content_,
            "type" to "text",
            "senderLabel" to authorId?.let { User.tms.iget(it)?.username_ }.orEmpty(),
            "isMine" to mine,
            "createdAt" to m.sentAt_?.toString(),
            "editedAt" to runCatching { m.updatedAt_?.toString() }.getOrNull(),
            "delivery" to "sent",
            "canEdit" to mine,
            "canDeleteForEveryone" to mine,
            "replyToId" to quote?.get("id"),
            "replyTo" to quote,
            "reactions" to reactionsMap(id, me),
            "attachments" to MessageMediaRepo.forMessage(id)
        )
    }

    private fun changed(conversationId: Long) {
        events.emit("messages:$conversationId")
        events.emit("conversations")
    }
}
