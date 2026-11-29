package com.fsck.k9.controller

import app.k9mail.legacy.mailstore.MessageStoreManager
import assertk.assertThat
import assertk.assertions.isFalse
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.mail.internet.MimeMessage
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.notification.testing.fake.FakeNotificationManager
import net.thunderbird.legacy.core.StubLocalDeleteOperationDecider
import net.thunderbird.legacy.core.mailstore.folder.FakeLocalMessageUidPrefixProvider
import net.thunderbird.legacy.core.mailstore.folder.FakeOutboxFolderManager
import org.junit.After
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.robolectric.RuntimeEnvironment

class MessagingControllerSendMessageTest : K9RobolectricTest() {
    private val accountManager = FakeLegacyAccountManager()
    private val messageStoreManager = mock<MessageStoreManager> {
        on { getMessageStore(any()) } doThrow IllegalStateException("Storage is full")
    }

    private val testSubject = MessagingController(
        RuntimeEnvironment.getApplication(),
        mock(),
        mock(),
        mock(),
        BackendManager(backendFactories = emptyMap(), accountManager = accountManager),
        messageStoreManager,
        mock(),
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
        FakeOutboxFolderManager(outboxFolderId = 1),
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
}
