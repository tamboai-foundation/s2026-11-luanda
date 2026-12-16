package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.Media
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.tmodeler.ms.ext.iget
import java.io.File
import java.util.UUID

/** Local durable attachment storage and Media records for message attachments. */
object MessageMediaRepo {
    private val index = IdIndex { id -> Media.tms.iget(id) }
    private var directory: File? = null
    // Voice recordings use the distinct `voice` UI type while being audio media.
    private val types = setOf("image", "video", "audio", "voice", "document", "file")

    fun configure(filesDir: File) { directory = File(filesDir, "message-media").apply { mkdirs() } }

    fun prepare(
        conversationId: Long, userId: Long, sourcePath: String, type: String, label: String,
        mimeType: String?, sizeBytes: Long?, durationMs: Long?, waveform: List<*>?
    ): Map<String, Any?> {
        MessagingRepo.getConversation(conversationId)
        if (type !in types) throw NgomaException("VALIDATION_FAILED", "unsupported attachment type")
        val source = File(sourcePath)
        if (!source.isFile || !source.canRead()) throw NgomaException("VALIDATION_FAILED", "attachment is unavailable")
        val targetDir = directory ?: throw NgomaException("SERVER_ERROR", "attachment storage is not configured")
        val extension = source.extension.takeIf { it.isNotBlank() }?.let { ".${it.lowercase()}" }.orEmpty()
        val target = File(targetDir, UUID.randomUUID().toString() + extension)
        try { source.copyTo(target) } catch (e: Exception) { throw NgomaException("SERVER_ERROR", "cannot copy attachment: ${e.message}") }
        val media = Media().apply {
            mediaId_ = UUID.randomUUID().toString()
            mediaType_ = type
            mediaUrl_ = target.absolutePath
            fileName_ = label.ifBlank { source.name }
            fileSize_ = target.length().toString()
            mimeType_ = mimeType.orEmpty()
            durationMs_ = durationMs?.toString().orEmpty()
            waveform_ = (waveform ?: emptyList<Any>()).mapNotNull { (it as? Number)?.toDouble() }.joinToString(",")
            createdAt_ = System.currentTimeMillis().toString()
        }
        try { media.create(); index.add(media.lid()!!) } catch (e: Exception) { target.delete(); throw e }
        val id = media.lid()!!
        return attachmentMap(media, id, mimeType, sizeBytes, durationMs, waveform)
    }

    fun validateDrafts(conversationId: Long, ids: List<Long>, userId: Long) {
        ids.forEach { id ->
            val media = index.all().firstOrNull { it.lid() == id } ?: throw NgomaException("NOT_FOUND", "attachment $id")
            if (media.message.get() != null) throw NgomaException("FORBIDDEN", "attachment already sent")
        }
    }

    fun attachDrafts(conversationId: Long, ids: List<Long>, message: Message) {
        ids.forEach { id ->
            val media = index.all().firstOrNull { it.lid() == id } ?: throw NgomaException("NOT_FOUND", "attachment $id")
            media.message_ = message
            media.update()
        }
    }

    fun discard(conversationId: Long, id: Long, userId: Long) {
        val media = index.all().firstOrNull { it.lid() == id } ?: return
        if (media.message.get() != null) throw NgomaException("FORBIDDEN", "sent attachment cannot be discarded")
        delete(media)
    }

    fun forMessage(messageId: Long): List<Map<String, Any?>> = index.all()
        .filter { it.message.get()?.lid() == messageId }
        .map { attachmentMap(it, it.lid()!!, it.mimeType_, it.fileSize_.toLongOrNull(), it.durationMs_.toLongOrNull(), it.waveform_.split(',').mapNotNull(String::toDoubleOrNull)) }

    fun deleteForMessage(messageId: Long) {
        index.all().filter { it.message.get()?.lid() == messageId }.forEach(::delete)
    }

    private fun delete(media: Media) {
        val id = media.lid()!!
        val file = File(media.mediaUrl_)
        val root = directory?.canonicalFile
        if (root != null && file.canonicalFile.toPath().startsWith(root.toPath())) file.delete()
        media.idelete(); index.remove(id)
    }

    private fun attachmentMap(media: Media, id: Long, mime: String?, size: Long?, duration: Long?, waveform: List<*>?) = mapOf(
        "id" to id, "type" to media.mediaType_, "label" to media.fileName_,
        "media" to mapOf("type" to media.mediaType_, "path" to media.mediaUrl_, "label" to media.fileName_),
        "mimeType" to (mime ?: media.mimeType_), "sizeBytes" to (size ?: media.fileSize_.toLongOrNull()),
        "durationMs" to (duration ?: media.durationMs_.toLongOrNull()), "waveform" to (waveform ?: media.waveform_.split(',').mapNotNull(String::toDoubleOrNull)),
        "uploadState" to "ready"
    )
}
