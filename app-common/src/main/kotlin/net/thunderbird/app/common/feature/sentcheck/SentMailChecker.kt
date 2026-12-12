package net.thunderbird.app.common.feature.sentcheck

import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.account.AccountId

private const val LOG_TAG = "SentCheck"

/**
 * How long a message may take before it is looked for: well past undo send and a slow upload, and soon enough that the
 * user still remembers writing it.
 */
internal val FIRST_CHECK_DELAY = 5.minutes

/**
 * How long to wait before speaking up about something the user may know already, or that may still sort itself out.
 */
internal val PATIENCE = 1.hours

/**
 * How long a copy is looked for in Sent while the folder cannot be synced, as when the device is offline.
 */
internal val COPY_SEARCH_LIMIT = 1.days

/**
 * How long a message still waiting in the Outbox is kept on record after the user was told about it.
 */
private val RECORD_LIFETIME = 30.days

/**
 * Where a message was found, by its Message-ID.
 */
internal enum class MailPlace {
    OUTBOX,

    /**
     * In the Outbox after an attempt that failed, which the app showed a notification about at the time.
     */
    OUTBOX_AFTER_FAILURE,
    DRAFTS,
    ELSEWHERE,

    /**
     * In a folder that does not exist, where it is neither sent nor shown.
     */
    NO_FOLDER,
}

/**
 * What is wrong with a message the user sent.
 */
internal enum class SentMailProblem {
    WAITING_IN_OUTBOX,
    MOVED_TO_DRAFTS,
    MISSING,
    NO_COPY_IN_SENT,
}

/**
 * What the check needs to know about the stored mail, and what it can do about it.
 */
internal interface SentMailbox {
    fun hasAccount(accountId: AccountId): Boolean

    /**
     * Whether the server puts a copy of sent mail in Sent, which shows that it really processed the message.
     */
    fun serverFilesSentCopy(accountId: AccountId): Boolean

    fun find(accountId: AccountId, messageIdHeader: String): Set<MailPlace>

    /**
     * Moves messages stranded in a folder that does not exist to Drafts.
     */
    fun recoverStrandedMessages()

    /**
     * Tries to send what is in the Outbox, and waits for it.
     *
     * @return whether the attempt ended; `false` when it is still going on.
     */
    fun sendOutbox(accountId: AccountId): Boolean

    /**
     * @return whether the Sent folder is up to date now.
     */
    fun syncSentFolder(accountId: AccountId): Boolean
}

/**
 * Tells the user about a message that was not sent.
 */
internal interface SentMailNotifier {
    fun notify(mail: SentMailRecord, problem: SentMailProblem)
    fun cancel(mail: SentMailRecord)
}

/**
 * Makes sure mail the user sent really went out, and tells them when it did not.
 *
 * A message is put on record when the user sends it, apart from the Outbox, so that a fault in how the Outbox is
 * stored or sent cannot hide that the message is missing. It is off the record once the server accepted it or, where
 * the server files sent mail itself, once that copy is in Sent.
 */
