package net.thunderbird.app.common.feature.sentcheck

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.testing.TestClock
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

private const val MESSAGE_ID = 7L
private const val MESSAGE_ID_HEADER = "<message@domain.example>"

class SentMailCheckerTest {
    private val accountId = AccountIdFactory.create()
    private val clock = TestClock(Instant.fromEpochMilliseconds(1_000_000_000_000))
    private val records = FakeSentMailRecords()
    private val mailbox = FakeSentMailbox()
    private val notifier = FakeSentMailNotifier()
    private val testSubject = SentMailChecker(
        records = records,
        mailbox = mailbox,
        notifier = notifier,
        clock = clock,
        logger = TestLogger(),
    )

    @Test
    fun `a message the server accepted should need no more checking`() {
        queueMessage()

        val needsChecking = testSubject.onAccepted(accountId, MESSAGE_ID)

        assertThat(needsChecking).isEqualTo(false)
        assertThat(records.all()).isEmpty()
        assertThat(testSubject.timeUntilNextCheck()).isNull()
    }

    @Test
    fun `a message should not be checked before its time`() {
        queueMessage()
        clock.advanceTimeBy(FIRST_CHECK_DELAY - 1.minutes)

        testSubject.check()

        assertThat(notifier.notified).isEmpty()
        assertThat(testSubject.timeUntilNextCheck()).isEqualTo(1.minutes)
    }

