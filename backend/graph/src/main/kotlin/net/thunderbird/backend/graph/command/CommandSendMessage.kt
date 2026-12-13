package net.thunderbird.backend.graph.command

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.io.File
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.backend.graph.api.GraphMessage
import net.thunderbird.backend.graph.api.pathSegment
import net.thunderbird.components.core.logging.Logger
import okio.ByteString.Companion.toByteString

/**
 * Largest MIME message Graph takes in a single request.
 *
 * Graph caps a request at 4 MB, and raw MIME travels base64 encoded, which is a third larger - so 3 MB of message is
 * what fits. Anything bigger goes through [LargeMessageUploader].
 */
internal const val MAX_INLINE_MIME_BYTES = 3 * 1024 * 1024

/**
 * Sends messages and stores them in a folder.
 *
 * Both operations submit the message as raw RFC 5322 content, so the MIME the app composed is delivered unchanged
 * instead of being reconstructed from the Graph JSON message model.
 */
internal class CommandSendMessage(
    private val client: GraphApiClient,
    logger: Logger,
    maxInlineMimeBytes: Int = MAX_INLINE_MIME_BYTES,
) {
    private val maxInlineMimeBytes = maxInlineMimeBytes
    private val largeMessageUploader = LargeMessageUploader(client, logger, maxInlineMimeBytes)

    /**
     * Sends a message. Graph files a copy in Sent Items on the server.
     */
    fun sendMessage(message: Message) {
        withMimeFile(message) { mimeFile ->
            if (mimeFile.length() <= maxInlineMimeBytes) {
                client.postMime(client.url("me/sendMail"), mimeFile.readBytes().toByteString().base64())
            } else {
                largeMessageUploader.send(largeMessageUploader.create(mimeFile, folderServerId = null))
            }
        }
    }

    /**
     * Creates a message in a folder from its MIME content, e.g. when saving a draft.
     *
     * @return the server id Graph assigned to the created message.
     */
    fun uploadMessage(folderServerId: String, message: Message): String? = withMimeFile(message) { mimeFile ->
        if (mimeFile.length() > maxInlineMimeBytes) {
            return@withMimeFile largeMessageUploader.create(mimeFile, folderServerId)
        }

        val url = client.url("me/mailFolders/${pathSegment(folderServerId)}/messages")
        val response = client.postMime(url, mimeFile.readBytes().toByteString().base64())

        client.json.decodeFromString<GraphMessage>(response).id
    }

    /**
     * Writes [message] out once, to a file rather than to memory: only a message small enough to go in one request
     * is then read into memory, and a larger one is taken apart from the file. The message is written only once
     * because the bodies of some messages can be read only once.
     *
     * Encoding to base64 goes through okio rather than `java.util.Base64`, which is only available from API 26.
     */
    private fun <T> withMimeFile(message: Message, block: (File) -> T): T {
        val mimeFile = File.createTempFile("graph-send", ".eml", BinaryTempFileBody.getTempDirectory())
        try {
            mimeFile.outputStream().buffered().use { output -> message.writeTo(output) }
            return block(mimeFile)
        } finally {
            mimeFile.delete()
        }
    }
}
