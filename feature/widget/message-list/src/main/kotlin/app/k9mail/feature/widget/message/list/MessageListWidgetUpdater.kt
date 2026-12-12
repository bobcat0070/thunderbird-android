package app.k9mail.feature.widget.message.list

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import net.thunderbird.components.core.logging.Logger

private const val TAG = "MessageListWidgetUpdater"

/**
 * Sends the message list widgets to the home screen.
 *
 * From Android 16 on their rows are sent along. They used to be left for the system to fetch from
 * [MessageListWidgetService], but Android 17 mixes up the pictures of such rows. It keeps the pictures of all rows in
 * one list, and each row names its picture by its position there. A refresh of the rows alone adds the new pictures
 * after the old ones. Copying the widget for the home screen then numbers the rows, which the copy and the original
 * share, by the list of the copy. A home screen that later reads the original gets the old pictures with the new
 * numbers: every row shows the picture of another one. It makes no difference whether a row holds a bitmap or a link.
 *
 * Rows sent with the widget are not shared between copies, and their list of pictures starts out empty every time.
 */
internal class MessageListWidgetUpdater(
    private val context: Context,
    private val config: MessageListWidgetConfig,
    private val content: MessageListWidgetContent,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appWidgetManager: AppWidgetManager? by lazy { AppWidgetManager.getInstance(context) }

    // Requests made while the rows are being loaded are answered together, by loading them once more afterwards.
    private val updateRequests = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        if (appWidgetManager == null) {
            logger.verbose(tag = TAG) { "Message list widget is not supported on this device." }
        } else if (sendsRowsWithWidget()) {
            coroutineScope.launch(ioDispatcher) {
                for (request in updateRequests) {
                    sendWidgetsWithRows()
                }
            }
        }
    }

    fun getAppWidgetIds(): IntArray {
        val componentName = ComponentName(context, config.providerClass)
        return appWidgetManager?.getAppWidgetIds(componentName) ?: intArrayOf()
    }

    /**
     * Sends the widgets [appWidgetIds] as a whole.
     */
    fun updateWidgets(appWidgetIds: IntArray) {
        if (sendsRowsWithWidget()) {
            updateRequests.trySend(Unit)
        } else {
            val views = content.createViews()
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.listView, Intent(context, MessageListWidgetService::class.java))
            appWidgetManager?.updateAppWidget(appWidgetIds, views)
        }
    }

    /**
     * Brings the rows of all widgets up to date.
     */
    fun updateRows() {
        val appWidgetIds = getAppWidgetIds()
        if (appWidgetIds.isEmpty()) return

        if (sendsRowsWithWidget()) {
            updateRequests.trySend(Unit)
        } else {
            @Suppress("DEPRECATION")
            appWidgetManager?.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.listView)
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    @Suppress("TooGenericExceptionCaught")
    private fun sendWidgetsWithRows() {
        val appWidgetIds = getAppWidgetIds()
        if (appWidgetIds.isEmpty()) return

        try {
            // When the rows could not be loaded, the home screen keeps the widget it has. Mail changing during the
            // load is what makes it fail, and that change asks for the next update.
            val rows = content.createRows() ?: return

            val views = content.createViews()
            views.setRemoteAdapter(R.id.listView, rows)
            appWidgetManager?.updateAppWidget(appWidgetIds, views)
        } catch (e: RuntimeException) {
            logger.error(tag = TAG, throwable = e) { "Error while updating message list widget" }
        }
    }

    // Android 16 already sends all rows in one update, so sending them ourselves makes the update no larger.
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    private fun sendsRowsWithWidget() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
}
