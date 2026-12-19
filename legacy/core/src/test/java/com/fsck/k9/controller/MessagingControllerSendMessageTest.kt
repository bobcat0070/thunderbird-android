package com.fsck.k9.controller

import app.k9mail.legacy.mailstore.ListenableMessageStore
import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isFalse
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mailstore.LocalStore
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.mailstore.SaveMessageDataCreator
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.FolderIdFactory
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.mail.message.MessageId
import net.thunderbird.feature.mail.message.MessageIdFactory
import net.thunderbird.feature.notification.testing.fake.FakeNotificationManager
import net.thunderbird.legacy.core.StubLocalDeleteOperationDecider
import net.thunderbird.legacy.core.mailstore.folder.FakeLocalMessageUidPrefixProvider
import net.thunderbird.legacy.core.mailstore.folder.FakeOutboxFolderManager
import org.junit.After
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.robolectric.RuntimeEnvironment

class MessagingControllerSendMessageTest : K9RobolectricTest() {
    private val accountManager = FakeLegacyAccountManager()
    private val messageStoreManager = mock<MessageStoreManager> {
        on { getMessageStore(any()) } doThrow IllegalStateException("Storage is full")
    }

    private val localStore = mock<LocalStore>()
    private val localStoreProvider = mock<LocalStoreProvider> {
        on { getInstance(any()) } doReturn localStore
    }
    private val saveMessageDataCreator = mock<SaveMessageDataCreator> {
        on { createSaveMessageData(any(), any(), anyOrNull(), anyOrNull()) } doReturn mock()
    }

    private val testSubject = MessagingController(
        RuntimeEnvironment.getApplication(),
        mock(),
        mock(),
        localStoreProvider,
        BackendManager(backendFactories = emptyMap(), accountManager = accountManager),
        messageStoreManager,
        saveMessageDataCreator,
        StubLocalDeleteOperationDecider(),
        FakeLocalMessageUidPrefixProvider(),
        mock(),
        emptyList(),
        { FeatureFlagResult.Disabled },
        TestLogger(),
        TestLogger(),
        FakeNotificationManager(
            emitOnSend = { error("Unexpected notification") },
            emitOnDismissNotification = { error("Unexpected notification dismissal") },
            emitOnDismissId = { error("Unexpected notification dismissal") },
        ),
        ColdCacheOutboxFolderManager(FakeOutboxFolderManager(OUTBOX_FOLDER_ID)),
        UndoSendHold(delaySeconds = { 0 }),
        accountManager,
    )

    @After
    fun tearDown() {
        testSubject.stop()
    }

    @Test
    fun `a message that could not be put in the Outbox should be reported`() {
        // The caller deletes the draft otherwise, and nothing would be left of the message.
        val result = testSubject.sendMessage(AccountIdFactory.create(), MimeMessage(), null, null)

        assertThat(result).isFalse()
    }

    @Test
    fun `a message should be put in the Outbox while its folder is not cached yet`() {
        val messageStore = mock<ListenableMessageStore>()
        messageStoreManager.stub { on { getMessageStore(any()) } doReturn messageStore }

        testSubject.sendMessage(AccountIdFactory.create(), MimeMessage(), null, null)

        verify(messageStore).saveLocalMessage(eq(OUTBOX_FOLDER_ID), any(), anyOrNull())
    }

    @Test
    fun `listeners should be told about a message put in the Outbox`() {
        val messageStore = mock<ListenableMessageStore> {
            on { saveLocalMessage(any(), any(), anyOrNull()) } doReturn MESSAGE_ID
        }
        messageStoreManager.stub { on { getMessageStore(any()) } doReturn messageStore }
        localStore.stub { on { outboxStateRepository } doReturn mock() }
        val queued = mutableListOf<Pair<AccountId, MessageId>>()
        testSubject.addListener(
            object : SimpleMessagingListener() {
                override fun messageQueuedForSending(accountId: AccountId, messageId: MessageId, message: Message) {
                    queued += accountId to messageId
                }
            },
        )
        val accountId = AccountIdFactory.create()

        testSubject.sendMessage(accountId, MimeMessage(), null, null)

        assertThat(queued).containsExactly(accountId to MESSAGE_ID)
    }

    @Test
    fun `the Outbox should be sent while its folder is not cached yet`() {
        testSubject.sendPendingMessagesSynchronous(AccountIdFactory.create())

        verify(localStore).getFolder(OUTBOX_FOLDER_ID)
    }

    /**
     * Answers like the real one before it has looked the folder up: the call that does not wait has no answer.
     */
    private class ColdCacheOutboxFolderManager(
        private val delegate: OutboxFolderManager,
    ) : OutboxFolderManager by delegate {
        override fun peekOutboxFolderId(accountId: AccountId): FolderId? = null
    }

    private companion object {
        val OUTBOX_FOLDER_ID = FolderIdFactory.create()
        val MESSAGE_ID = MessageIdFactory.create()
    }
}
