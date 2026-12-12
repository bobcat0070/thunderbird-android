package com.fsck.k9.notification

import android.app.Application
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.Builder as NotificationBuilder
import androidx.core.app.NotificationCompat.WearableExtender
import androidx.core.graphics.drawable.IconCompat
import com.fsck.k9.notification.NotificationChannelManager.ChannelType
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.preference.notification.NotificationPreferenceManager

private const val TAG = "SingleMessageNotificationCreator"

internal class SingleMessageNotificationCreator(
    private val notificationHelper: NotificationHelper,
    private val actionCreator: NotificationActionCreator,
    private val resourceProvider: NotificationResourceProvider,
    private val lockScreenNotificationCreator: LockScreenNotificationCreator,
    private val notificationPreferenceManager: NotificationPreferenceManager,
    private val application: Application,
    private val logger: Logger,
) {
    fun createSingleNotification(
        baseNotificationData: BaseNotificationData,
        singleNotificationData: SingleNotificationData,
        isGroupSummary: Boolean = false,
    ) {
        val accountId = baseNotificationData.accountId
        val notificationId = singleNotificationData.notificationId
        val content = singleNotificationData.content

        val notification = notificationHelper.createNotificationBuilder(
            accountId,
            ChannelType.MESSAGES,
            baseNotificationData.messagesNotificationChannelVersion,
        )
            .setCategory(NotificationCompat.CATEGORY_EMAIL)
            .setGroup(baseNotificationData.groupKey)
            .setGroupSummary(isGroupSummary)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setSmallIcon(resourceProvider.iconNewMail)
            .setAvatar(singleNotificationData.content)
            .setColor(baseNotificationData.color)
            .setWhen(singleNotificationData.timestamp)
            .setTicker(content.summary)
            .setContentTitle(content.sender.personal)
            .setContentText(content.subject)
            .setSubText(baseNotificationData.accountName)
            .setBigText(content.preview)
            .setContentIntent(actionCreator.createViewMessagePendingIntent(content.messageReference))
            .setDeleteIntent(actionCreator.createDismissMessagePendingIntent(content.messageReference))
            .setDeviceActions(singleNotificationData)
            .setWearActions(singleNotificationData)
            .setAppearance(singleNotificationData.isSilent, baseNotificationData.appearance)
            .setLockScreenNotification(baseNotificationData, singleNotificationData.addLockScreenNotification)
            .build()

        if (isGroupSummary) {
            logger.verbose(tag = TAG) {
                "Creating single summary notification (silent=${singleNotificationData.isSilent}): $notification"
            }
        }
        notificationHelper.notify(accountId, notificationId, notification)
    }

    private fun NotificationBuilder.setAvatar(content: NotificationContent) = apply {
        if (!notificationPreferenceManager.getConfig().isShowContactPictureInNotification) return@apply

        resourceProvider.avatar(content.sender, content.isSenderAuthenticated)?.let {
            // Not an adaptive icon: that mask crops to a circle and scales to the safe zone, which cuts the
            // corners off a sender's brand mark and takes the verification badge with them - the badge is
            // exactly what says whether an authority vouched for the logo, so a logo shown without it claims
            // more than it should. The bitmap already carries its own shape, drawn the same way the message
            // list draws it, so the notification now shows the sender the way the list about to be opened
            // will. Device contact photos come through square here rather than masked round, which is how
            // the list has always shown them.
            setLargeIcon(IconCompat.createWithBitmap(it).toIcon(application))
        }
    }

    private fun NotificationBuilder.setBigText(text: CharSequence) = apply {
        setStyle(NotificationCompat.BigTextStyle().bigText(text))
    }

    private fun NotificationBuilder.setDeviceActions(notificationData: SingleNotificationData) = apply {
        // First, because Android shows only the first three actions and the code is why the notification is open.
        notificationData.content.verificationCode?.let { code -> addCopyCodeAction(notificationData, code) }
        notificationData.content.signInLink?.let { link -> addOpenSignInLinkAction(notificationData, link) }

        val actions = notificationData.actions
        for (action in actions) {
            when (action) {
                NotificationAction.Reply -> addReplyAction(notificationData)
                NotificationAction.MarkAsRead -> addMarkAsReadAction(notificationData)
                NotificationAction.Delete -> addDeleteAction(notificationData)
                NotificationAction.Archive -> addArchiveAction(notificationData)
                NotificationAction.Spam -> addMarkAsSpamAction(notificationData)
                NotificationAction.Star -> addStarAction(notificationData)
            }
        }
    }

    private fun NotificationBuilder.addCopyCodeAction(notificationData: SingleNotificationData, code: String) {
        val icon = resourceProvider.iconCopy
        val title = resourceProvider.actionCopyCode(code)
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createCopyCodePendingIntent(messageReference, code)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addOpenSignInLinkAction(notificationData: SingleNotificationData, link: String) {
        val icon = resourceProvider.iconOpenLink
        val title = resourceProvider.actionOpenSignInLink()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createOpenSignInLinkPendingIntent(messageReference, link)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addReplyAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconReply
        val title = resourceProvider.actionReply()
        val content = notificationData.content
        val messageReference = content.messageReference
        val replyToMessagePendingIntent = actionCreator.createReplyPendingIntent(messageReference)

        addAction(icon, title, replyToMessagePendingIntent)
    }

    private fun NotificationBuilder.addMarkAsReadAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconMarkAsRead
        val title = resourceProvider.actionMarkAsRead()
        val content = notificationData.content
        val messageReference = content.messageReference
        val action = actionCreator.createMarkMessageAsReadPendingIntent(messageReference)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addDeleteAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconDelete
        val title = resourceProvider.actionDelete()
        val content = notificationData.content
        val messageReference = content.messageReference
        val action = actionCreator.createDeleteMessagePendingIntent(messageReference)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addArchiveAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconArchive
        val title = resourceProvider.actionArchive()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createArchiveMessagePendingIntent(messageReference)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addMarkAsSpamAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconMarkAsSpam
        val title = resourceProvider.actionMarkAsSpam()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createMarkMessageAsSpamPendingIntent(messageReference)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.addStarAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.iconStar
        val title = resourceProvider.actionStar()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createMarkMessageAsStarPendingIntent(messageReference)

        addAction(icon, title, action)
    }

    private fun NotificationBuilder.setWearActions(notificationData: SingleNotificationData) = apply {
        val wearableExtender = WearableExtender().apply {
            for (action in notificationData.wearActions) {
                when (action) {
                    WearNotificationAction.Reply -> addReplyAction(notificationData)
                    WearNotificationAction.MarkAsRead -> addMarkAsReadAction(notificationData)
                    WearNotificationAction.Delete -> addDeleteAction(notificationData)
                    WearNotificationAction.Archive -> addArchiveAction(notificationData)
                    WearNotificationAction.Spam -> addMarkAsSpamAction(notificationData)
                }
            }
        }

        extend(wearableExtender)
    }

    private fun WearableExtender.addReplyAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.wearIconReplyAll
        val title = resourceProvider.actionReply()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createReplyPendingIntent(messageReference)
        val replyAction = NotificationCompat.Action.Builder(icon, title, action).build()

        addAction(replyAction)
    }

    private fun WearableExtender.addMarkAsReadAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.wearIconMarkAsRead
        val title = resourceProvider.actionMarkAsRead()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createMarkMessageAsReadPendingIntent(messageReference)
        val markAsReadAction = NotificationCompat.Action.Builder(icon, title, action).build()

        addAction(markAsReadAction)
    }

    private fun WearableExtender.addDeleteAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.wearIconDelete
        val title = resourceProvider.actionDelete()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createDeleteMessagePendingIntent(messageReference)
        val deleteAction = NotificationCompat.Action.Builder(icon, title, action).build()

        addAction(deleteAction)
    }

    private fun WearableExtender.addArchiveAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.wearIconArchive
        val title = resourceProvider.actionArchive()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createArchiveMessagePendingIntent(messageReference)
        val archiveAction = NotificationCompat.Action.Builder(icon, title, action).build()

        addAction(archiveAction)
    }

    private fun WearableExtender.addMarkAsSpamAction(notificationData: SingleNotificationData) {
        val icon = resourceProvider.wearIconMarkAsSpam
        val title = resourceProvider.actionMarkAsSpam()
        val messageReference = notificationData.content.messageReference
        val action = actionCreator.createMarkMessageAsSpamPendingIntent(messageReference)
        val spamAction = NotificationCompat.Action.Builder(icon, title, action).build()

        addAction(spamAction)
    }

    private fun NotificationBuilder.setLockScreenNotification(
        notificationData: BaseNotificationData,
        addLockScreenNotification: Boolean,
    ) = apply {
        if (addLockScreenNotification) {
            lockScreenNotificationCreator.configureLockScreenNotification(this, notificationData)
        }
    }
}
