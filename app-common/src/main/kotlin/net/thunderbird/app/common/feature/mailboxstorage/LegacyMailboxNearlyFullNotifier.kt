package net.thunderbird.app.common.feature.mailboxstorage

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fsck.k9.backend.api.StorageQuota
import com.fsck.k9.mailstore.percentUsed
import com.fsck.k9.notification.NotificationActionCreator
import com.fsck.k9.notification.NotificationChannelManager
import com.fsck.k9.notification.NotificationChannelManager.ChannelType
import com.fsck.k9.notification.NotificationResourceProvider
import net.thunderbird.app.common.R
import net.thunderbird.app.common.account.displayName
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId

private const val LOG_TAG = "MailboxStorage"

/**
 * One notification per account, in a range of its own above the per-account ranges the other notifications use.
 */
private const val NOTIFICATION_ID_BASE = 0x5B000000
private const val NOTIFICATION_ID_MASK = 0x00FFFFFF

/**
 * Says an account's mailbox is nearly full and how much of it is used, on the account's channel for warnings.
 * Tapping it opens the account's folders, where the large ones can be cleared.
 */
internal class LegacyMailboxNearlyFullNotifier(
    private val context: Context,
    private val accountManager: LegacyAccountManager,
    private val notificationChannelManager: NotificationChannelManager,
    private val actionCreator: NotificationActionCreator,
    private val resourceProvider: NotificationResourceProvider,
    private val logger: Logger,
) : MailboxNearlyFullNotifier {

    override fun notify(accountId: AccountId, quota: StorageQuota) {
        val account = accountManager.findById(accountId) ?: return
        // Checked here, beside the call that needs it, where lint can see it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val title = context.getString(R.string.mailbox_nearly_full_title)
        val text = context.getString(
            R.string.mailbox_nearly_full_text,
            quota.percentUsed(),
            Formatter.formatShortFileSize(context, quota.limitBytes),
        )
        val channelId = notificationChannelManager.getChannelIdFor(
            account.id,
            ChannelType.MISCELLANEOUS,
            account.messagesNotificationChannelVersion,
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(resourceProvider.iconWarning)
            .setColor(account.profile.color)
            .setWhen(System.currentTimeMillis())
            .setAutoCancel(true)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(account.displayName)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(actionCreator.createViewFolderListPendingIntent(account.id))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        post(NOTIFICATION_ID_BASE + (accountId.toString().hashCode() and NOTIFICATION_ID_MASK), notification)
    }

    /**
     * Posts the notification. Only called from [notify], after it has checked that notifications may be posted.
     */
    @SuppressLint("MissingPermission")
    private fun post(notificationId: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            logger.debug(LOG_TAG) { "Posted a mailbox nearly full notification" }
        } catch (e: SecurityException) {
            logger.warn(LOG_TAG, e) { "Could not post a mailbox nearly full notification" }
        }
    }
}
