package net.thunderbird.app.common.feature.sentcheck

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fsck.k9.notification.NotificationActionCreator
import com.fsck.k9.notification.NotificationChannelManager
import com.fsck.k9.notification.NotificationChannelManager.ChannelType
import com.fsck.k9.notification.NotificationResourceProvider
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.common.R
import net.thunderbird.app.common.account.displayName
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager

private const val LOG_TAG = "SentCheck"

/**
 * One notification per message, in a range of its own next to the one for nearly full mailboxes.
 */
private const val NOTIFICATION_ID_BASE = 0x5C000000
private const val NOTIFICATION_ID_MASK = 0x00FFFFFF

/**
 * Names the message that was not sent and says where it is, on the account's channel for warnings. Tapping it opens
 * the folder the message is in.
 */
internal class LegacySentMailNotifier(
    private val context: Context,
    private val accountManager: LegacyAccountManager,
    private val outboxFolderManager: OutboxFolderManager,
    private val notificationChannelManager: NotificationChannelManager,
    private val actionCreator: NotificationActionCreator,
    private val resourceProvider: NotificationResourceProvider,
    private val logger: Logger,
) : SentMailNotifier {

    override fun notify(mail: SentMailRecord, problem: SentMailProblem) {
        val account = accountManager.findById(mail.accountId) ?: return
        // Checked here, beside the call that needs it, where lint can see it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val title = context.getString(problem.title)
        val text = problem.text(mail)
        val notification = createBuilder(account, title)
            .setAutoCancel(true)
            .setContentText(text)
            .setSubText(account.displayName)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(problem.contentIntent(account))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            // The subject stays off a lock screen that hides private content.
            .setPublicVersion(createBuilder(account, title).build())
            .build()

        post(mail.notificationId, notification)
    }

    override fun cancel(mail: SentMailRecord) {
        NotificationManagerCompat.from(context).cancel(mail.notificationId)
    }

    private fun createBuilder(account: LegacyAccount, title: String): NotificationCompat.Builder {
        val channelId = notificationChannelManager.getChannelIdFor(
            account.id,
            ChannelType.MISCELLANEOUS,
            account.messagesNotificationChannelVersion,
        )
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(resourceProvider.iconWarning)
            .setColor(account.profile.color)
            .setWhen(System.currentTimeMillis())
            .setContentTitle(title)
    }

    private val SentMailProblem.title: Int
        get() = when (this) {
            SentMailProblem.WAITING_IN_OUTBOX -> R.string.sent_check_waiting_title
            SentMailProblem.MOVED_TO_DRAFTS, SentMailProblem.MISSING -> R.string.sent_check_not_sent_title
            SentMailProblem.NO_COPY_IN_SENT -> R.string.sent_check_no_copy_title
        }

    private fun SentMailProblem.text(mail: SentMailRecord): String {
        val subject = mail.subject?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.sent_check_no_subject)
        return when (this) {
            SentMailProblem.WAITING_IN_OUTBOX -> {
                val time = DateUtils.formatDateTime(
                    context,
                    mail.queuedAt.toEpochMilliseconds(),
                    DateUtils.FORMAT_SHOW_TIME,
                )
                context.getString(R.string.sent_check_waiting_text, subject, time)
            }

            SentMailProblem.MOVED_TO_DRAFTS -> context.getString(R.string.sent_check_moved_to_drafts_text, subject)

            SentMailProblem.MISSING -> context.getString(R.string.sent_check_missing_text, subject)

            SentMailProblem.NO_COPY_IN_SENT -> context.getString(R.string.sent_check_no_copy_text, subject)
        }
    }

    private fun SentMailProblem.contentIntent(account: LegacyAccount): PendingIntent {
        val folderId = when (this) {
            // Waits for the real ID; the lookup that does not wait has no answer while the Outbox is not known yet.
            // Without an Outbox the folder list is opened instead.
            SentMailProblem.WAITING_IN_OUTBOX ->
                runCatching { runBlocking { outboxFolderManager.getOutboxFolderId(account.id) } }.getOrNull()

            SentMailProblem.MOVED_TO_DRAFTS -> account.draftsFolderId

            SentMailProblem.MISSING -> null

            SentMailProblem.NO_COPY_IN_SENT -> account.sentFolderId
        }
        return if (folderId != null) {
            actionCreator.createViewFolderPendingIntent(account.id, folderId)
        } else {
            actionCreator.createViewFolderListPendingIntent(account.id)
        }
    }

    private val SentMailRecord.notificationId: Int
        get() = NOTIFICATION_ID_BASE + (messageIdHeader.hashCode() and NOTIFICATION_ID_MASK)

    /**
     * Posts the notification. Only called from [notify], after it has checked that notifications may be posted.
     */
    @SuppressLint("MissingPermission")
    private fun post(notificationId: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            logger.debug(LOG_TAG) { "Posted a notification about a message that was not sent" }
        } catch (e: SecurityException) {
            logger.warn(LOG_TAG, e) { "Could not post a notification about a message that was not sent" }
        }
    }
}
