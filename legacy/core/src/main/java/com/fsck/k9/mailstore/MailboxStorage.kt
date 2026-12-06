package com.fsck.k9.mailstore

import com.fsck.k9.backend.api.StorageQuota

/**
 * A mailbox's storage quota and when the server reported it.
 *
 * @param checkedAt when the server was asked, in milliseconds since the epoch.
 */
data class CheckedStorageQuota(
    val quota: StorageQuota,
    val checkedAt: Long,
)

/**
 * The storage quota the server last reported for each account. Bound by the app.
 */
fun interface MailboxStorageStore {
    /**
     * @return the last quota, or `null` when the server never reported one.
     */
    fun latest(accountId: String): CheckedStorageQuota?
}

/**
 * How much of [StorageQuota.limitBytes] is used, in whole percent.
 */
fun StorageQuota.percentUsed(): Int = (usedBytes.coerceAtLeast(0).toDouble() * PERCENT / limitBytes).toInt()

/**
 * Counted in floating point: a mailbox over about 92 petabytes would overflow a whole number of bytes times 100, and
 * the numbers are the server's to choose.
 */
private const val PERCENT = 100.0
