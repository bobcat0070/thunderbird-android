package net.thunderbird.app.common.feature.mailboxstorage

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import com.fsck.k9.backend.api.StorageQuota
import com.fsck.k9.mailstore.CheckedStorageQuota
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

private const val GIGABYTE = 1_000_000_000L

class MailboxStorageCheckerTest {
    private val accountId = AccountIdFactory.create()
    private val clock = FakeClock(Instant.fromEpochMilliseconds(1_000_000_000_000))
    private val records = FakeMailboxStorageRecords()
    private val notifier = FakeNotifier()
    private var serverQuota: StorageQuota? = quota(usedGigabytes = 5)
    private var serverFailure: Exception? = null
    private var fetches = 0
    private val testSubject = MailboxStorageChecker(
        records = records,
        fetcher = {
            fetches++
            serverFailure?.let { throw it }
            serverQuota
        },
        notifier = notifier,
        clock = clock,
    )

    @Test
    fun `quota is kept for the account settings`() {
        testSubject.check(accountId)

        assertThat(records.latest(accountId.toString())).isEqualTo(
            CheckedStorageQuota(quota(usedGigabytes = 5), checkedAt = clock.now().toEpochMilliseconds()),
        )
        assertThat(notifier.notified).isEmpty()
    }

    @Test
    fun `server is asked at most once a day`() {
        testSubject.check(accountId)
        clock.advance(23.hours)
        testSubject.check(accountId)
        clock.advance(1.hours)
        testSubject.check(accountId)

        assertThat(fetches).isEqualTo(2)
    }

    @Test
    fun `server without a quota is not asked again the same day`() {
        serverQuota = null

        testSubject.check(accountId)
        clock.advance(1.hours)
        testSubject.check(accountId)

        assertThat(fetches).isEqualTo(1)
        assertThat(records.latest(accountId.toString())).isNull()
    }

    @Test
    fun `server that refuses the request is not asked again the same day`() {
        serverFailure = IllegalStateException("GETQUOTAROOT refused")

        assertFailure { testSubject.check(accountId) }.isInstanceOf<IllegalStateException>()
        clock.advance(1.hours)
        testSubject.check(accountId)

        assertThat(fetches).isEqualTo(1)
    }

    @Test
    fun `quota is kept when asking again fails`() {
        testSubject.check(accountId)
        val checkedAt = clock.now().toEpochMilliseconds()
        serverFailure = IllegalStateException("GETQUOTAROOT refused")
        clock.advance(1.days)

        assertFailure { testSubject.check(accountId) }.isInstanceOf<IllegalStateException>()

        assertThat(records.latest(accountId.toString()))
            .isEqualTo(CheckedStorageQuota(quota(usedGigabytes = 5), checkedAt))
    }

    @Test
    fun `nearly full mailbox notifies`() {
        serverQuota = quota(usedGigabytes = 9)

        testSubject.check(accountId)

        assertThat(notifier.notified).containsExactly(quota(usedGigabytes = 9))
    }

    @Test
    fun `nearly full mailbox notifies again only after a week`() {
        serverQuota = quota(usedGigabytes = 9)

        testSubject.check(accountId)
        clock.advance(6.days)
        testSubject.check(accountId)
        clock.advance(1.days)
        testSubject.check(accountId)

        assertThat(notifier.notified).containsExactly(quota(usedGigabytes = 9), quota(usedGigabytes = 9))
    }

    @Test
    fun `mailbox cleared below the mark notifies as soon as it fills up again`() {
        serverQuota = quota(usedGigabytes = 9)
        testSubject.check(accountId)
        clock.advance(1.days)
        serverQuota = quota(usedGigabytes = 5)
        testSubject.check(accountId)
        clock.advance(1.days)
        serverQuota = quota(usedGigabytes = 10)

        testSubject.check(accountId)

        assertThat(notifier.notified).containsExactly(quota(usedGigabytes = 9), quota(usedGigabytes = 10))
    }

    private fun quota(usedGigabytes: Long) =
        StorageQuota(usedBytes = usedGigabytes * GIGABYTE, limitBytes = 10 * GIGABYTE)
}

private class FakeClock(private var now: Instant) : Clock {
    override fun now(): Instant = now

    fun advance(duration: Duration) {
        now += duration
    }
}

private class FakeNotifier : MailboxNearlyFullNotifier {
    val notified = mutableListOf<StorageQuota>()

    override fun notify(accountId: AccountId, quota: StorageQuota) {
        notified += quota
    }
}

private class FakeMailboxStorageRecords : MailboxStorageRecords {
    private val quotas = mutableMapOf<String, StorageQuota?>()
    private val checkedAt = mutableMapOf<String, Long>()
    private val notifiedAt = mutableMapOf<String, Long>()
    private val askedAt = mutableMapOf<String, Long>()

    override fun latest(accountId: String): CheckedStorageQuota? {
        val quota = quotas[accountId] ?: return null
        return CheckedStorageQuota(quota, checkedAt.getValue(accountId))
    }

    override fun checkedAt(accountId: String): Long? = checkedAt[accountId]

    override fun save(accountId: String, quota: StorageQuota?, checkedAt: Long) {
        quotas[accountId] = quota
        this.checkedAt[accountId] = checkedAt
    }

    override fun askedAt(accountId: String): Long? = askedAt[accountId]

    override fun setAskedAt(accountId: String, askedAt: Long) {
        this.askedAt[accountId] = askedAt
    }

    override fun notifiedAt(accountId: String): Long? = notifiedAt[accountId]

    override fun setNotifiedAt(accountId: String, notifiedAt: Long?) {
        if (notifiedAt == null) this.notifiedAt.remove(accountId) else this.notifiedAt[accountId] = notifiedAt
    }
}
