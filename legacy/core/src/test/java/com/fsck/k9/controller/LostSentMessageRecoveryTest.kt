package com.fsck.k9.controller

import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.mailstore.MoreMessages
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.FakeLegacyAccount
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMessageHelper
import com.fsck.k9.mail.internet.TextBody
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.mailstore.SaveMessageDataCreator
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Before
import org.junit.Test
import org.koin.core.component.inject
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

private const val MISSING_FOLDER_ID = -1L

class LostSentMessageRecoveryTest : K9RobolectricTest() {
    private val localStoreProvider: LocalStoreProvider by inject()
    private val messageStoreManager: MessageStoreManager by inject()
    private val saveMessageDataCreator: SaveMessageDataCreator by inject()

    private val accountId = AccountIdFactory.create()
    private val failingAccountId = AccountIdFactory.create()
    private val uploads = mutableListOf<Upload>()

    @Before
    fun setUp() {
        // The message stores only open the database of an account that exists.
        val storedAccounts = listOf(accountId, failingAccountId).map { createAccount(it, draftsFolderId = null) }
        loadKoinModules(module { single<LegacyAccountManager> { FakeLegacyAccountManager(storedAccounts) } })
    }

    @Test
    fun `a lost message should be moved to Drafts and uploaded`() {
        val draftsFolderId = createFolder(accountId, FolderType.DRAFTS)
        saveMessage(accountId, MISSING_FOLDER_ID, subject = "Lost")

        createTestSubject(createAccount(accountId, draftsFolderId)).moveLostMessagesToDrafts()

        assertThat(subjectsIn(accountId, draftsFolderId)).containsExactly("Lost")
        assertThat(subjectsIn(accountId, MISSING_FOLDER_ID)).isEmpty()
        assertThat(uploads).containsExactly(
            Upload(accountId, draftsFolderId, serverIdsIn(accountId, draftsFolderId)),
        )
    }

    @Test
    fun `messages in other folders should stay where they are`() {
        val draftsFolderId = createFolder(accountId, FolderType.DRAFTS)
        val outboxFolderId = createFolder(accountId, FolderType.OUTBOX)
        saveMessage(accountId, outboxFolderId, subject = "Waiting to be sent")

        createTestSubject(createAccount(accountId, draftsFolderId)).moveLostMessagesToDrafts()

        assertThat(subjectsIn(accountId, outboxFolderId)).containsExactly("Waiting to be sent")
        assertThat(subjectsIn(accountId, draftsFolderId)).isEmpty()
        assertThat(uploads).isEmpty()
    }

    @Test
    fun `a lost message should only be moved once`() {
        val draftsFolderId = createFolder(accountId, FolderType.DRAFTS)
        saveMessage(accountId, MISSING_FOLDER_ID, subject = "Lost")
        val testSubject = createTestSubject(createAccount(accountId, draftsFolderId))

        testSubject.moveLostMessagesToDrafts()
        testSubject.moveLostMessagesToDrafts()

        assertThat(subjectsIn(accountId, draftsFolderId)).containsExactly("Lost")
        assertThat(uploads.size).isEqualTo(1)
    }

    @Test
    fun `a lost message should stay where it is without a Drafts folder`() {
        saveMessage(accountId, MISSING_FOLDER_ID, subject = "Lost")

        createTestSubject(createAccount(accountId, draftsFolderId = null)).moveLostMessagesToDrafts()

        assertThat(subjectsIn(accountId, MISSING_FOLDER_ID)).containsExactly("Lost")
        assertThat(uploads).isEmpty()
    }

    @Test
    fun `an account that fails should not keep the next one from being recovered`() {
        val failingDraftsFolderId = createFolder(failingAccountId, FolderType.DRAFTS)
        val draftsFolderId = createFolder(accountId, FolderType.DRAFTS)
        saveMessage(failingAccountId, MISSING_FOLDER_ID, subject = "Lost first")
        saveMessage(accountId, MISSING_FOLDER_ID, subject = "Lost second")
        val testSubject = createTestSubject(
            createAccount(failingAccountId, failingDraftsFolderId),
            createAccount(accountId, draftsFolderId),
            failingUploadFor = failingAccountId,
        )

        testSubject.moveLostMessagesToDrafts()

        assertThat(subjectsIn(accountId, draftsFolderId)).containsExactly("Lost second")
    }

    private fun createTestSubject(
        vararg accounts: LegacyAccount,
        failingUploadFor: AccountId? = null,
    ) = LostSentMessageRecovery(
        accountManager = FakeLegacyAccountManager(accounts.toList()),
        messageStoreManager = messageStoreManager,
        localMessageUploader = { accountId, folderId, messageServerIds ->
            check(accountId != failingUploadFor) { "Upload failed" }
            uploads.add(Upload(accountId, folderId, messageServerIds))
        },
        logger = TestLogger(),
    )

    private fun createAccount(id: AccountId, draftsFolderId: Long?): LegacyAccount =
        FakeLegacyAccount.create(id = id).copy(draftsFolderId = draftsFolderId)

    private fun createFolder(accountId: AccountId, type: FolderType): Long =
        localStoreProvider.getInstance(accountId).createLocalFolder(type.name, type, 100, MoreMessages.UNKNOWN)

    private fun saveMessage(accountId: AccountId, folderId: Long, subject: String) {
        val message = MimeMessage().apply {
            this.subject = subject
            setFrom(Address("alice@domain.example"))
            setHeader("To", "bob@domain.example")
            MimeMessageHelper.setBody(this, TextBody("Hello Bob!"))
        }
        val messageData = saveMessageDataCreator.createSaveMessageData(message, MessageDownloadState.FULL, subject)
        messageStoreManager.getMessageStore(accountId).saveLocalMessage(folderId, messageData)
    }

    private fun subjectsIn(accountId: AccountId, folderId: Long): List<String> =
        messagesIn(accountId, folderId).map { (subject, _) -> subject }

    private fun serverIdsIn(accountId: AccountId, folderId: Long): List<String> =
        messagesIn(accountId, folderId).map { (_, serverId) -> serverId }

    private fun messagesIn(accountId: AccountId, folderId: Long): List<Pair<String, String>> =
        messageStoreManager.getMessageStore(accountId).getMessages(
            selection = "messages.folder_id = ?",
            selectionArgs = arrayOf(folderId.toString()),
            sortOrder = "messages.id",
            messageMapper = { message -> message.subject.orEmpty() to message.messageServerId },
        )

    private data class Upload(val accountId: AccountId, val folderId: Long, val messageServerIds: List<String>)
}