@Suppress("TooManyFunctions")
internal class SentMailChecker(
    private val records: SentMailRecords,
    private val mailbox: SentMailbox,
    private val notifier: SentMailNotifier,
    private val clock: Clock,
    private val logger: Logger,
) {
    /**
     * Guards the records only. A check waits for the thread that sends, which reports here what it sent, so neither
     * may wait for the other.
     */
    private val recordsLock = Any()
    private val checkLock = Any()

    fun onQueued(accountId: AccountId, messageId: Long, messageIdHeader: String, subject: String?) {
        val now = clock.now()
        val mail = SentMailRecord(
            accountId = accountId,
            messageId = messageId,
            messageIdHeader = messageIdHeader,
            subject = subject,
            queuedAt = now,
            nextCheckAt = now + FIRST_CHECK_DELAY,
        )
        synchronized(recordsLock) { records.save(mail) }
    }

    /**
     * @return whether the message still needs checking.
     */
    fun onAccepted(accountId: AccountId, messageId: Long): Boolean {
        val needsCopy = mailbox.serverFilesSentCopy(accountId)
        val now = clock.now()
        val mail = synchronized(recordsLock) {
            val mail = findWaiting(accountId, messageId) ?: return false
            if (needsCopy) {
                records.save(mail.copy(acceptedAt = now, nextCheckAt = now + FIRST_CHECK_DELAY, isReported = false))
            } else {
                records.remove(mail)
            }
            mail
        }
        if (mail.isReported) notifier.cancel(mail)

        return needsCopy
    }

    /**
     * The user deleted the message from the Outbox or took it back, so it is not supposed to be sent.
     */
    fun onWithdrawn(accountId: AccountId, messageId: Long) {
        val mail = synchronized(recordsLock) {
            val mail = findWaiting(accountId, messageId) ?: return
            records.remove(mail)
            mail
        }
        if (mail.isReported) notifier.cancel(mail)
    }

    /**
     * The record of the message that has this ID in the Outbox now. One the server accepted has left it, and its ID
     * may have gone to another message.
     */
    private fun findWaiting(accountId: AccountId, messageId: Long): SentMailRecord? = records.all()
        .filter { it.accountId == accountId && it.messageId == messageId && it.acceptedAt == null }
        .maxByOrNull { it.queuedAt }

    /**
     * How long until a message needs checking; `null` when none does.
     */
    fun timeUntilNextCheck(): Duration? {
        val nextCheckAt = records.all().mapNotNull { it.nextCheckAt }.minOrNull() ?: return null

        // At most an hour, so that a clock that was set back does not put the check off for long.
        return (nextCheckAt - clock.now()).coerceIn(Duration.ZERO, PATIENCE)
    }

    /**
     * Checks on the messages that are due. Waits for sending and syncing, so it can take minutes.
     */
    @Suppress("TooGenericExceptionCaught")
    fun check() = synchronized(checkLock) {
        val now = clock.now()
        val sendAttempts = mutableMapOf<AccountId, Boolean>()
        for (mail in records.all()) {
            val isDue = mail.nextCheckAt?.let { it <= now } ?: (now - mail.queuedAt > RECORD_LIFETIME)
            if (!isDue) continue

            try {
                check(mail, sendAttempts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(LOG_TAG, e) { "Could not check on a sent message" }
                postpone(mail)
            }
        }
    }

    private fun check(mail: SentMailRecord, sendAttempts: MutableMap<AccountId, Boolean>) {
        when {
            mail.nextCheckAt == null || !mailbox.hasAccount(mail.accountId) -> removeUnlessChanged(mail)
            mail.acceptedAt != null -> checkForCopy(mail, mail.acceptedAt)
            else -> checkSending(mail, sendAttempts)
        }
    }

    private fun checkSending(mail: SentMailRecord, sendAttempts: MutableMap<AccountId, Boolean>) {
        val placesBefore = mailbox.find(mail.accountId, mail.messageIdHeader)
        val hasAttemptEnded = if (placesBefore.any { it.isOutbox }) {
            sendAttempts.getOrPut(mail.accountId) { mailbox.sendOutbox(mail.accountId) }
        } else {
            true
        }
        if (MailPlace.NO_FOLDER in placesBefore) mailbox.recoverStrandedMessages()

        // Everything below acts only if the record is unchanged: the message may have been sent, deleted or taken
        // back while it was looked for.
        val places = mailbox.find(mail.accountId, mail.messageIdHeader)
        when {
            places.any { it.isOutbox } -> {
                val isFailureKnown = MailPlace.OUTBOX_AFTER_FAILURE in places
                reportWaiting(mail, canWait = isFailureKnown || !hasAttemptEnded)
            }

            MailPlace.DRAFTS in places -> report(mail, SentMailProblem.MOVED_TO_DRAFTS)

            // In Trash, or somewhere else the user put it.
            MailPlace.ELSEWHERE in places -> removeUnlessChanged(mail)

            else -> report(mail, SentMailProblem.MISSING)
        }
    }

    private fun reportWaiting(mail: SentMailRecord, canWait: Boolean) {
        val now = clock.now()
        val patienceEndsAt = mail.queuedAt + PATIENCE
        if (canWait && now < patienceEndsAt) {
            replaceUnlessChanged(mail, mail.copy(nextCheckAt = minOf(now + FIRST_CHECK_DELAY, patienceEndsAt)))
        } else if (replaceUnlessChanged(mail, mail.copy(nextCheckAt = null, isReported = true))) {
            // Stays on record so that the notification goes away when the message is sent after all.
            notifier.notify(mail, SentMailProblem.WAITING_IN_OUTBOX)
        }
    }

    private fun checkForCopy(mail: SentMailRecord, acceptedAt: Instant) {
        if (hasCopy(mail)) {
            removeUnlessChanged(mail)
            return
        }

        val isSynced = mailbox.syncSentFolder(mail.accountId)
        val age = clock.now() - acceptedAt
        when {
            hasCopy(mail) -> removeUnlessChanged(mail)

            isSynced && age >= PATIENCE -> report(mail, SentMailProblem.NO_COPY_IN_SENT)

            // Nothing can be said about a folder that could not be read.
            age >= COPY_SEARCH_LIMIT -> removeUnlessChanged(mail)

            else -> postpone(mail)
        }
    }

    private fun hasCopy(mail: SentMailRecord): Boolean =
        MailPlace.ELSEWHERE in mailbox.find(mail.accountId, mail.messageIdHeader)

    private fun report(mail: SentMailRecord, problem: SentMailProblem) {
        if (removeUnlessChanged(mail)) notifier.notify(mail, problem)
    }

    private fun postpone(mail: SentMailRecord) {
        val now = clock.now()
        if (now - mail.queuedAt > RECORD_LIFETIME) {
            removeUnlessChanged(mail)
        } else {
            replaceUnlessChanged(mail, mail.copy(nextCheckAt = now + PATIENCE))
        }
    }

    private fun replaceUnlessChanged(mail: SentMailRecord, replacement: SentMailRecord): Boolean =
        ifUnchanged(mail) { records.save(replacement) }

    private fun removeUnlessChanged(mail: SentMailRecord): Boolean = ifUnchanged(mail) { records.remove(mail) }

    private fun ifUnchanged(mail: SentMailRecord, change: () -> Unit): Boolean = synchronized(recordsLock) {
        val isUnchanged = mail in records.all()
        if (isUnchanged) change()
        isUnchanged
    }

    private val MailPlace.isOutbox: Boolean
        get() = this == MailPlace.OUTBOX || this == MailPlace.OUTBOX_AFTER_FAILURE
}
