package net.thunderbird.app.common.feature.sentcheck

import app.k9mail.legacy.message.controller.SimpleMessagingListener
import com.fsck.k9.mail.Message
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.LegacyMessageIdFactory
import net.thunderbird.feature.mail.message.MessageId

private const val LOG_TAG = "SentCheck"

/**
 * Puts mail on record for the [SentMailChecker] as it is sent, and off it once there is nothing left to check.
 */
internal class SentCheckMessagingListener(
    private val checker: SentMailChecker,
    private val scheduler: SentCheckScheduler,
    private val logger: Logger,
) : SimpleMessagingListener() {

    override fun messageQueuedForSending(accountId: AccountId, messageId: MessageId, message: Message) = guarded {
        val messageIdHeader = message.messageId ?: return@guarded
        checker.onQueued(accountId, messageId.toLegacyId(), messageIdHeader, message.subject)
        scheduler.schedule()
    }

    override fun messageAcceptedByServer(accountId: AccountId, messageId: MessageId) = guarded {
        if (checker.onAccepted(accountId, messageId.toLegacyId())) scheduler.schedule()
    }

    override fun messageWithdrawnFromOutbox(accountId: AccountId, messageId: MessageId) = guarded {
        checker.onWithdrawn(accountId, messageId.toLegacyId())
    }

    /**
     * The checker keeps messages by their database row, which is unique within the account the calls name.
     */
    private fun MessageId.toLegacyId(): Long = LegacyMessageIdFactory.toLegacyId(this)

    /**
     * Runs inside sending itself, where an exception would keep a message from being sent or have it sent twice.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            logger.warn(LOG_TAG, e) { "Could not keep track of a sent message" }
        }
    }
}
