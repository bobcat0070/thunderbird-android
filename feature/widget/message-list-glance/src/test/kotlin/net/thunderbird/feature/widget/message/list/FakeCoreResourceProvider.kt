package net.thunderbird.feature.widget.message.list

import com.fsck.k9.CoreResourceProvider
import com.fsck.k9.notification.PushNotificationState

@Suppress("TooManyFunctions")
internal class FakeCoreResourceProvider : CoreResourceProvider {
    override fun unifiedInboxTitle() = "Unified Inbox"
    override fun unifiedInboxDetail() = "All messages in unified folders"

    override fun defaultIdentityDescription() = error("not used")
    override fun contactDisplayNamePrefix() = error("not used")
    override fun contactUnknownSender() = error("not used")
    override fun contactUnknownRecipient() = error("not used")
    override fun messageHeaderFrom() = error("not used")
    override fun messageHeaderTo() = error("not used")
    override fun messageHeaderCc() = error("not used")
    override fun messageHeaderDate() = error("not used")
    override fun messageHeaderSubject() = error("not used")
    override fun messageHeaderSeparator() = error("not used")
    override fun noSubject() = error("not used")
    override fun userAgent() = error("not used")
    override fun replyHeader(sender: String) = error("not used")
    override fun replyHeader(sender: String, sentDate: String) = error("not used")
    override fun pushNotificationText(notificationState: PushNotificationState) = error("not used")
    override fun pushNotificationInfoText() = error("not used")
    override fun pushNotificationGrantAlarmPermissionText() = error("not used")
}
