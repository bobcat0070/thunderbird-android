package app.k9mail.feature.widget.message.list

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.widget.ListView
import app.k9mail.legacy.message.controller.MessageReference
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.CoreResourceProvider
import com.fsck.k9.helper.MessageHelper
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.android.common.contact.Contact
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.common.mail.EmailAddress
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.display.DisplaySettings
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettings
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
import net.thunderbird.feature.mail.message.MessageIdFactory
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val WIDGET_ID = 7

/**
 * The inbox is a folder of the database, as every folder a search names must be.
 */
private fun inboxFolderIdOf(accountId: AccountId) = LegacyFolderIdFactory.of(accountId.value, 1L)

/**
 * What the widget shows after reading the inbox failed, as it does when mail is removed during the read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class MessageListWidgetFailedReadTest {
    private val context = RuntimeEnvironment.getApplication()
    private val appWidgetManager = AppWidgetManager.getInstance(context)
    private val accountId = AccountIdFactory.create()
    private val messageListRepository = FakeMessageListRepository()

    @BeforeTest
    fun setUp() {
        val coreResourceProvider = FakeCoreResourceProvider()
        val messageListPreferencesManager = FakeMessageListPreferencesManager()
        val generalSettingsManager = FakeGeneralSettingsManager()

        startKoin {
            modules(
                module {
                    single<CoreResourceProvider> { coreResourceProvider }
                    single<GeneralSettingsManager> { generalSettingsManager }
                    factory {
                        MessageListLoader(
                            accountManager = FakeLegacyAccountManager(listOf(createAccount(accountId))),
                            messageListRepository = messageListRepository,
                            messageHelper = MessageHelper(
                                resourceProvider = coreResourceProvider,
                                contactRepository = FakeContactRepository(),
                                messageListPreferencesManager = messageListPreferencesManager,
                            ),
                            messageListPreferencesManager = messageListPreferencesManager,
                            outboxFolderManager = FakeOutboxFolderManager(),
                            generalSettingsManager = generalSettingsManager,
                            logger = TestLogger(),
                        )
                    }
                },
            )
        }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `rows sent with the widget should stay when a read fails`() = runTest {
        // Arrange
        addWidget()
        val testSubject = createUpdater()
        testSubject.start()
        messageListRepository.messages = listOf(createItem(2), createItem(1))
        testSubject.updateRows()
        runCurrent()

        // Act
        messageListRepository.failure = IllegalStateException("Couldn't read row 933, col 3 from CursorWindow")
        testSubject.updateRows()
        runCurrent()

        // Assert
        assertThat(shownRowIds()).containsExactly(2L, 1L)
    }

    @Test
    fun `rows sent with the widget should be gone when the inbox is empty`() = runTest {
        // Arrange
        addWidget()
        val testSubject = createUpdater()
        testSubject.start()
        messageListRepository.messages = listOf(createItem(2), createItem(1))
        testSubject.updateRows()
        runCurrent()

        // Act
        messageListRepository.messages = emptyList()
        testSubject.updateRows()
        runCurrent()

        // Assert
        assertThat(shownRowIds()).isEmpty()
    }

    @Test
    fun `rows sent with the widget should be read again after a failed read`() = runTest {
        // Arrange
        addWidget()
        val testSubject = createUpdater()
        testSubject.start()
        messageListRepository.messages = listOf(createItem(2), createItem(1))
        testSubject.updateRows()
        runCurrent()
        messageListRepository.failure = IllegalStateException("Couldn't read row 933, col 3 from CursorWindow")
        testSubject.updateRows()
        runCurrent()

        // Act
        messageListRepository.failure = null
        messageListRepository.messages = listOf(createItem(2))
        testSubject.updateRows()
        runCurrent()

        // Assert
        assertThat(shownRowIds()).containsExactly(2L)
    }

    @Test
    fun `rows fetched by the home screen should stay when a read fails`() {
        // Arrange
        val testSubject = MessageListRemoteViewFactory(context)
        testSubject.onCreate()
        messageListRepository.messages = listOf(createItem(2), createItem(1))
        testSubject.onDataSetChanged()

        // Act
        messageListRepository.failure = IllegalStateException("Couldn't read row 933, col 3 from CursorWindow")
        testSubject.onDataSetChanged()

        // Assert
        assertThat((0 until testSubject.count).map(testSubject::getItemId)).containsExactly(2L, 1L)
    }

    @Test
    fun `rows fetched by the home screen should be gone when the inbox is empty`() {
        // Arrange
        val testSubject = MessageListRemoteViewFactory(context)
        testSubject.onCreate()
        messageListRepository.messages = listOf(createItem(2), createItem(1))
        testSubject.onDataSetChanged()

        // Act
        messageListRepository.messages = emptyList()
        testSubject.onDataSetChanged()

        // Assert
        assertThat(testSubject.count).isEqualTo(0)
    }

    private fun addWidget() {
        val providerInfo = AppWidgetProviderInfo().apply {
            provider = ComponentName(context, TestWidgetProvider::class.java)
        }
        shadowOf(appWidgetManager).addInstalledProvider(providerInfo)
        shadowOf(appWidgetManager).addBoundWidget(WIDGET_ID, providerInfo)

        // Android puts rows only into a view that is part of a home screen. Robolectric's is not, and would keep
        // showing the rows of the first update.
        shadowOf(appWidgetManager).alwaysRecreateViewsDuringUpdate = true
    }

    private fun shownRowIds(): List<Long> {
        val adapter = shadowOf(appWidgetManager).getViewFor(WIDGET_ID)
            .findViewById<ListView>(R.id.listView)
            .adapter
        return (0 until adapter.count).map(adapter::getItemId)
    }

    private fun TestScope.createUpdater() = MessageListWidgetUpdater(
        context = context,
        config = object : MessageListWidgetConfig {
            override val providerClass = TestWidgetProvider::class.java
        },
        content = DefaultMessageListWidgetContent(context, FakeCoreResourceProvider()),
        coroutineScope = backgroundScope,
        logger = TestLogger(),
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun createItem(id: Long) = MessageListItem(
        displayName = "Sender",
        displayAddress = null,
        isSenderAuthenticated = false,
        displayDate = "",
        subject = "Subject",
        preview = "",
        isRead = false,
        isAnswered = false,
        isForwarded = false,
        hasAttachments = false,
        threadCount = 0,
        threadRoot = 0,
        accountColor = 0,
        messageReference = MessageReference(accountId, inboxFolderIdOf(accountId), "uid$id"),
        uniqueId = id,
        classification = MessageClass.HUMAN,
        sortSubject = null,
        sortMessageDate = id,
        sortInternalDate = id,
        sortIsStarred = false,
        sortMessageId = MessageIdFactory.create(),
    )

    class TestWidgetProvider : BaseMessageListWidgetProvider()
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

private class FakeGeneralSettingsManager : GeneralSettingsManager {
    private val settings = GeneralSettings(
        platformConfigProvider = object : PlatformConfigProvider {
            override val isDebug = true
        },
        display = DisplaySettings(
            visualSettings = DisplayVisualSettings(
                messageListSettings = DisplayMessageListSettings(isShowContactPicture = false),
            ),
        ),
    )

    @Deprecated("Use PreferenceManager<GeneralSettings>.getConfig() instead")
    override fun getSettings(): GeneralSettings = settings

    @Deprecated("Use PreferenceManager<GeneralSettings>.getConfigFlow() instead")
    override fun getSettingsFlow(): Flow<GeneralSettings> = flowOf(settings)

    override fun save(config: GeneralSettings) = error("not used")

    override fun getConfig(): GeneralSettings = settings

    override fun getConfigFlow(): Flow<GeneralSettings> = flowOf(settings)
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
