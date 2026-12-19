package com.fsck.k9.notification

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.k9mail.legacy.message.controller.MessageReference
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.Address
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.testing.MockHelper.mockBuilder
import net.thunderbird.core.android.testing.RobolectricTest
import net.thunderbird.core.preference.notification.NotificationPreference
import net.thunderbird.core.preference.notification.NotificationPreferenceManager
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.FolderIdFactory
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

class SingleMessageNotificationCreatorTest : RobolectricTest() {
    private val accountId = AccountIdFactory.create()
    private val notificationPreferenceManager = FakeNotificationPreferenceManager()
    private val resourceProvider = TestAvatarNotificationResourceProvider()
    private val notification = mock<Notification>()
    private val builder = mockBuilder<NotificationCompat.Builder> {
        on { build() } doReturn notification
    }

    private lateinit var testSubject: SingleMessageNotificationCreator

    @Before
    fun setUp() {
        testSubject = SingleMessageNotificationCreator(
            notificationHelper = createNotificationHelper(),
            actionCreator = createNotificationActionCreator(),
            resourceProvider = resourceProvider,
            lockScreenNotificationCreator = mock(),
            notificationPreferenceManager = notificationPreferenceManager,
            application = ApplicationProvider.getApplicationContext<Application>(),
            logger = TestLogger(),
        )
    }

    @Test
    fun `create notification looks up avatar when notification contact pictures are enabled`() {
        notificationPreferenceManager.setShowContactPictureInNotification(true)

        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(),
        )

        assertThat(resourceProvider.avatarCalls).isEqualTo(1)
    }

    @Test
    fun `create notification skips avatar lookup when notification contact pictures are disabled`() {
        notificationPreferenceManager.setShowContactPictureInNotification(false)

        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(),
        )

        assertThat(resourceProvider.avatarCalls).isEqualTo(0)
    }

    @Test
    fun `create notification passes on that the message passed DMARC`() {
        // Gates the sender domain's brand indicator. Dropped on the way here, every notification would look
        // unauthenticated and no verified sender would ever show their logo.
        notificationPreferenceManager.setShowContactPictureInNotification(true)

        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(isSenderAuthenticated = true),
        )

        assertThat(resourceProvider.lastSenderAuthenticated).isEqualTo(true)
    }

    @Test
    fun `create notification passes on that the message did not pass DMARC`() {
        // The direction that matters: a message that failed or was never checked must not be able to borrow
        // the logo of the domain it claims to come from.
        notificationPreferenceManager.setShowContactPictureInNotification(true)

        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(isSenderAuthenticated = false),
        )

        assertThat(resourceProvider.lastSenderAuthenticated).isEqualTo(false)
    }

    @Test
    fun `create notification offers the verification code before the other actions`() {
        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(
                verificationCode = "482913",
                actions = listOf(NotificationAction.Reply),
            ),
        )

        inOrder(builder) {
            verify(builder).addAction(eq(resourceProvider.iconCopy), eq("Copy 482913"), any())
            verify(builder).addAction(eq(resourceProvider.iconReply), eq("Reply"), any())
        }
    }

    @Test
    fun `create notification without a verification code offers no copy action`() {
        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(),
        )

        verify(builder, never()).addAction(eq(resourceProvider.iconCopy), any(), any())
    }

    @Test
    fun `create notification offers the sign-in link before the other actions`() {
        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(
                signInLink = "https://app.example/login?token=abc",
                actions = listOf(NotificationAction.Reply),
            ),
        )

        inOrder(builder) {
            verify(builder).addAction(eq(resourceProvider.iconOpenLink), eq("Open sign-in link"), any())
            verify(builder).addAction(eq(resourceProvider.iconReply), eq("Reply"), any())
        }
    }

    @Test
    fun `create notification without a sign-in link offers no link action`() {
        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(),
        )

        verify(builder, never()).addAction(eq(resourceProvider.iconOpenLink), any(), any())
    }

    @Test
    fun `create notification posts notification synchronously`() {
        val notificationHelper = createNotificationHelper()
        testSubject = SingleMessageNotificationCreator(
            notificationHelper = notificationHelper,
            actionCreator = createNotificationActionCreator(),
            resourceProvider = resourceProvider,
            lockScreenNotificationCreator = mock(),
            notificationPreferenceManager = notificationPreferenceManager,
            application = ApplicationProvider.getApplicationContext<Application>(),
            logger = TestLogger(),
        )

        testSubject.createSingleNotification(
            baseNotificationData = createBaseNotificationData(),
            singleNotificationData = createSingleNotificationData(),
        )

        verify(notificationHelper).notify(eq(accountId), eq(23), eq(notification))
    }

    private fun createNotificationHelper(): NotificationHelper {
        return mock {
            on { createNotificationBuilder(eq(accountId), any(), any()) } doReturn builder
        }
    }

    private fun createNotificationActionCreator(): NotificationActionCreator {
        val pendingIntent = mock<PendingIntent>()
        return mock {
            on { createViewMessagePendingIntent(any()) } doReturn pendingIntent
            on { createDismissMessagePendingIntent(any()) } doReturn pendingIntent
            on { createReplyPendingIntent(any()) } doReturn pendingIntent
            on { createCopyCodePendingIntent(any(), any()) } doReturn pendingIntent
            on { createOpenSignInLinkPendingIntent(any(), any()) } doReturn pendingIntent
        }
    }

    private fun createBaseNotificationData(): BaseNotificationData {
        return BaseNotificationData(
            accountId = accountId,
            accountName = "Account name",
            messagesNotificationChannelVersion = 1,
            groupKey = "group",
            color = 0,
            newMessagesCount = 1,
            lockScreenNotificationData = LockScreenNotificationData.None,
            appearance = NotificationAppearance(
                ringtone = null,
                vibrationPattern = null,
                ledColor = null,
            ),
        )
    }

    private fun createSingleNotificationData(
        isSenderAuthenticated: Boolean = false,
        verificationCode: String? = null,
        signInLink: String? = null,
        actions: List<NotificationAction> = emptyList(),
    ): SingleNotificationData {
        return SingleNotificationData(
            notificationId = 23,
            isSilent = true,
            timestamp = 9000,
            content = NotificationContent(
                messageReference = MessageReference(accountId, FolderIdFactory.create(), "uid"),
                sender = Address("alice@example.com", "Alice"),
                subject = "Subject",
                preview = "Preview",
                summary = "Summary",
                isSenderAuthenticated = isSenderAuthenticated,
                verificationCode = verificationCode,
                signInLink = signInLink,
            ),
            actions = actions,
            wearActions = emptyList(),
            addLockScreenNotification = false,
        )
    }

    private class TestAvatarNotificationResourceProvider :
        NotificationResourceProvider by TestNotificationResourceProvider() {
        var avatarCalls = 0
        var lastSenderAuthenticated: Boolean? = null

        override fun avatar(address: Address, isSenderAuthenticated: Boolean): Bitmap? {
            avatarCalls += 1
            lastSenderAuthenticated = isSenderAuthenticated
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    private class FakeNotificationPreferenceManager : NotificationPreferenceManager {
        private val prefs = MutableStateFlow(NotificationPreference())

        override fun save(config: NotificationPreference) = Unit

        override fun getConfig(): NotificationPreference = prefs.value

        override fun getConfigFlow(): Flow<NotificationPreference> = prefs

        fun setShowContactPictureInNotification(isEnabled: Boolean) {
            prefs.update { it.copy(isShowContactPictureInNotification = isEnabled) }
        }
    }
}
