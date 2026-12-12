package net.thunderbird.backend.graph

import app.k9mail.backend.testing.InMemoryBackendStorage
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import kotlin.test.AfterTest
import kotlin.test.Test
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.backend.graph.command.EXTRA_DELETED_ITEMS_FOLDER_ID
import net.thunderbird.backend.graph.command.EXTRA_JUNK_FOLDER_ID
import net.thunderbird.backend.graph.command.FOLDER_EXTRA_ID_FORMAT
import net.thunderbird.backend.graph.command.ID_FORMAT_IMMUTABLE
import net.thunderbird.components.core.logging.testing.TestLogger
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

private const val SOURCE_FOLDER_ID = "inbox-id"
private const val TARGET_FOLDER_ID = "archive-id"
private const val JUNK_FOLDER_ID = "junk-id"
private const val DELETED_ITEMS_FOLDER_ID = "deleted-id"

class GraphBackendTest {
    private val server = MockWebServer()
    private val backendStorage = InMemoryBackendStorage(TestLogger()).apply {
        createFolderUpdater().use {
            it.createFolders(
                listOf(
                    FolderInfo(SOURCE_FOLDER_ID, "Inbox", FolderType.INBOX),
                    FolderInfo(TARGET_FOLDER_ID, "Archive", FolderType.ARCHIVE),
                    FolderInfo(JUNK_FOLDER_ID, "Junk Email", FolderType.SPAM),
                    FolderInfo(DELETED_ITEMS_FOLDER_ID, "Deleted Items", FolderType.TRASH),
                ),
            )
        }
        setExtraString(EXTRA_JUNK_FOLDER_ID, JUNK_FOLDER_ID)
        setExtraString(EXTRA_DELETED_ITEMS_FOLDER_ID, DELETED_ITEMS_FOLDER_ID)
    }
    private val testSubject = GraphBackend(
        backendStorage = backendStorage,
        client = client(),
        logger = TestLogger(),
        pushSupport = null,
    )

