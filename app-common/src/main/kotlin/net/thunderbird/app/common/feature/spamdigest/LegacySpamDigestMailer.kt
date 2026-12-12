package net.thunderbird.app.common.feature.spamdigest

import android.app.PendingIntent
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.helper.toCrLf
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.message.MessageBuilder
import com.fsck.k9.message.QuotedTextMode
import com.fsck.k9.message.SimpleMessageBuilder
import com.fsck.k9.message.SimpleMessageFormat
import java.util.Date
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import net.thunderbird.app.common.account.getByUuid
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.feature.spamdigest.SpamDigestMailer

/**
 * Sends the digest straight to the account's server, built the way the composer builds a plain-text message so the
 * privacy settings - hidden time zone, hidden user agent - apply to it as to anything else the user sends.
 *
 * Not through the Outbox: a message queued there is sent after the undo-send pause, by which time the digest's run
 * has finished and Android may have stopped the app, and digests queued there went missing. Sent from within the
 * run, a digest the server did not take fails the run, which is tried again. A Microsoft 365 account files
 * the copy in Sent itself; an IMAP account keeps none, which a report the app writes to the reader can do without.
 */
internal class LegacySpamDigestMailer(
    private val accountManager: LegacyAccountManager,
    private val messagingController: MessagingController,
    private val generalSettingsManager: GeneralSettingsManager,
    private val logger: Logger,
) : SpamDigestMailer {

    override suspend fun sendToSelf(accountId: String, subject: String, body: String) {
        val account = requireNotNull(accountManager.getByUuid(accountId)) { "Account not found" }

        // The user's signature is for mail to other people, not a report the app writes to them.
        val identity = account.identities.first().copy(signatureUse = false)
        val self = Address(identity.email ?: account.email, identity.name)

        val message = buildMessage(identity, self, subject, body)
        messagingController.sendMessageBlocking(account.id, message)
    }

    private suspend fun buildMessage(identity: Identity, recipient: Address, subject: String, body: String) =
        suspendCancellableCoroutine { continuation ->
            val builder = SimpleMessageBuilder.newInstance(logger)
                .setSubject(subject)
                .setSentDate(Date())
                .setHideTimeZone(generalSettingsManager.getConfig().privacy.isHideTimeZone)
                .setTo(listOf(recipient))
                .setIdentity(identity)
                .setMessageFormat(SimpleMessageFormat.TEXT)
                .setText(body.toCrLf())
                .setAttachments(emptyList())
                .setInlineAttachments(emptyMap())
                .setQuotedTextMode(QuotedTextMode.NONE)

            builder.buildAsync(
                object : MessageBuilder.Callback {
                    override fun onMessageBuildSuccess(message: MimeMessage, isDraft: Boolean) {
                        continuation.resume(message)
                    }

                    override fun onMessageBuildCancel() {
                        continuation.cancel()
                    }

                    override fun onMessageBuildException(exception: MessagingException) {
                        continuation.resumeWithException(exception)
                    }

                    override fun onMessageBuildReturnPendingIntent(pendingIntent: PendingIntent, requestCode: Int) {
                        continuation.resumeWithException(
                            IllegalStateException("Building the spam digest asked for user interaction"),
                        )
                    }
                },
            )
        }
}
