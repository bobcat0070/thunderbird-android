package net.thunderbird.app.common.feature.spamdigest

import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import com.fsck.k9.mail.Message
import com.fsck.k9.mailstore.authenticationResultsHeaderName
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.spamdigest.SpamArrivalListener

private const val LOG_TAG = "SpamAlert"

/**
 * Passes each new message a sync brings into an account's spam folder on to the spam alert.
 *
 * Runs on the sync thread, once per new unread message, so it only looks the message up in what is already stored.
 */
internal class SpamArrivalMessagingListener(
    private val accountManager: LegacyAccountManager,
    private val messageStoreManager: MessageStoreManager,
    private val spamSenderAssessor: SpamSenderAssessor,
    private val spamArrivalListener: SpamArrivalListener,
    private val clock: Clock,
    private val logger: Logger,
) : SimpleMessagingListener() {

    override fun synchronizeMailboxNewMessage(accountId: AccountId, folderServerId: String, message: Message) {
        val spamFolderId = accountManager.findById(accountId)?.spamFolderId ?: return
        val messageStore = messageStoreManager.getMessageStore(accountId)
        if (messageStore.getFolderId(folderServerId) != spamFolderId) return

        try {
            val headerName = authenticationResultsHeaderName()
            val authenticationResults = messageStore.getHeaders(spamFolderId, message.uid, setOf(headerName))
                .filter { it.name.equals(headerName, ignoreCase = true) }
                .map { it.value }
            val receivedAt = (message.internalDate ?: message.sentDate)
                ?.let { Instant.fromEpochMilliseconds(it.time) }
                ?: clock.now()

            val spamMessage = spamSenderAssessor.assess(
                accountId = accountId.toString(),
                sender = message.from?.firstOrNull(),
                subject = message.subject,
                receivedAt = receivedAt,
                authenticationResults = authenticationResults,
                recipientAddresses = sequenceOf(Message.RecipientType.TO, Message.RecipientType.CC)
                    .flatMap { type -> message.getRecipients(type).orEmpty().asSequence() }
                    .mapNotNull { it.address }
                    .toList(),
            )

            spamArrivalListener.onSpamArrived(
                accountId.toString(),
                LegacyFolderIdFactory.toLegacyId(spamFolderId),
                message.uid,
                spamMessage,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // An alert that cannot be worked out must never fail the sync it rides on.
            logger.warn(LOG_TAG) { "Could not check spam for an alert: ${e::class.simpleName}" }
        }
    }
}