    @AfterTest
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `moving out of a folder with old ids should have the destination's ids converted again`() {
        // Graph answers with the kind of id it was asked with, so the message may arrive in the destination under
        // an id of the old kind - where the next sync would report it under its immutable id and store it twice.
        backendStorage.getFolder(TARGET_FOLDER_ID).setFolderExtraString(FOLDER_EXTRA_ID_FORMAT, ID_FORMAT_IMMUTABLE)
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"old-2"}}"""))

        testSubject.moveMessages(SOURCE_FOLDER_ID, TARGET_FOLDER_ID, listOf("old-1"))

        assertThat(backendStorage.getFolder(TARGET_FOLDER_ID).getFolderExtraString(FOLDER_EXTRA_ID_FORMAT)).isNull()
    }

    @Test
    fun `copying out of a folder with old ids should have the destination's ids converted again`() {
        backendStorage.getFolder(TARGET_FOLDER_ID).setFolderExtraString(FOLDER_EXTRA_ID_FORMAT, ID_FORMAT_IMMUTABLE)
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"old-2"}}"""))

        testSubject.copyMessages(SOURCE_FOLDER_ID, TARGET_FOLDER_ID, listOf("old-1"))

        assertThat(backendStorage.getFolder(TARGET_FOLDER_ID).getFolderExtraString(FOLDER_EXTRA_ID_FORMAT)).isNull()
    }

    @Test
    fun `moving out of a converted folder should leave the destination as it is`() {
        backendStorage.getFolder(SOURCE_FOLDER_ID).setFolderExtraString(FOLDER_EXTRA_ID_FORMAT, ID_FORMAT_IMMUTABLE)
        backendStorage.getFolder(TARGET_FOLDER_ID).setFolderExtraString(FOLDER_EXTRA_ID_FORMAT, ID_FORMAT_IMMUTABLE)
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"immutable-1"}}"""))

        testSubject.moveMessages(SOURCE_FOLDER_ID, TARGET_FOLDER_ID, listOf("immutable-1"))

        assertThat(backendStorage.getFolder(TARGET_FOLDER_ID).getFolderExtraString(FOLDER_EXTRA_ID_FORMAT))
            .isEqualTo(ID_FORMAT_IMMUTABLE)
    }

    @Test
    fun `moving into Junk Email should report the messages as junk before moving them`() {
        server.enqueue(batchResponse("""{"id":"0","status":200,"body":{"id":"message-1"}}"""))
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        val result = testSubject.moveMessages(SOURCE_FOLDER_ID, JUNK_FOLDER_ID, listOf("message-1"))

        val report = server.takeRequest().body.readUtf8()
        assertThat(report).contains("/me/messages/message-1/reportMessage")
        assertThat(report).contains(""""ReportAction":"junk"""")
        assertThat(report).contains(""""IsMessageMoveRequested":false""")
        assertThat(server.takeRequest().body.readUtf8()).contains("/me/messages/message-1/move")
        assertThat(result).isEqualTo(mapOf("message-1" to "message-1"))
    }

    @Test
    fun `moving out of Junk Email should report the messages as not junk`() {
        server.enqueue(batchResponse("""{"id":"0","status":200,"body":{"id":"message-1"}}"""))
        // Marked as read, then moved.
        server.enqueue(batchResponse("""{"id":"0","status":200,"body":{"id":"message-1"}}"""))
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        testSubject.moveMessagesAndMarkAsRead(JUNK_FOLDER_ID, SOURCE_FOLDER_ID, listOf("message-1"))

        assertThat(server.takeRequest().body.readUtf8()).contains(""""ReportAction":"notJunk"""")
    }

    @Test
    fun `deleting out of Junk Email should report nothing`() {
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        testSubject.moveMessages(JUNK_FOLDER_ID, DELETED_ITEMS_FOLDER_ID, listOf("message-1"))

        assertThat(server.takeRequest().body.readUtf8()).doesNotContain("reportMessage")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `moving between other folders should report nothing`() {
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        testSubject.moveMessages(SOURCE_FOLDER_ID, TARGET_FOLDER_ID, listOf("message-1"))

        assertThat(server.takeRequest().body.readUtf8()).doesNotContain("reportMessage")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `copying into Junk Email should report nothing`() {
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-2"}}"""))

        testSubject.copyMessages(SOURCE_FOLDER_ID, JUNK_FOLDER_ID, listOf("message-1"))

        assertThat(server.takeRequest().body.readUtf8()).doesNotContain("reportMessage")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `a report Graph refuses should not stop the move`() {
        server.enqueue(batchResponse("""{"id":"0","status":400,"body":{"error":{"code":"BadRequest"}}}"""))
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        val result = testSubject.moveMessages(SOURCE_FOLDER_ID, JUNK_FOLDER_ID, listOf("message-1"))

        assertThat(result).isEqualTo(mapOf("message-1" to "message-1"))
    }

    @Test
    fun `a report that cannot be sent should not stop the move`() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        val result = testSubject.moveMessages(SOURCE_FOLDER_ID, JUNK_FOLDER_ID, listOf("message-1"))

        assertThat(result).isEqualTo(mapOf("message-1" to "message-1"))
    }

    @Test
    fun `nothing should be reported before the folder list has named Junk Email`() {
        val storage = InMemoryBackendStorage(TestLogger()).apply {
            createFolderUpdater().use {
                it.createFolders(
                    listOf(
                        FolderInfo(SOURCE_FOLDER_ID, "Inbox", FolderType.INBOX),
                        FolderInfo(JUNK_FOLDER_ID, "Junk Email", FolderType.SPAM),
                    ),
                )
            }
        }
        val backend = GraphBackend(storage, client(), TestLogger(), pushSupport = null)
        server.enqueue(batchResponse("""{"id":"0","status":201,"body":{"id":"message-1"}}"""))

        backend.moveMessages(SOURCE_FOLDER_ID, JUNK_FOLDER_ID, listOf("message-1"))

        assertThat(server.takeRequest().body.readUtf8()).doesNotContain("reportMessage")
    }

    private fun client() = GraphApiClient(
        okHttpClient = OkHttpClient(),
        tokenProvider = FakeOAuth2TokenProvider(),
        baseUrl = server.url("/v1.0/").toString(),
        sleeper = { },
    )

    private fun batchResponse(vararg responses: String): MockResponse {
        return MockResponse().setBody("""{"responses":[${responses.joinToString(",")}]}""")
    }
}