    @Test
    fun `a message waiting in the Outbox should be sent by the check without a notification`() {
        queueMessage()
        mailbox.places = setOf(MailPlace.OUTBOX)
        mailbox.onSendOutbox = {
            mailbox.places = emptySet()
            testSubject.onAccepted(accountId, MESSAGE_ID)
        }

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a message still in the Outbox without a known failure should be reported at once and only once`() {
        queueMessage()
        mailbox.places = setOf(MailPlace.OUTBOX)

        checkAfter(FIRST_CHECK_DELAY)
        checkAfter(PATIENCE)

        assertThat(notifier.notified).containsExactly(SentMailProblem.WAITING_IN_OUTBOX)
    }

    @Test
    fun `a failure the user was told about should be repeated only after an hour`() {
        queueMessage()
        mailbox.places = setOf(MailPlace.OUTBOX_AFTER_FAILURE)

        checkAfter(FIRST_CHECK_DELAY)
        val notifiedAtFirst = notifier.notified.toList()
        checkAfter(PATIENCE - FIRST_CHECK_DELAY)

        assertThat(notifiedAtFirst).isEmpty()
        assertThat(notifier.notified).containsExactly(SentMailProblem.WAITING_IN_OUTBOX)
    }

    @Test
    fun `a message still being sent should not be reported yet`() {
        queueMessage()
        mailbox.places = setOf(MailPlace.OUTBOX)
        mailbox.hasSendAttemptEnded = false

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
        assertThat(testSubject.timeUntilNextCheck()).isEqualTo(FIRST_CHECK_DELAY)
    }

    @Test
    fun `the notification should go away when the message is sent after all`() {
        queueMessage()
        mailbox.places = setOf(MailPlace.OUTBOX)
        checkAfter(FIRST_CHECK_DELAY)

        testSubject.onAccepted(accountId, MESSAGE_ID)

        assertThat(notifier.cancelled).containsExactly(MESSAGE_ID)
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a message in a folder that does not exist should be moved to Drafts and reported`() {
        // What happened to mail sent while the Outbox was not cached, from 2026-09-03 to 2026-12-11.
        queueMessage()
        mailbox.places = setOf(MailPlace.NO_FOLDER)
        mailbox.onRecover = { mailbox.places = setOf(MailPlace.DRAFTS) }

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).containsExactly(SentMailProblem.MOVED_TO_DRAFTS)
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a message that is nowhere should be reported as missing`() {
        queueMessage()
        mailbox.places = emptySet()

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).containsExactly(SentMailProblem.MISSING)
    }

    @Test
    fun `a message the user withdrew should not be reported as missing`() {
        queueMessage()
        mailbox.places = emptySet()

        testSubject.onWithdrawn(accountId, MESSAGE_ID)
        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
    }

    @Test
    fun `a message accepted while it is being looked for should not be reported`() {
        queueMessage()
        mailbox.places = emptySet()
        mailbox.onFind = { testSubject.onAccepted(accountId, MESSAGE_ID) }

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
    }

    @Test
    fun `a copy in Sent should settle a message the server files itself`() {
        mailbox.filesSentCopy = true
        queueMessage()
        testSubject.onAccepted(accountId, MESSAGE_ID)
        mailbox.onSyncSent = { mailbox.places = setOf(MailPlace.ELSEWHERE) }

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a message that got the local ID of an earlier one should not replace its record`() {
        mailbox.filesSentCopy = true
        queueMessage()
        testSubject.onAccepted(accountId, MESSAGE_ID)

        testSubject.onQueued(accountId, MESSAGE_ID, "<later@domain.example>", "Later")
        testSubject.onWithdrawn(accountId, MESSAGE_ID)

        assertThat(records.all().map { it.messageIdHeader }).containsExactly(MESSAGE_ID_HEADER)
    }

    @Test
    fun `a missing copy in Sent should be reported only after an hour`() {
        mailbox.filesSentCopy = true
        queueMessage()
        testSubject.onAccepted(accountId, MESSAGE_ID)

        checkAfter(FIRST_CHECK_DELAY)
        val notifiedAtFirst = notifier.notified.toList()
        checkAfter(PATIENCE)

        assertThat(notifiedAtFirst).isEmpty()
        assertThat(notifier.notified).containsExactly(SentMailProblem.NO_COPY_IN_SENT)
    }

    @Test
    fun `a missing copy should never be reported from a Sent folder that could not be synced`() {
        mailbox.filesSentCopy = true
        mailbox.isSentSynced = false
        queueMessage()
        testSubject.onAccepted(accountId, MESSAGE_ID)

        checkAfter(FIRST_CHECK_DELAY)
        repeat(24) { checkAfter(1.hours) }

        assertThat(notifier.notified).isEmpty()
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a message of a removed account should be forgotten`() {
        queueMessage()
        mailbox.hasAccount = false

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).isEmpty()
        assertThat(records.all()).isEmpty()
    }

    @Test
    fun `a store that cannot be read should not keep other messages from being checked`() {
        queueMessage()
        val otherAccountId = AccountIdFactory.create()
        testSubject.onQueued(otherAccountId, MESSAGE_ID, "<other@domain.example>", "Other")
        mailbox.failingAccountId = accountId

        checkAfter(FIRST_CHECK_DELAY)

        assertThat(notifier.notified).containsExactly(SentMailProblem.MISSING)
        assertThat(records.all().map { it.accountId }).containsExactly(accountId)
        assertThat(testSubject.timeUntilNextCheck()).isEqualTo(PATIENCE)
    }

    private fun queueMessage() = testSubject.onQueued(accountId, MESSAGE_ID, MESSAGE_ID_HEADER, "Subject")

    private fun checkAfter(duration: Duration) {
        clock.advanceTimeBy(duration)
        testSubject.check()
    }

    private class FakeSentMailRecords : SentMailRecords {
        private val records = linkedMapOf<Pair<AccountId, String>, SentMailRecord>()

        override fun all(): List<SentMailRecord> = records.values.toList()
        override fun save(mail: SentMailRecord) {
            records[mail.accountId to mail.messageIdHeader] = mail
        }

        override fun remove(mail: SentMailRecord) {
            records.remove(mail.accountId to mail.messageIdHeader)
        }
    }

    private class FakeSentMailbox : SentMailbox {
        var places: Set<MailPlace> = emptySet()
        var hasAccount = true
        var filesSentCopy = false
        var hasSendAttemptEnded = true
        var isSentSynced = true
        var failingAccountId: AccountId? = null
        var onFind: () -> Unit = {}
        var onRecover: () -> Unit = {}
        var onSendOutbox: () -> Unit = {}
        var onSyncSent: () -> Unit = {}

        override fun hasAccount(accountId: AccountId): Boolean = hasAccount
        override fun serverFilesSentCopy(accountId: AccountId): Boolean = filesSentCopy

        override fun find(accountId: AccountId, messageIdHeader: String): Set<MailPlace> {
            check(accountId != failingAccountId) { "Database is locked" }
            onFind()
            return places
        }

        override fun recoverStrandedMessages() = onRecover()

        override fun sendOutbox(accountId: AccountId): Boolean {
            onSendOutbox()
            return hasSendAttemptEnded
        }

        override fun syncSentFolder(accountId: AccountId): Boolean {
            onSyncSent()
            return isSentSynced
        }
    }

    private class FakeSentMailNotifier : SentMailNotifier {
        val notified = mutableListOf<SentMailProblem>()
        val cancelled = mutableListOf<Long>()

        override fun notify(mail: SentMailRecord, problem: SentMailProblem) {
            notified += problem
        }

        override fun cancel(mail: SentMailRecord) {
            cancelled += mail.messageId
        }
    }
}
