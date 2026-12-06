package net.thunderbird.app.common.feature.mailboxstorage

import android.content.Context
import android.content.SharedPreferences
import com.fsck.k9.backend.api.StorageQuota
import com.fsck.k9.mailstore.CheckedStorageQuota
import com.fsck.k9.mailstore.MailboxStorageStore
import com.fsck.k9.mailstore.percentUsed
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import net.thunderbird.feature.account.AccountId

/**
 * From this much of the limit on, the mailbox counts as nearly full: close enough that a few large attachments fill
 * it, far enough that there is time to clear some space.
 */
internal const val NEARLY_FULL_PERCENT = 90

/**
 * How often the server is asked. A mailbox fills over weeks, so once a day is plenty.
 */
private val CHECK_INTERVAL = 24.hours

private const val PREFERENCES_NAME = "mailbox_storage"

/**
 * How long a nearly full mailbox stays quiet after a notification, unless it was cleared below the mark in between.
 */
private val NOTIFICATION_INTERVAL = 7.days

/**
 * What the app keeps about each account's storage quota.
 */
internal interface MailboxStorageRecords : MailboxStorageStore {
    /**
     * When the server was last asked, whether or not it reported a quota; `null` when it never was.
     */
    fun checkedAt(accountId: String): Long?

    /**
     * Records the server's answer: [quota] is `null` when it reported none.
     */
    fun save(accountId: String, quota: StorageQuota?, checkedAt: Long)

    /**
     * When the server was last asked, whether or not it answered; `null` when this was never recorded.
     */
    fun askedAt(accountId: String): Long?

    fun setAskedAt(accountId: String, askedAt: Long)

    fun notifiedAt(accountId: String): Long?

    fun setNotifiedAt(accountId: String, notifiedAt: Long?)
}

/**
 * Asks an account's server for its storage quota.
 */
internal fun interface StorageQuotaFetcher {
    /**
     * @return the quota, or `null` when the server does not report one.
     */
    fun fetch(accountId: AccountId): StorageQuota?
}

/**
 * Tells the reader an account's mailbox is nearly full.
 */
internal fun interface MailboxNearlyFullNotifier {
    fun notify(accountId: AccountId, quota: StorageQuota)
}

/**
 * Asks the server for the mailbox's storage quota at most once a day, keeps the answer for the account settings, and
 * notifies when the mailbox is [NEARLY_FULL_PERCENT] full - before mail sent to it starts bouncing.
 */
internal class MailboxStorageChecker(
    private val records: MailboxStorageRecords,
    private val fetcher: StorageQuotaFetcher,
    private val notifier: MailboxNearlyFullNotifier,
    private val clock: Clock,
) {
    fun check(accountId: AccountId) {
        val key = accountId.toString()
        val now = clock.now().toEpochMilliseconds()
        val lastAsked = records.askedAt(key) ?: records.checkedAt(key)
        if (!lastAsked.isOlderThan(CHECK_INTERVAL, now)) return

        // Recorded before asking, so a server that fails the request - one that lists QUOTA but refuses
        // GETQUOTAROOT, say - is asked again the next day rather than on every sync.
        records.setAskedAt(key, now)
        val quota = fetcher.fetch(accountId)
        records.save(key, quota, now)
        when {
            quota == null -> Unit

            quota.percentUsed() < NEARLY_FULL_PERCENT -> records.setNotifiedAt(key, null)

            !records.notifiedAt(key).isOlderThan(NOTIFICATION_INTERVAL, now) -> Unit

            else -> {
                notifier.notify(accountId, quota)
                records.setNotifiedAt(key, now)
            }
        }
    }

    /**
     * Whether a time is at least [interval] before [now], or never was; a time in the future, after the clock was
     * set back, counts as long ago.
     */
    private fun Long?.isOlderThan(interval: Duration, now: Long): Boolean {
        return this == null || now - this !in 0..<interval.inWholeMilliseconds
    }
}

/**
 * Keeps the quotas in shared preferences of their own, keyed by account.
 */
internal class SharedPreferencesMailboxStorageRecords(context: Context) : MailboxStorageRecords {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun latest(accountId: String): CheckedStorageQuota? {
        val used = preferences.getLong(key(accountId, USED), -1)
        val limit = preferences.getLong(key(accountId, LIMIT), -1)
        val checkedAt = checkedAt(accountId)

        return if (checkedAt == null || used < 0 || limit <= 0) {
            null
        } else {
            CheckedStorageQuota(StorageQuota(usedBytes = used, limitBytes = limit), checkedAt)
        }
    }

    override fun checkedAt(accountId: String): Long? = preferences.getLongOrNull(key(accountId, CHECKED_AT))

    override fun save(accountId: String, quota: StorageQuota?, checkedAt: Long) {
        preferences.edit().apply {
            putLong(key(accountId, CHECKED_AT), checkedAt)
            if (quota == null) {
                remove(key(accountId, USED))
                remove(key(accountId, LIMIT))
            } else {
                putLong(key(accountId, USED), quota.usedBytes)
                putLong(key(accountId, LIMIT), quota.limitBytes)
            }
        }.apply()
    }

    override fun askedAt(accountId: String): Long? = preferences.getLongOrNull(key(accountId, ASKED_AT))

    override fun setAskedAt(accountId: String, askedAt: Long) {
        preferences.edit().putLong(key(accountId, ASKED_AT), askedAt).apply()
    }

    override fun notifiedAt(accountId: String): Long? = preferences.getLongOrNull(key(accountId, NOTIFIED_AT))

    override fun setNotifiedAt(accountId: String, notifiedAt: Long?) {
        preferences.edit().apply {
            if (notifiedAt == null) {
                remove(key(accountId, NOTIFIED_AT))
            } else {
                putLong(key(accountId, NOTIFIED_AT), notifiedAt)
            }
        }.apply()
    }

    private fun SharedPreferences.getLongOrNull(key: String): Long? =
        if (contains(key)) getLong(key, 0) else null

    private fun key(accountId: String, name: String) = "$accountId.$name"

    private companion object {
        const val USED = "used"
        const val LIMIT = "limit"
        const val CHECKED_AT = "checkedAt"
        const val ASKED_AT = "askedAt"
        const val NOTIFIED_AT = "notifiedAt"
    }
}
