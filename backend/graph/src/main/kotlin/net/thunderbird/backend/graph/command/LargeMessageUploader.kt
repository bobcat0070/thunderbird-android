package net.thunderbird.backend.graph.command

import com.fsck.k9.mail.Body
import com.fsck.k9.mail.BodyPart
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.filter.CountingOutputStream
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMultipart
import com.fsck.k9.mail.internet.MimeParameterDecoder
import com.fsck.k9.mail.internet.MimeUtility
import com.fsck.k9.mail.internet.RawDataBody
import com.fsck.k9.mail.internet.SizeAware
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.backend.graph.api.GraphMessage
import net.thunderbird.backend.graph.api.pathSegment
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.exception.MessagingException
import okio.ByteString.Companion.toByteString

/**
 * Largest attachment added to a draft in one request. Anything bigger goes through an upload session; this leaves the
 * base64 form of the request under Graph's 4 MB cap.
 */
internal const val MAX_DIRECT_ATTACHMENT_BYTES = 2 * 1024 * 1024

/**
 * Size of each piece sent to an upload session. Graph requires a multiple of 320 KiB.
 */
private const val UPLOAD_CHUNK_BYTES = 320 * 1024 * 10

private const val DEFAULT_ATTACHMENT_NAME = "attachment"

/**
 * Creates a message too large for Graph to take in one request.
 *
 * Graph accepts raw MIME only up to 4 MB, and has no way to upload more of it in pieces. Its upload sessions take
 * attachments, though, and a draft created from MIME keeps every header the app wrote - the ones threading a reply,
 * too. So the message is created without its attachments, largest first until what is left fits, and those are then
 * added to the draft: the small ones in a request each, the rest through an upload session in pieces.
 *
 * The attachments stay in the files the parser writes them to and are read from there piece by piece, so what is
 * held in memory is the text of the message and one piece at a time, however large the attachments: a message of
 * tens of megabytes held whole, several times over, is more than many phones give an app.
 *
 * If anything fails after the draft exists, the draft is deleted rather than left behind half built.
 */
