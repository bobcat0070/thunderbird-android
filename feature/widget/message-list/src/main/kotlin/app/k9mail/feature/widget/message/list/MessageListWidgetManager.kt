package app.k9mail.feature.widget.message.list

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import app.k9mail.legacy.mailstore.MessageListChangedListener
import app.k9mail.legacy.mailstore.MessageListRepository
import com.fsck.k9.core.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.preference.widget.WidgetSettingsPreferenceManager

private const val TAG = "MessageListWidgetManager"

class MessageListWidgetManager internal constructor(
    private val context: Context,
    private val messageListRepository: MessageListRepository,
    private val config: MessageListWidgetConfig,
    private val widgetSettingsPreferenceManager: WidgetSettingsPreferenceManager,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
    private val updater: MessageListWidgetUpdater,
) {
    private var listenerAdded = false
    private val listener = MessageListChangedListener {
        onMessageListChanged()
    }

    fun init() {
        updater.start()

        if (isAtLeastOneMessageListWidgetAdded()) {
            resetMessageListWidget()
            registerMessageListChangedListener()
        }

        observeWidgetSettings()
    }

    /**
     * Redraws the widget when the categories it shows are changed.
     *
     * Without this the widget only reloads when mail changes, so narrowing the categories would appear to do
     * nothing until the next message arrived.
     */
    private fun observeWidgetSettings() {
        coroutineScope.launch {
            widgetSettingsPreferenceManager.getConfigFlow()
                .distinctUntilChanged()
                .drop(1)
                .collect { onMessageListChanged() }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun onMessageListChanged() {
        try {
            updater.updateRows()
        } catch (e: RuntimeException) {
            if (BuildConfig.DEBUG) {
                throw e
            } else {
                logger.error(tag = TAG, throwable = e) { "Error while updating message list widget" }
            }
        }
    }

    internal fun onWidgetAdded() {
        logger.verbose(tag = TAG) { "Message list widget added" }

        registerMessageListChangedListener()
    }

    internal fun onWidgetRemoved() {
        logger.verbose(tag = TAG) { "Message list widget removed" }

        if (!isAtLeastOneMessageListWidgetAdded()) {
            unregisterMessageListChangedListener()
        }
    }

    @Synchronized
    private fun registerMessageListChangedListener() {
        if (!listenerAdded) {
            listenerAdded = true
            messageListRepository.addListener(listener)

            logger.verbose(tag = TAG) { "Message list widget is now listening for message list changes…" }
        }
    }

    @Synchronized
    private fun unregisterMessageListChangedListener() {
        if (listenerAdded) {
            listenerAdded = false
            messageListRepository.removeListener(listener)

            logger.verbose(tag = TAG) { "Message list widget stopped listening for message list changes." }
        }
    }

    private fun isAtLeastOneMessageListWidgetAdded(): Boolean {
        return updater.getAppWidgetIds().isNotEmpty()
    }

    private fun resetMessageListWidget() {
        val appWidgetIds = updater.getAppWidgetIds()
        if (appWidgetIds.isNotEmpty()) {
            val intent = Intent(context, config.providerClass).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
            }

            context.sendBroadcast(intent)
        }
    }
}
