package com.fsck.k9.mail.store.imap

/**
 * How much of its storage limit a mailbox uses, as the server reports it for the quota root the INBOX counts against.
 *
 * @param usedKibibytes the storage in use, in units of 1024 octets, as RFC 9208 counts the STORAGE resource.
 * @param limitKibibytes the storage limit, in the same units.
 */
data class ImapStorageQuota(
    val usedKibibytes: Long,
    val limitKibibytes: Long,
)
