package app.k9mail.feature.widget.message.list

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Build
import android.widget.ListView
import android.widget.RemoteViews
import app.k9mail.legacy.mailstore.MessageListChangedListener
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.preference.widget.WidgetSettings
import net.thunderbird.core.preference.widget.WidgetSettingsPreferenceManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val WIDGET_ID = 7

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class MessageListWidgetManagerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val appWidgetManager = AppWidgetManager.getInstance(context)
    private val messageListRepository = FakeMessageListRepository()
    private val content = FakeMessageListWidgetContent()

    @Test
    fun `new mail should send the widget with all of its rows`() = runTest {
        addWidget()
        content.rowIds = listOf(1, 2)
        val testSubject = createTestSubject()
        testSubject.init()

        content.rowIds = listOf(3, 1, 2)
        messageListRepository.notifyMessageListChanged(AccountIdFactory.create())
        runCurrent()

        assertThat(shownRowIds()).containsExactly(3L, 1L, 2L)
    }

    @Test
    fun `an update the system asks for should send the widget with its rows`() = runTest {
        addWidget()
        content.rowIds = listOf(1, 2)
        val updater = createUpdater()
        val testSubject = createTestSubject(updater)
        testSubject.init()

        updater.updateWidgets(intArrayOf(WIDGET_ID))
        runCurrent()

        assertThat(shownRowIds()).containsExactly(1L, 2L)
    }

    @Test
    fun `several changes at once should load the rows once`() = runTest {
        addWidget()
        val testSubject = createTestSubject()
        testSubject.init()

        repeat(5) { messageListRepository.notifyMessageListChanged(AccountIdFactory.create()) }
        runCurrent()

        assertThat(content.loadCount).isEqualTo(1)
    }

    @Test
    fun `a failed update should not stop later ones`() = runTest {
        addWidget()
        val testSubject = createTestSubject()
        testSubject.init()
        content.failure = IllegalStateException("too large")
        messageListRepository.notifyMessageListChanged(AccountIdFactory.create())
        runCurrent()

        content.failure = null
        content.rowIds = listOf(4)
        messageListRepository.notifyMessageListChanged(AccountIdFactory.create())
        runCurrent()

        assertThat(shownRowIds()).containsExactly(4L)
    }

    @Test
    fun `without a widget no rows should be loaded`() = runTest {
        val updater = createUpdater()
        val testSubject = createTestSubject(updater)
        testSubject.init()

        updater.updateWidgets(intArrayOf())
        runCurrent()

        assertThat(content.loadCount).isEqualTo(0)
    }

    private fun addWidget() {
        val providerInfo = AppWidgetProviderInfo().apply {
            provider = ComponentName(context, TestWidgetProvider::class.java)
        }
        shadowOf(appWidgetManager).addInstalledProvider(providerInfo)
        shadowOf(appWidgetManager).addBoundWidget(WIDGET_ID, providerInfo)
    }

    private fun shownRowIds(): List<Long> {
        val adapter = shadowOf(appWidgetManager).getViewFor(WIDGET_ID)
            .findViewById<ListView>(R.id.listView)
            .adapter
        return (0 until adapter.count).map(adapter::getItemId)
    }

    private val config = object : MessageListWidgetConfig {
        override val providerClass = TestWidgetProvider::class.java
    }

    private fun TestScope.createUpdater() = MessageListWidgetUpdater(
        context = context,
        config = config,
        content = content,
        coroutineScope = backgroundScope,
        logger = TestLogger(),
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.createTestSubject(
        updater: MessageListWidgetUpdater = createUpdater(),
    ) = MessageListWidgetManager(
        context = context,
        messageListRepository = messageListRepository,
        config = config,
        widgetSettingsPreferenceManager = FakeWidgetSettingsPreferenceManager(),
        coroutineScope = backgroundScope,
        logger = TestLogger(),
        updater = updater,
    )

    class TestWidgetProvider : BaseMessageListWidgetProvider()

    private inner class FakeMessageListWidgetContent : MessageListWidgetContent {
        var rowIds = emptyList<Long>()
        var failure: RuntimeException? = null
        var loadCount = 0

        override fun createViews() = RemoteViews(context.packageName, R.layout.message_list_widget_layout)

        override fun createRows(): RemoteViews.RemoteCollectionItems {
            loadCount++
            failure?.let { throw it }

            val rows = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true)
            for (rowId in rowIds) {
                rows.addItem(rowId, RemoteViews(context.packageName, R.layout.message_list_widget_list_item))
            }
            return rows.build()
        }
    }

    private class FakeWidgetSettingsPreferenceManager : WidgetSettingsPreferenceManager {
        private val settings = MutableStateFlow(WidgetSettings())

        override fun save(config: WidgetSettings) {
            settings.value = config
        }

        override fun getConfig(): WidgetSettings = settings.value

        override fun getConfigFlow(): Flow<WidgetSettings> = settings
    }

    private class FakeMessageListRepository : MessageListRepository {
        private val listeners = mutableListOf<MessageListChangedListener>()

        override fun addListener(listener: MessageListChangedListener) {
            listeners.add(listener)
        }

        override fun addListener(accountId: AccountId, listener: MessageListChangedListener) = error("not used")

        override fun removeListener(listener: MessageListChangedListener) {
            listeners.remove(listener)
        }

        override fun notifyMessageListChanged(accountId: AccountId) {
            listeners.forEach { it.onMessageListChanged() }
        }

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
        ): List<T> = error("not used")

        override fun <T> getThread(
            accountId: AccountId,
            threadId: Long,
            sortOrder: String,
            messageMapper: MessageMapper<T>,
        ): List<T> = error("not used")
    }
}
