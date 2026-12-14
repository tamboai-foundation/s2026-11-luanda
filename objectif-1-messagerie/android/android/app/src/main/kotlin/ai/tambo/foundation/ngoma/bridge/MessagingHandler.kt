package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget

/** Channel wiring for com.ngoma/messaging. Business rules live in MessagingRepo. */
class MessagingHandler(private val events: EventHub) : BaseHandler("com.ngoma/messaging") {

    /** Lets Dart match its pending copy with the saved message (in memory only). */
    private val clientIds = mutableMapOf<Long, Long>()

    private val features = listOf("edit", "deleteForEveryone", "newConversation")

    override fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "getCapabilities" -> mapOf("features" to features, "reactions" to emptyList<String>())
        "loadConversations" -> loadConversations(args)
        "searchRecipients" -> searchRecipients(args)
        "openDirectConversation" -> openDirectConversation(args)
        "openConversation" -> openConversation(args)
        "loadMessages" -> loadMessages(args)
        // Everything is returned on the first load.
        "loadMoreConversations", "loadMoreMessages" -> page(emptyList())
        // Not built yet: answer "nothing" so the screens keep working.
        "loadOutbox", "loadMoreOutbox" -> page(emptyList())
        "loadPeerStatus" -> emptyMap<String, Any>()
        "setTyping", "saveDraft", "loadActiveCall" -> null
        "getUnreadForSubject" -> 0
        "sendMessage" -> sendMessage(args)
        "editMessage" -> editMessage(args)
        "deleteMessage" -> deleteMessage(args)
        // Unread state is not tracked yet.
        "markConversationRead" -> null
        "getUnreadCount" -> 0
        "getUnreadCountsByKind" -> emptyMap<String, Int>()
        else -> throw NgomaException("NOT_IMPLEMENTED")
    }

    private fun page(items: List<Map<String, Any?>>) = mapOf("items" to items, "hasMore" to false)

    // ---------- Conversation ----------
    private fun loadConversations(args: Map<String, Any?>): Map<String, Any> {
        val kind = args["kind"] as? String
        if (args["archived"] == true || args["unreadOnly"] == true ||
            (kind != null && kind != "direct")
        ) {
            return page(emptyList())
        }
        val search = (args["search"] as? String).orEmpty()
        val me = MessagingRepo.currentUserLid()
        val byConversation = MessagingRepo.messages().groupBy { it.messaging_?.lid() }
        return page(
            MessagingRepo.conversations()
                .filter { MessagingRepo.isVisibleTo(it, me) && MessagingRepo.titleFor(it, me).contains(search, ignoreCase = true) }
                .map { conversationMap(it, byConversation[it.lid()]?.lastOrNull(), me) }
        )
    }

    private fun openConversation(args: Map<String, Any?>): Map<String, Any?> {
        val id = args.int("conversationId").toLong()
        return conversationMap(
            MessagingRepo.getConversation(id),
            MessagingRepo.messagesOf(id).lastOrNull(),
            MessagingRepo.currentUserLid()
        )
    }

    private fun conversationMap(c: Conversation, last: Message?, me: Long): Map<String, Any?> = mapOf(
        "id" to c.lid(),
        "service" to "other",
        "kind" to "direct",
        "title" to MessagingRepo.titleFor(c, me),
        "subtitle" to "",
        "lastMessage" to last?.content_,
        "lastMessageAt" to last?.sentAt_?.toString(),
        "lastMessageIsMine" to (last != null && last.creator_?.lid() == me),
        "canSend" to true,
        // Empty lists hide the attachment and call buttons.
        "inputMethods" to emptyList<String>(),
        "callMethods" to emptyList<String>(),
        "features" to features
    )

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
        return conversationMap(c, MessagingRepo.messagesOf(c.lid()!!).lastOrNull(), me)
    }

    // ---------- Message ----------
    private fun loadMessages(args: Map<String, Any?>): Map<String, Any> {
        val conversationId = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        return page(MessagingRepo.messagesOf(conversationId).map { messageMap(it, conversationId, me) })
    }

    private fun sendMessage(args: Map<String, Any?>): Map<String, Any?> {
        val conversationId = args.int("conversationId").toLong()
        val me = MessagingRepo.currentUserLid()
        val message = MessagingRepo.sendMessage(conversationId, me, args["text"] as? String ?: "")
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
        MessagingRepo.deleteMessage(messageId, MessagingRepo.currentUserLid())
        clientIds.remove(messageId)
        changed(conversationId)
        return null // the channel cannot encode Unit
    }

    private fun messageMap(m: Message, conversationId: Long, me: Long): Map<String, Any?> {
        val id = m.lid()!!
        val authorId = m.creator_?.lid()
        val mine = authorId == me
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
            "canDeleteForEveryone" to mine
        )
    }

    private fun changed(conversationId: Long) {
        events.emit("messages:$conversationId")
        events.emit("conversations")
    }
}