internal class LargeMessageUploader(
    private val client: GraphApiClient,
    private val logger: Logger,
    private val maxInlineMimeBytes: Int,
) {
    /**
     * @param mimeFile the message as raw MIME.
     * @param folderServerId the folder to create the message in, or `null` for Drafts - where a message about to
     *   be sent is created.
     * @return the id Graph gave the complete message.
     */
    fun create(mimeFile: File, folderServerId: String?): String {
        val bodyFiles = mutableListOf<File>()
        try {
            val copy = mimeFile.inputStream().buffered().use { input ->
                MimeMessage.parseMimeMessage(input, false, logger)
            }
            copy.keepBodiesInTheirFiles(bodyFiles)

            return create(copy, folderServerId)
        } finally {
            bodyFiles.forEach { it.delete() }
        }
    }

    private fun create(copy: MimeMessage, folderServerId: String?): String {
        val detached = detachUntilFits(copy)
        val reducedMime = copy.toMimeBytes()
        if (reducedMime.size > maxInlineMimeBytes) {
            throw MessagingException("The message text is too large to send via Microsoft Graph", true, null)
        }

        val url = if (folderServerId == null) {
            client.url("me/messages")
        } else {
            client.url("me/mailFolders/${pathSegment(folderServerId)}/messages")
        }
        val messageId = client.json.decodeFromString<GraphMessage>(
            client.postMime(url, reducedMime.toByteString().base64()),
        ).id

        try {
            detached.forEach { attachment -> addAttachment(messageId, attachment) }
        } catch (e: MessagingException) {
            discardDraft(messageId)
            throw e
        }

        return messageId
    }

    /**
     * Sends a draft created by [create]. Graph files it in Sent Items, as for any other message it sends.
     */
    fun send(messageId: String) {
        try {
            client.postJson(client.url("me/messages/${pathSegment(messageId)}/send"), "")
        } catch (e: MessagingException) {
            discardDraft(messageId)
            throw e
        }
    }

    /**
     * Takes attachments out of [message], largest first, until what remains fits in one request.
     *
     * Sizes are measured by writing the message to a stream that only counts, and attachments are ordered by the size
     * of their encoded form, so nothing is read into memory to decide. The encoded size is close enough to put the
     * largest first, which is all the order is for.
     */
    private fun detachUntilFits(message: MimeMessage): List<DetachedAttachment> {
        val candidates = message.attachmentParts().sortedByDescending { part -> part.encodedSize() }

        val detached = mutableListOf<DetachedAttachment>()
        for (part in candidates) {
            if (message.mimeSize() <= maxInlineMimeBytes) break

            message.removePart(part)
            detached += DetachedAttachment(
                name = part.fileName() ?: DEFAULT_ATTACHMENT_NAME,
                contentType = part.mimeType ?: "application/octet-stream",
                contentId = part.contentId,
                isInline = part.disposition?.trim()?.startsWith("inline", ignoreCase = true) == true,
                part = part,
            )
        }

        return detached
    }

    /**
     * Adds [attachment] to the draft. An attachment that cannot be read from its file fails like one Graph refused,
     * so the draft is deleted either way.
     */
    private fun addAttachment(messageId: String, attachment: DetachedAttachment) {
        try {
            uploadAttachment(messageId, attachment)
        } catch (e: IOException) {
            throw MessagingException("An attachment could not be read", true, e)
        }
    }

    private fun uploadAttachment(messageId: String, attachment: DetachedAttachment) {
        val attachmentsPath = "me/messages/${pathSegment(messageId)}/attachments"
        val size = attachment.part.decodedSize(logger)

        if (size <= MAX_DIRECT_ATTACHMENT_BYTES) {
            val bytes = attachment.part.openDecoded(logger).use { it.readBytes() }
            val body = buildJsonObject {
                put("@odata.type", "#microsoft.graph.fileAttachment")
                put("name", attachment.name)
                put("contentType", attachment.contentType)
                put("isInline", attachment.isInline)
                attachment.contentId?.let { put("contentId", it) }
                put("contentBytes", bytes.toByteString().base64())
            }
            client.postJson(client.url(attachmentsPath), body.toString())
            return
        }

        val sessionRequest = buildJsonObject {
            put(
                "AttachmentItem",
                buildJsonObject {
                    put("attachmentType", "file")
                    put("name", attachment.name)
                    put("size", size)
                    put("contentType", attachment.contentType)
                    put("isInline", attachment.isInline)
                    attachment.contentId?.let { put("contentId", it) }
                },
            )
        }
        val session = client.json.parseToJsonElement(
            client.postJson(client.url("$attachmentsPath/createUploadSession"), sessionRequest.toString()),
        ).jsonObject
        val uploadUrl = client.uploadUrl(
            session["uploadUrl"]?.jsonPrimitive?.content
                ?: throw MessagingException("Microsoft Graph returned no upload URL", false, null),
        )

        attachment.part.openDecoded(logger).use { input ->
            val buffer = ByteArray(UPLOAD_CHUNK_BYTES)
            var offset = 0L
            while (offset < size) {
                val length = input.readFully(buffer, minOf(UPLOAD_CHUNK_BYTES.toLong(), size - offset).toInt())
                if (length == 0) throw IOException("The attachment ended before its size")

                val end = offset + length
                val chunk = if (length == buffer.size) buffer else buffer.copyOf(length)
                client.putUploadChunk(uploadUrl, chunk, "bytes $offset-${end - 1}/$size")
                offset = end
            }
        }
    }

    @Suppress("SwallowedException")
    private fun discardDraft(messageId: String) {
        try {
            client.delete(client.url("me/messages/${pathSegment(messageId)}"))
        } catch (e: MessagingException) {
            // Best effort: what the caller needs to hear about is the failure that got here, not this one.
        }
    }

    private class DetachedAttachment(
        val name: String,
        val contentType: String,
        val contentId: String?,
        val isInline: Boolean,
        val part: Part,
    )
}

/**
 * The parts of a message that are files rather than its text: every leaf with a file name.
 */
private fun Part.attachmentParts(): List<BodyPart> {
    val multipart = body as? Multipart ?: return emptyList()

    return multipart.bodyParts.flatMap { part ->
        when {
            part.body is Multipart -> part.attachmentParts()
            part.fileName() != null -> listOf(part)
            else -> emptyList()
        }
    }
}

