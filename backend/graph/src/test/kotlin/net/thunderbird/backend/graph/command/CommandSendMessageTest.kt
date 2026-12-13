package net.thunderbird.backend.graph.command

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMessageHelper
import com.fsck.k9.mail.internet.TextBody
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import net.thunderbird.backend.graph.FakeOAuth2TokenProvider
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.common.exception.MessagingException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

private const val CRLF = "\r\n"

class CommandSendMessageTest {
    private val server = MockWebServer()

    private val tempDirectory = createTempDirectory().toFile()

    @BeforeTest
    fun setUp() {
        // The app points this at its cache at startup; parsing a message with attachments writes them there.
        BinaryTempFileBody.setTempDirectory(tempDirectory)
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
        tempDirectory.deleteRecursively()
    }

    @Test
    fun `sending should post base64 MIME as text plain`() {
        server.enqueue(MockResponse().setResponseCode(202))

        CommandSendMessage(createClient(), TestLogger()).sendMessage(message("Hello there"))

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/v1.0/me/sendMail")
        // Graph expects raw MIME as base64 declared as text/plain, not as a JSON message object.
        assertThat(request.getHeader("Content-Type")).isNotNull().isEqualTo("text/plain; charset=utf-8")

        val decoded = request.body.readUtf8().decodeBase64()?.utf8()
        assertThat(decoded).isNotNull().transform { it.contains("Hello there") }.isEqualTo(true)
    }

    @Test
    fun `uploading should create the message in the given folder and return its id`() {
        server.enqueue(MockResponse().setBody("""{"id":"created-id"}"""))

        val result = CommandSendMessage(createClient(), TestLogger()).uploadMessage("drafts-id", message("Draft body"))

        assertThat(result).isEqualTo("created-id")
        assertThat(server.takeRequest().path).isEqualTo("/v1.0/me/mailFolders/drafts-id/messages")
    }

    @Test
    fun `a message beyond the inline limit should be rejected rather than truncated`() {
        // Attachments can be moved out of the way, but text this large has nowhere to go.
        val oversizedMessage = message("x".repeat(5 * 1024 * 1024))

        val exception = assertFailure {
            CommandSendMessage(createClient(), TestLogger()).sendMessage(oversizedMessage)
        }.isInstanceOf<MessagingException>()

        exception.transform { it.isPermanentFailure }.isEqualTo(true)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `a large attachment should go through an upload session and the draft then be sent`() {
        val attachment = ByteArray(MAX_DIRECT_ATTACHMENT_BYTES + 1000) { (it % 251).toByte() }
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setBody("""{"uploadUrl":"${server.url("/upload/session-1")}"}"""))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(202))

        smallLimitSender().sendMessage(messageWithAttachment(attachment))

        val create = server.takeRequest()
        assertThat(create.path).isEqualTo("/v1.0/me/messages")
        val createdMime = create.body.readUtf8().decodeBase64()?.utf8().orEmpty()
        // The draft keeps its text and headers but not the file, which follows separately.
        assertThat(createdMime.contains("Body text")).isEqualTo(true)
        assertThat(createdMime.contains("report.bin")).isEqualTo(false)

        val session = server.takeRequest()
        assertThat(session.path).isEqualTo("/v1.0/me/messages/draft-1/attachments/createUploadSession")
        assertThat(session.body.readUtf8().contains("report.bin")).isEqualTo(true)

        val upload = server.takeRequest()
        assertThat(upload.method).isEqualTo("PUT")
        assertThat(upload.getHeader("Content-Range")).isEqualTo("bytes 0-${attachment.size - 1}/${attachment.size}")
        // The upload URL authorizes itself; the account's token must not go along with it.
        assertThat(upload.getHeader("Authorization")).isNull()
        assertThat(upload.body.readByteArray().contentEquals(attachment)).isEqualTo(true)

