package net.thunderbird.feature.widget.message.list

import android.net.Uri
import app.k9mail.legacy.mailstore.MessageListChangedListener
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.helper.MessageHelper
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import kotlin.test.Test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.SortType
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.android.common.contact.Contact
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.common.mail.EmailAddress
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.storage.profile.AvatarDto
import net.thunderbird.feature.account.storage.profile.AvatarTypeDto
import net.thunderbird.feature.account.storage.profile.ProfileDto
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.search.legacy.SearchAccount

/**
 * The inbox is a folder of the database, as every folder a search names must be.
 */
private fun inboxFolderIdOf(accountId: AccountId) = LegacyFolderIdFactory.of(accountId.value, 1L)

class MessageListLoaderTest {
    private val messageListRepository = FakeMessageListRepository()

    @Test
    fun `a failed read should not look like an empty inbox`() {
        // Arrange
        messageListRepository.failure = IllegalStateException("Couldn't read row 933, col 3 from CursorWindow")
        val testSubject = createTestSubject()

        // Act
        val result = testSubject.getMessageList(createConfig())

        // Assert
        assertThat(result).isNull()
    }

    @Test
    fun `an empty inbox should give an empty list`() {
        // Arrange
        val testSubject = createTestSubject()

        // Act
        val result = testSubject.getMessageList(createConfig())

        // Assert
        assertThat(result).isEqualTo(emptyList())
    }

    private fun createTestSubject(): MessageListLoader {
        val messageListPreferencesManager = FakeMessageListPreferencesManager()

        return MessageListLoader(
            accountManager = FakeLegacyAccountManager(listOf(createAccount(AccountIdFactory.create()))),
            messageListRepository = messageListRepository,
            messageHelper = MessageHelper(
                resourceProvider = FakeCoreResourceProvider(),
                contactRepository = FakeContactRepository(),
                messageListPreferencesManager = messageListPreferencesManager,
            ),
            messageListPreferencesManager = messageListPreferencesManager,
            outboxFolderManager = FakeOutboxFolderManager(),
            logger = TestLogger(),
        )
    }

    private fun createConfig() = MessageListConfig(
        search = SearchAccount.createUnifiedInboxSearch(title = "Unified Inbox", detail = "").relatedSearch,
        showingThreadedList = true,
        sortType = SortType.SORT_DATE,
        sortAscending = false,
        sortDateAscending = false,
    )
}

private fun createAccount(id: AccountId) = LegacyAccount(
    id = id,
    name = "Account",
    email = "user@domain.example",
    profile = ProfileDto(
        id = id,
        name = "Account",
        color = 0,
        avatar = AvatarDto(
            accountId = id,
            avatarType = AvatarTypeDto.MONOGRAM,
            avatarMonogram = "AC",
            avatarImageUri = null,
            avatarIconName = null,
        ),
    ),
    incomingServerSettings = createServerSettings(type = "imap"),
    outgoingServerSettings = createServerSettings(type = "smtp"),
    inboxFolderId = inboxFolderIdOf(id),
    identities = listOf(Identity(email = "user@domain.example")),
)

private fun createServerSettings(type: String) = ServerSettings(
    type = type,
    host = "mail.domain.example",
    port = 993,
    connectionSecurity = ConnectionSecurity.SSL_TLS_REQUIRED,
    authenticationType = AuthType.PLAIN,
    username = "user",
    password = null,
    clientCertificateAlias = null,
)

/**
 * An empty mailbox, or one that cannot be read when [failure] is set.
 */
private class FakeMessageListRepository : MessageListRepository {
    var failure: RuntimeException? = null

    override fun addListener(listener: MessageListChangedListener) = error("not used")

    override fun addListener(accountId: AccountId, listener: MessageListChangedListener) = error("not used")

    override fun removeListener(listener: MessageListChangedListener) = error("not used")

    override fun notifyMessageListChanged(accountId: AccountId) = error("not used")

    override fun <T> getMessages(
        accountId: AccountId,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
        limit: Int?,
    ): List<T> = error("not used")

    override fun <T> getThreadedMessages(
        accountId: AccountId,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
        limit: Int?,
    ): List<T> {
        failure?.let { throw it }

        return emptyList()
    }

    override fun <T> getThread(
        accountId: AccountId,
        threadId: Long,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
    ): List<T> = error("not used")
}

private class FakeMessageListPreferencesManager : MessageListPreferencesManager {
    override fun save(config: DisplayMessageListSettings) = error("not used")

    override fun getConfig() = DisplayMessageListSettings()

    override fun getConfigFlow(): Flow<DisplayMessageListSettings> = flowOf(getConfig())
}

private class FakeOutboxFolderManager : OutboxFolderManager {
    override suspend fun getOutboxFolderId(accountId: AccountId): FolderId = error("not used")

    override fun peekOutboxFolderId(accountId: AccountId): FolderId? = error("not used")

    override suspend fun createOutboxFolder(accountId: AccountId): Outcome<FolderId, Exception> = error("not used")

    override suspend fun hasPendingMessages(accountId: AccountId): Boolean = error("not used")
}

private class FakeContactRepository : ContactRepository {
    override fun getContactFor(emailAddress: EmailAddress): Contact? = null

    override fun hasContactFor(emailAddress: EmailAddress): Boolean = false

    override fun hasAnyContactFor(emailAddresses: List<EmailAddress>): Boolean = false

    override fun getPhotoUri(emailAddress: String): Uri? = null
}