private fun Part.fileName(): String? {
    val fromDisposition = disposition?.let { MimeParameterDecoder.decode(it).parameters["filename"] }
    val fromContentType = contentType?.let { MimeParameterDecoder.decode(it).parameters["name"] }

    return (fromDisposition ?: fromContentType)?.takeIf { it.isNotBlank() }
}

/**
 * Has each body the parser wrote to a temporary file read from that file every time, rather than once.
 *
 * The parser's file deletes itself as soon as it has been read, while what is left of the message is measured after
 * each attachment taken from it, and written out at the end. The files are added to [files] for the caller to delete
 * once the message is sent.
 */
private fun Part.keepBodiesInTheirFiles(files: MutableList<File>) {
    when (val content = body) {
        is Multipart -> content.bodyParts.forEach { it.keepBodiesInTheirFiles(files) }

        is Message -> content.keepBodiesInTheirFiles(files)

        is BinaryTempFileBody -> {
            files += content.file
            body = RereadableFileBody(content.file, content.encoding)
        }
    }
}

/**
 * A body read from its file as often as it is asked for, and left in place: [keepBodiesInTheirFiles].
 */
private class RereadableFileBody(private val file: File, private val encoding: String?) : RawDataBody, SizeAware {
    override fun getEncoding(): String? = encoding

    override fun getInputStream(): InputStream {
        return try {
            file.inputStream()
        } catch (e: IOException) {
            throw MessagingException("Unable to open body", e)
        }
    }

    override fun setEncoding(encoding: String?) {
        throw UnsupportedOperationException("The body is sent as it was written")
    }

    override fun writeTo(out: OutputStream) {
        file.inputStream().use { it.copyTo(out) }
    }

    override fun getSize(): Long = file.length()
}

private fun Part.encodedSize(): Long = (body as? SizeAware)?.size ?: 0L

/**
 * The file a part holds, decoded as it is read. An attached message was parsed too, and is written out again as the
 * file it came as.
 */
private fun Part.openDecoded(logger: Logger): InputStream {
    return when (val content = body) {
        is Message -> ByteArrayInputStream(content.toMimeBytes())
        else -> MimeUtility.decodeBody(content, logger)
    }
}

/**
 * How large the file a part holds is, found by decoding it without keeping what is decoded.
 */
private fun Part.decodedSize(logger: Logger): Long {
    return openDecoded(logger).use { input ->
        val counter = CountingOutputStream()
        input.copyTo(counter)
        counter.count
    }
}

/**
 * Reads into [buffer] until [length] bytes are there or the stream ends; a decoding stream hands out fewer than asked
 * for at a time.
 *
 * @return how many bytes were read.
 */
private fun InputStream.readFully(buffer: ByteArray, length: Int): Int {
    var total = 0
    while (total < length) {
        val read = read(buffer, total, length - total)
        if (read < 0) break
        total += read
    }

    return total
}

/**
 * Replaces the multipart holding [target] with one holding everything else. A multipart offers no way to remove a
 * part, and rebuilding it keeps its type and boundary, so the headers above it still describe it.
 *
 * Found by walking down from here, because a parsed multipart does not know which part holds it.
 */
private fun Part.removePart(target: BodyPart) {
    val multipart = body as? MimeMultipart ?: return

    if (multipart.bodyParts.any { it === target }) {
        val rebuilt = MimeMultipart(multipart.mimeType, multipart.boundary).apply {
            preamble = multipart.preamble
            epilogue = multipart.epilogue
        }
        multipart.bodyParts.filter { it !== target }.forEach(rebuilt::addBodyPart)
        body = rebuilt as Body
    } else {
        multipart.bodyParts.forEach { it.removePart(target) }
    }
}

/**
 * How large the message is as MIME, measured without holding it.
 */
private fun Message.mimeSize(): Long = CountingOutputStream().also { writeTo(it) }.count

private fun Message.toMimeBytes(): ByteArray = ByteArrayOutputStream().also { writeTo(it) }.toByteArray()
