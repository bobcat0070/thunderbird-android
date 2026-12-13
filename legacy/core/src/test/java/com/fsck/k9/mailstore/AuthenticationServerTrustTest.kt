package com.fsck.k9.mailstore

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.FakeLegacyAccount
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.common.mail.Protocols
import net.thunderbird.core.preference.storage.StorageProvider
import net.thunderbird.core.testing.TestClock
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test
import org.koin.core.component.inject

@OptIn(ExperimentalTime::class)
class AuthenticationServerTrustTest : K9RobolectricTest() {
    private val storageProvider: StorageProvider by inject()
    private val accountManager = FakeLegacyAccountManager()
    private val clock = TestClock()
    private val testSubject by lazy { DefaultAuthenticationServerTrust(storageProvider, accountManager, clock) }

    @Test
    fun `a server that stamps every message for a day should be learned`() {
        val account = accountOn(Protocols.IMAP, "imap.example.net")

        repeat(20) { testSubject.observe(account, listOf(STAMP)) }
        clock.advanceTimeBy(24.hours)
        testSubject.observe(account, listOf(STAMP))

        assertThat(testSubject.trustedServerId(account)).isEqualTo("mx.example.net")
    }

    @Test
    fun `a name on every message should not be learned before a day has passed`() {
        // A run of forged messages on a server that stamps nothing looks like this at first.
        val account = accountOn(Protocols.IMAP, "imap.example.net")

        repeat(50) { testSubject.observe(account, listOf(FORGED)) }
        clock.advanceTimeBy(23.hours)
        testSubject.observe(account, listOf(FORGED))

        assertThat(testSubject.trustedServerId(account)).isNull()
    }

    @Test
    fun `a name that loses its lead within the day should have to start over`() {
        val account = accountOn(Protocols.IMAP, "imap.example.net")

        repeat(50) { testSubject.observe(account, listOf(FORGED)) }
        clock.advanceTimeBy(12.hours)
        repeat(10) { testSubject.observe(account, emptyList()) }
        repeat(50) { testSubject.observe(account, listOf(FORGED)) }
        clock.advanceTimeBy(12.hours)
        testSubject.observe(account, listOf(FORGED))

        assertThat(testSubject.trustedServerId(account)).isNull()
    }

    @Test
    fun `the time a name took the lead should survive a restart`() {
        val account = accountOn(Protocols.IMAP, "imap.example.net")
        repeat(20) { testSubject.observe(account, listOf(STAMP)) }
        clock.advanceTimeBy(24.hours)
        val afterRestart = DefaultAuthenticationServerTrust(storageProvider, accountManager, clock)

        repeat(20) { afterRestart.observe(account, listOf(STAMP)) }

        assertThat(afterRestart.trustedServerId(account)).isEqualTo("mx.example.net")
    }

    @Test
    fun `a learned name should only be replaced by one that holds the lead for a day`() {
        val account = accountOn(Protocols.IMAP, "imap.example.net")
        repeat(20) { testSubject.observe(account, listOf(STAMP)) }
        clock.advanceTimeBy(24.hours)
        testSubject.observe(account, listOf(STAMP))

        repeat(50) { testSubject.observe(account, listOf(FORGED)) }
        clock.advanceTimeBy(1.hours)
        testSubject.observe(account, listOf(FORGED))

        assertThat(testSubject.trustedServerId(account)).isEqualTo("mx.example.net")
    }

    @Test
    fun `nothing learned should replace the name Gmail is known to write`() {
        val account = accountOn(Protocols.IMAP, "imap.gmail.com")

        repeat(50) { testSubject.observe(account, listOf(FORGED)) }
        clock.advanceTimeBy(48.hours)
        repeat(50) { testSubject.observe(account, listOf(FORGED)) }

        assertThat(testSubject.trustedServerId(account)).isEqualTo("mx.google.com")
    }

    @Test
    fun `nothing should be learned from a server that stamps nothing`() {
        // What a sender-written header looks like on such a server: now and then, and under all sorts of names.
        val account = accountOn(Protocols.IMAP, "imap.example.net")

        repeat(18) { testSubject.observe(account, emptyList()) }
        testSubject.observe(account, listOf("forged.example; dmarc=pass header.from=bank.example"))
        testSubject.observe(account, listOf("forged.example; dmarc=pass header.from=bank.example"))

        assertThat(testSubject.trustedServerId(account)).isNull()
    }

    @Test
    fun `a name should not be learned from too few messages`() {
        val account = accountOn(Protocols.IMAP, "imap.example.net")

        repeat(5) { testSubject.observe(account, listOf(STAMP)) }
        clock.advanceTimeBy(48.hours)
        repeat(5) { testSubject.observe(account, listOf(STAMP)) }

        assertThat(testSubject.trustedServerId(account)).isNull()
    }

    @Test
    fun `Microsoft 365 and Gmail should be trusted from the first message`() {
        assertThat(testSubject.trustedServerId(accountOn(Protocols.GRAPH, "graph.microsoft.com")))
            .isEqualTo(UNNAMED_AUTHENTICATION_SERVER)
        assertThat(testSubject.trustedServerId(accountOn(Protocols.IMAP, "outlook.office365.com")))
            .isEqualTo(UNNAMED_AUTHENTICATION_SERVER)
        assertThat(testSubject.trustedServerId(accountOn(Protocols.IMAP, "imap.gmail.com")))
            .isEqualTo("mx.google.com")
    }

    private fun accountOn(protocol: String, host: String): String {
        val account = FakeLegacyAccount.create(id = AccountIdFactory.create()).copy(
            incomingServerSettings = ServerSettings(
                protocol,
                host,
                993,
                ConnectionSecurity.SSL_TLS_REQUIRED,
                AuthType.PLAIN,
                "username",
                "password",
                null,
            ),
            outgoingServerSettings = ServerSettings(
                Protocols.SMTP,
                host,
                465,
                ConnectionSecurity.SSL_TLS_REQUIRED,
                AuthType.PLAIN,
                "username",
                "password",
                null,
            ),
        )
        accountManager.createSync(account)

        return account.id.toString()
    }

    private companion object {
        const val STAMP = "mx.example.net; dmarc=pass header.from=a.example"
        const val FORGED = "forged.example; dmarc=pass header.from=bank.example"
    }
}
