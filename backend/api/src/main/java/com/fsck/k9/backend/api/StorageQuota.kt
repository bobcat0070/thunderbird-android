package com.fsck.k9.backend.api

/**
 * How much of its storage limit a mailbox uses, as the server reports it.
 *
 * @param usedBytes the storage in use.
 * @param limitBytes the most the server lets the mailbox hold; mail sent to a mailbox at its limit bounces.
 */
data class StorageQuota(
    val usedBytes: Long,
    val limitBytes: Long,
)