        assertThat(server.takeRequest().path).isEqualTo("/v1.0/me/messages/draft-1/send")
    }

    @Test
    fun `a small attachment moved out of the way should be added in one request`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(202))

        smallLimitSender().sendMessage(messageWithAttachment(ByteArray(6000)))

        server.takeRequest()
        val attachmentRequest = server.takeRequest()
        assertThat(attachmentRequest.path).isEqualTo("/v1.0/me/messages/draft-1/attachments")
        assertThat(attachmentRequest.body.readUtf8().contains("\"contentBytes\"")).isEqualTo(true)
        assertThat(server.takeRequest().path).isEqualTo("/v1.0/me/messages/draft-1/send")
    }

    @Test
    fun `every attachment moved out of the way should be added and the text kept`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(202))
        val message = messageWithParts(
            attachmentPart("first.bin", ByteArray(6000)),
            attachmentPart("second.bin", ByteArray(5000)),
        )

        smallLimitSender().sendMessage(message)

        val createdMime = server.takeRequest(5, TimeUnit.SECONDS)?.body?.readUtf8()?.decodeBase64()?.utf8().orEmpty()
        assertThat(createdMime).contains("Body text")
        assertThat(server.takeRequest(5, TimeUnit.SECONDS)?.body?.readUtf8().orEmpty()).contains("first.bin")
        assertThat(server.takeRequest(5, TimeUnit.SECONDS)?.body?.readUtf8().orEmpty()).contains("second.bin")
        assertThat(server.takeRequest(5, TimeUnit.SECONDS)?.path).isEqualTo("/v1.0/me/messages/draft-1/send")
    }

    @Test
    fun `an attached message should be added as the file it is`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(202))
        val attachedMessage = listOf("Subject: Original", "", "x".repeat(6000)).joinToString(CRLF)
        val message = messageWithParts(
            listOf(
                "Content-Type: message/rfc822; name=\"original.eml\"",
                "Content-Disposition: attachment; filename=\"original.eml\"",
                "",
                attachedMessage,
            ),
        )

        smallLimitSender().sendMessage(message)

        server.takeRequest(5, TimeUnit.SECONDS)
        val request = server.takeRequest(5, TimeUnit.SECONDS)?.body?.readUtf8().orEmpty()
        assertThat(request).contains("original.eml")
        assertThat(request).contains(attachedMessage.encodeToByteArray().toByteString().base64())
    }

    @Test
    fun `sending a large message should leave no temporary files behind`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(202))

        smallLimitSender().sendMessage(messageWithAttachment(ByteArray(6000)))

        assertThat(tempDirectory.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `an attachment larger than one upload piece should be sent in pieces that add up to it`() {
        val pieceSize = 320 * 1024 * 10
        val attachment = ByteArray(pieceSize + 12_345) { (it % 241).toByte() }
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setBody("""{"uploadUrl":"${server.url("/upload/session-1")}"}"""))
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(202))

        smallLimitSender().sendMessage(messageWithAttachment(attachment))

        server.takeRequest()
        val session = server.takeRequest().body.readUtf8()
        assertThat(session).contains("\"size\":${attachment.size}")
        val first = server.takeRequest()
        assertThat(first.getHeader("Content-Range")).isEqualTo("bytes 0-${pieceSize - 1}/${attachment.size}")
        val second = server.takeRequest()
        assertThat(second.getHeader("Content-Range"))
            .isEqualTo("bytes $pieceSize-${attachment.size - 1}/${attachment.size}")
        val uploaded = first.body.readByteArray() + second.body.readByteArray()
        assertThat(uploaded.contentEquals(attachment)).isEqualTo(true)
        assertThat(server.takeRequest().path).isEqualTo("/v1.0/me/messages/draft-1/send")
    }

    @Test
    fun `sending through an upload session should leave no temporary files behind`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setBody("""{"uploadUrl":"${server.url("/upload/session-1")}"}"""))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(202))

        smallLimitSender().sendMessage(messageWithAttachment(ByteArray(MAX_DIRECT_ATTACHMENT_BYTES + 1000)))

        assertThat(tempDirectory.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `a failed large upload should leave no temporary files behind`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(400))
        server.enqueue(MockResponse().setResponseCode(204))

        assertFailure {
            smallLimitSender().uploadMessage("drafts", messageWithAttachment(ByteArray(6000)))
        }.isInstanceOf<MessagingException>()

        assertThat(tempDirectory.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `a quoted-printable attachment should be added decoded`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(202))
        val text = "caf=C3=A9-".repeat(800)
        val message = messageWithParts(
            listOf(
                "Content-Type: text/plain; charset=utf-8; name=\"notes.txt\"",
                "Content-Disposition: attachment; filename=\"notes.txt\"",
                "Content-Transfer-Encoding: quoted-printable",
                "",
                text.chunked(70).joinToString("=$CRLF"),
            ),
        )

        smallLimitSender().sendMessage(message)

        server.takeRequest(5, TimeUnit.SECONDS)
        val request = server.takeRequest(5, TimeUnit.SECONDS)?.body?.readUtf8().orEmpty()
        assertThat(request).contains("café-".repeat(800).encodeToByteArray().toByteString().base64())
    }

    @Test
    fun `a draft whose attachment could not be added should be deleted`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setResponseCode(400))
        server.enqueue(MockResponse().setResponseCode(204))

        assertFailure {
            smallLimitSender().sendMessage(messageWithAttachment(ByteArray(6000)))
        }.isInstanceOf<MessagingException>()

        server.takeRequest()
        server.takeRequest()
        val cleanup = server.takeRequest()
        assertThat(cleanup.method).isEqualTo("DELETE")
        assertThat(cleanup.path).isEqualTo("/v1.0/me/messages/draft-1")
    }

    @Test
    fun `an upload URL on a host that is not Microsoft's should be refused`() {
        server.enqueue(MockResponse().setBody("""{"id":"draft-1"}"""))
        server.enqueue(MockResponse().setBody("""{"uploadUrl":"https://uploads.example.net/session"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        val attachment = ByteArray(MAX_DIRECT_ATTACHMENT_BYTES + 1000)

        assertFailure {
            smallLimitSender().sendMessage(messageWithAttachment(attachment))
        }.isInstanceOf<MessagingException>()

        server.takeRequest()
        server.takeRequest()
        assertThat(server.takeRequest().method).isEqualTo("DELETE")
    }

    /**
     * A sender whose one-request limit is small, so a test does not need megabytes of message to go past it.
     */
    private fun smallLimitSender() = CommandSendMessage(createClient(), TestLogger(), maxInlineMimeBytes = 4000)

    private fun messageWithAttachment(attachment: ByteArray) =
        messageWithParts(attachmentPart("report.bin", attachment))

    private fun attachmentPart(name: String, content: ByteArray) = listOf(
        "Content-Type: application/octet-stream; name=\"$name\"",
        "Content-Disposition: attachment; filename=\"$name\"",
        "Content-Transfer-Encoding: base64",
        "",
        content.toByteString().base64().chunked(76).joinToString(CRLF),
    )

    private fun messageWithParts(vararg parts: List<String>): MimeMessage {
        val lines = listOf(
            "From: me@example.com",
            "To: you@example.com",
            "Subject: Report",
            "In-Reply-To: <original@example.com>",
            "MIME-Version: 1.0",
            "Content-Type: multipart/mixed; boundary=\"b1\"",
            "",
            "--b1",
            "Content-Type: text/plain; charset=utf-8",
            "",
            "Body text",
        ) + parts.flatMap { listOf("--b1") + it } + listOf("--b1--", "")
        val mime = lines.joinToString(CRLF)

        return MimeMessage.parseMimeMessage(mime.byteInputStream(), true, TestLogger())
    }

    private fun message(text: String): MimeMessage {
        return MimeMessage().apply {
            setSubject("Subject")
            MimeMessageHelper.setBody(this, TextBody(text))
        }
    }

    private fun createClient() = GraphApiClient(
        okHttpClient = OkHttpClient(),
        tokenProvider = FakeOAuth2TokenProvider(),
        baseUrl = server.url("/v1.0/").toString(),
        sleeper = { },
    )
}
