package app.k9mail.feature.widget.message.list

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.core.app.PendingIntentCompat
import com.fsck.k9.CoreResourceProvider
import com.fsck.k9.activity.MessageCompose
import com.fsck.k9.activity.MessageHomeActivity
import com.fsck.k9.activity.MessageHomeActivity.Companion.intentDisplaySearch
import net.thunderbird.feature.search.legacy.SearchAccount.Companion.createUnifiedInboxSearch

/**
 * What the message list widget shows.
 */
internal interface MessageListWidgetContent {
    /**
     * The widget itself: its title bar, and a list that has no rows yet.
     */
    fun createViews(): RemoteViews

    /**
     * The rows of the list, loaded anew on every call, or `null` when they could not be loaded.
     */
    @WorkerThread
    @RequiresApi(Build.VERSION_CODES.S)
    fun createRows(): RemoteViews.RemoteCollectionItems?
}

internal class DefaultMessageListWidgetContent(
    private val context: Context,
    private val coreResourceProvider: CoreResourceProvider,
) : MessageListWidgetContent {

    override fun createViews(): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.message_list_widget_layout)

        views.setTextViewText(R.id.folder, context.getString(R.string.message_list_widget_inbox_title))

        val viewAction = viewActionTemplatePendingIntent()
        views.setPendingIntentTemplate(R.id.listView, viewAction)

        val composeAction = composeActionPendingIntent()
        views.setOnClickPendingIntent(R.id.new_message, composeAction)

        val headerClickAction = viewUnifiedFoldersPendingIntent()
        views.setOnClickPendingIntent(R.id.top_controls, headerClickAction)

        return views
    }

    @RequiresApi(Build.VERSION_CODES.S)
    override fun createRows(): RemoteViews.RemoteCollectionItems? {
        val rowFactory = MessageListRemoteViewFactory(context)
        rowFactory.onCreate()
        if (!rowFactory.loadMessageList()) return null

        val rows = RemoteViews.RemoteCollectionItems.Builder()
            .setHasStableIds(rowFactory.hasStableIds())
            .setViewTypeCount(rowFactory.viewTypeCount)
        for (position in 0 until rowFactory.count) {
            rows.addItem(rowFactory.getItemId(position), rowFactory.getViewAt(position))
        }

        return rows.build()
    }

    private fun viewActionTemplatePendingIntent(): PendingIntent {
        val intent = MessageHomeActivity.actionDisplayMessageTemplateIntent(
            context,
            openInUnifiedInbox = true,
            messageViewOnly = true,
        )
        return createActivityPendingIntent(requestCode = 1, intent, isMutable = true)
    }

    private fun viewUnifiedFoldersPendingIntent(): PendingIntent {
        val unifiedFoldersSearch = createUnifiedInboxSearch(
            title = coreResourceProvider.unifiedInboxTitle(),
            detail = coreResourceProvider.unifiedInboxDetail(),
        )
        val intent = intentDisplaySearch(
            context = context,
            search = unifiedFoldersSearch.relatedSearch,
            noThreading = true,
            newTask = true,
            clearTop = true,
        )
        return createActivityPendingIntent(requestCode = -1, intent, isMutable = false)
    }

    private fun composeActionPendingIntent(): PendingIntent {
        val intent = Intent(context, MessageCompose::class.java).apply {
            action = MessageCompose.ACTION_COMPOSE
        }
        return createActivityPendingIntent(requestCode = 0, intent, isMutable = false)
    }

    private fun createActivityPendingIntent(requestCode: Int, intent: Intent, isMutable: Boolean): PendingIntent {
        // Only returns null when using FLAG_NO_CREATE
        return checkNotNull(
            PendingIntentCompat.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT, isMutable),
        ) {
            "Failed to create activity PendingIntent"
        }
    }
}
