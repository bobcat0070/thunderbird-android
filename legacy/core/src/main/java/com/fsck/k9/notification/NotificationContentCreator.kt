package com.fsck.k9.notification

import android.text.SpannableStringBuilder
import app.k9mail.legacy.message.extractors.PreviewResult.PreviewType
import com.fsck.k9.helper.MessageHelper
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import com.fsck.k9.message.extractors.findVerificationCode
import com.fsck.k9.message.html.hostOf
import com.fsck.k9.mailstore.LocalMessage
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.feature.blocklist.BlocklistKind
import net.thunderbird.feature.blocklist.DomainBlocklist
import net.thunderbird.feature.impersonation.ImpersonationChecker

private const val WARNING_MARK = "\u26A0"

internal class NotificationContentCreator(
    private val resourceProvider: NotificationResourceProvider,
    private val contactRepository: ContactRepository,
    private val messageListPreferencesManager: MessageListPreferencesManager,
    private val impersonationChecker: ImpersonationChecker? = null,
    private val domainBlocklist: DomainBlocklist? = null,
    private val signInLinkReader: SignInLinkReader? = null,
) {
    fun createFromMessage(message: LocalMessage, isFromSelf: Boolean): NotificationContent {
        val sender = getMessageSender(message, isFromSelf)
        val senderWarning = message.from?.firstOrNull()?.let(::senderWarning)
        // A warning about the sender says more, and a lookalike's mail is no security alert to trust.
        val securityAlert = if (senderWarning == null) {
            trustedSecurityAlert(message, message.isSenderAuthenticated)?.let(resourceProvider::securityAlert)
        } else {
            null
        }

        return NotificationContent(
            messageReference = message.makeMessageReference(),
            sender = sender,
            subject = getMessageSubject(message),
            preview = withSenderWarning(senderWarning ?: securityAlert, getMessagePreview(message)),
            summary = buildMessageSummary(sender.personal, getMessageSubject(message)),
            isSenderAuthenticated = message.isSenderAuthenticated,
            verificationCode = if (senderWarning == null) getVerificationCode(message) else null,
            signInLink = if (senderWarning == null) getSignInLink(message) else null,
        )
    }

    /**
     * A link to a threat-listed site is not offered, whoever sent it: the link check would warn about it, but a
     * notification button is no place to start from.
     */
    private fun getSignInLink(message: LocalMessage): String? {
        val link = signInLinkReader?.read(message)
        val host = link?.let(::hostOf)
        return link.takeIf { host != null && domainBlocklist?.match(host)?.kind != BlocklistKind.THREAT }
    }

    private fun getVerificationCode(message: LocalMessage): String? {
        val preview = message.preview.takeIf { message.previewType == PreviewType.TEXT }
        return findVerificationCode(message.subject, preview)
    }

    /**
     * Puts a warning first when the sender looks like someone they are not, or their domain is on the threat
     * blocklist, since a notification is often all of a message that is read before acting on it. Checked against
     * the address the message came from, not the contact name the notification may show in its place. The general
     * blocklist is left out: it holds plenty of ordinary mailing domains, and a notification is no place for a note
     * that is only information.
     */
    private fun withSenderWarning(warning: String?, preview: CharSequence): CharSequence {
        if (warning == null) return preview

        return SpannableStringBuilder().apply {
            append(WARNING_MARK)
            append(' ')
            append(warning)
            append('\n')
            append(preview)
        }
    }

    private fun senderWarning(from: Address): String? = when {
        impersonationChecker?.check(from.personal, from.address) != null -> resourceProvider.possibleImpersonation()
        domainBlocklist?.match(from.address.orEmpty())?.kind == BlocklistKind.THREAT ->
            resourceProvider.senderOnThreatList()
        else -> null
    }

    private fun getMessagePreview(message: LocalMessage): CharSequence {
        val snippet = getPreview(message)
        if (message.subject.isNullOrEmpty() && snippet != null) {
            return snippet
        }

        return SpannableStringBuilder().apply {
            val displaySubject = getMessageSubject(message)
            append(displaySubject)

            if (snippet != null) {
                append('\n')
                append(snippet)
            }
        }
    }

    private fun getPreview(message: LocalMessage): String? {
        val previewType = message.previewType ?: error("previewType == null")
        return when (previewType) {
            PreviewType.NONE, PreviewType.ERROR -> null
            PreviewType.TEXT -> message.preview
            PreviewType.ENCRYPTED -> resourceProvider.previewEncrypted()
        }
    }

    private fun buildMessageSummary(sender: String?, subject: String): CharSequence {
        return if (sender == null) {
            subject
        } else {
            SpannableStringBuilder().apply {
                append(sender)
                append(" ")
                append(subject)
            }
        }
    }

    private fun getMessageSubject(message: Message): String {
        val subject = message.subject.orEmpty()
        return subject.ifEmpty { resourceProvider.noSubject() }
    }

    @Suppress("ReturnCount")
    private fun getMessageSender(message: Message, isFromSelf: Boolean): Address {
        val messageListPreferences = messageListPreferencesManager.getConfig()
        val localContactRepository = if (messageListPreferences.isShowContactName) contactRepository else null

        val fromAddresses = message.from
        if (!fromAddresses.isNullOrEmpty()) {
            if (!isFromSelf) {
                val firstFrom = fromAddresses.first()
                val personal = MessageHelper.toFriendly(
                    firstFrom,
                    messageListPreferences.isShowCorrespondentNames,
                    messageListPreferences.isChangeContactNameColor,
                    messageListPreferences.contactNameColor,
                    localContactRepository,
                ).toString()
                return Address(firstFrom.address, personal)
            }
        }

        if (isFromSelf) {
            // show To: if the message was sent from me
            val recipients = message.getRecipients(Message.RecipientType.TO)
            if (!recipients.isNullOrEmpty()) {
                val firstRecipient = recipients.first()
                val recipientDisplayName = MessageHelper.toFriendly(
                    address = recipients.first(),
                    isShowCorrespondentNames = messageListPreferences
                        .isShowCorrespondentNames,
                    isChangeContactNameColor = messageListPreferences
                        .isChangeContactNameColor,
                    contactNameColor = messageListPreferences.contactNameColor,
                    contactRepository = localContactRepository,
                ).toString()
                val personal = resourceProvider.recipientDisplayName(recipientDisplayName)
                return Address(firstRecipient.address, personal)
            }
        }

        return Address("no.sender@example.com", resourceProvider.noSender())
    }
}
