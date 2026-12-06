package com.fsck.k9.mail.store.imap

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class QuotaResponseTest {
    @Test
    fun `storage usage and limit are read from the QUOTA response`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTAROOT INBOX \"\"",
            "* QUOTA \"\" (STORAGE 13631488 15728640)",
            "1 OK Success",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isEqualTo(ImapStorageQuota(usedKibibytes = 13631488, limitKibibytes = 15728640))
    }

    @Test
    fun `storage is found among other resources`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTAROOT INBOX \"User quota\"",
            "* QUOTA \"User quota\" (MESSAGE 12 1000 STORAGE 512 1024)",
            "1 OK GETQUOTAROOT completed",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isEqualTo(ImapStorageQuota(usedKibibytes = 512, limitKibibytes = 1024))
    }

    @Test
    fun `quota without a storage resource is no storage quota`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTAROOT INBOX \"\"",
            "* QUOTA \"\" (MESSAGE 12 1000)",
            "1 OK GETQUOTAROOT completed",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isNull()
    }

    @Test
    fun `mailbox without a quota root has no quota`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTAROOT INBOX",
            "1 OK GETQUOTAROOT completed",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isNull()
    }

    @Test
    fun `limit of zero is no quota`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTA \"\" (STORAGE 10 0)",
            "1 OK GETQUOTAROOT completed",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isNull()
    }

    @Test
    fun `numbers too large to count in bytes are no quota`() {
        val responses = ImapResponseHelper.createImapResponseList(
            "* QUOTA \"\" (STORAGE 512 9223372036854775807)",
            "1 OK GETQUOTAROOT completed",
        )

        val result = parseStorageQuota(responses)

        assertThat(result).isNull()
    }
}
