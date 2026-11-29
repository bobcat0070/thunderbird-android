package net.thunderbird.feature.impersonation.internal

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.feature.impersonation.KnownSenders
import net.thunderbird.feature.impersonation.KnownSendersSource
import net.thunderbird.feature.impersonation.SuspectRecipient

class SuspectRecipientsTest {
    private val knownAddresses = setOf(
        "jane.smith@supplier.example",
        "jordan@freemail.example",
        "billing@northwind.com",
        "team1@supplier.example",
        "riley.park@gmail.com",
    )

    @Test
    fun `misspelled large providers should be taken for a slip`() {
        for (domain in listOf(
            "gmial.com",
            "gmai.com",
            "gmaill.com",
            "gamil.com",
            "gmail.con",
            "gmail.co",
            "gmail.cm",
        )) {
            assertThat(likely("someone@$domain"), domain).isEqualTo("someone@gmail.com")
        }
        assertThat(likely("someone@hotmial.com")).isEqualTo("someone@hotmail.com")
        assertThat(likely("someone@yaho.com")).isEqualTo("someone@yahoo.com")
        assertThat(likely("someone@yahooo.com")).isEqualTo("someone@yahoo.com")
        assertThat(likely("someone@iclould.com")).isEqualTo("someone@icloud.com")
    }

    @Test
    fun `real providers should be left alone`() {
        val domains = listOf("ymail.com", "email.com", "mail.com", "gmail.com", "yahoo.ca", "yahoo.co.uk", "hotmail.fr")
        for (domain in domains) {
            assertThat(likely("someone@$domain"), domain).isNull()
        }
    }

    @Test
    fun `a domain one slip from one the reader writes to should be taken for it`() {
        assertThat(likely("jordan@freemial.example")).isEqualTo("jordan@freemail.example")
        assertThat(likely("billing@northwnd.com")).isEqualTo("billing@northwind.com")
        assertThat(likely("billing@north-wind.com")).isEqualTo("billing@northwind.com")
        assertThat(likely("billing@northw1nd.com")).isEqualTo("billing@northwind.com")
    }

    @Test
    fun `a domain that sends the reader verified mail should count as known`() {
        assertThat(likely("help@lumenshp.com", verifiedDomains = setOf("lumenshop.com")))
            .isEqualTo("help@lumenshop.com")
        assertThat(likely("help@gmai1.com", verifiedDomains = setOf("gmai1.com"))).isNull()
    }

    @Test
    fun `a subdomain should be kept in the suggestion`() {
        assertThat(likely("billing@mail.northwnd.com")).isEqualTo("billing@mail.northwind.com")
    }

    @Test
    fun `another ending should only count as a slip of a common one`() {
        assertThat(likely("billing@northwind.con")).isEqualTo("billing@northwind.com")
        assertThat(likely("billing@northwind.org")).isNull()
        assertThat(likely("billing@northwind.de")).isNull()
    }

    @Test
    fun `short domains should be left alone`() {
        assertThat(findSuspectRecipient("a@usps.com", setOf("a@ups.com"), emptySet())).isNull()
    }

    @Test
    fun `a name one slip from someone at the same domain should be taken for them`() {
        assertThat(likely("jane.smtih@supplier.example")).isEqualTo("jane.smith@supplier.example")
        assertThat(likely("janesmith@supplier.example")).isEqualTo("jane.smith@supplier.example")
    }

    @Test
    fun `names that are two mailboxes or the same one should be left alone`() {
        assertThat(likely("team2@supplier.example")).isNull()
        assertThat(likely("jane.smith+news@supplier.example")).isNull()
        assertThat(likely("rileypark@gmail.com")).isNull()
        assertThat(likely("jane.smith@othercompany.example")).isNull()
    }

    @Test
    fun `an address the reader has written to should never be asked about`() {
        val known = setOf("someone@gmial.com", "someone@gmail.com")

        assertThat(findSuspectRecipient("someone@gmial.com", known, emptySet())).isNull()
    }

    @Test
    fun `text that is no address should be left alone`() {
        assertThat(likely("gmial.com")).isNull()
        assertThat(likely("someone@localhost")).isNull()
        assertThat(likely("")).isNull()
    }

    @Test
    fun `each suspect address should be reported once`() {
        val testSubject = KnownSendersRecipientChecker(
            KnownSendersSource { KnownSenders(emptyMap(), setOf("Jordan@Freemail.example"), emptySet()) },
        )

        val result = testSubject.check(
            listOf("Jordan@freemial.example", "jordan@freemail.example", " jordan@freemial.example "),
        )

        assertThat(result).containsExactly(SuspectRecipient("jordan@freemial.example", "jordan@freemail.example"))
    }

    @Test
    fun `one slip should be a missing, extra, wrong or swapped letter`() {
        assertThat(isOneSlipApart("gmail", "gmal")).isTrue()
        assertThat(isOneSlipApart("gmail", "gmaiil")).isTrue()
        assertThat(isOneSlipApart("gmail", "gnail")).isTrue()
        assertThat(isOneSlipApart("gmail", "gmial")).isTrue()
        assertThat(isOneSlipApart("gmail", "gmail")).isFalse()
        assertThat(isOneSlipApart("gmail", "gnial")).isFalse()
        assertThat(isOneSlipApart("gmail", "liamg")).isFalse()
        assertThat(isOneSlipApart("aab", "baa")).isFalse()
    }

    private fun likely(address: String, verifiedDomains: Set<String> = emptySet()): String? {
        return findSuspectRecipient(address, knownAddresses, verifiedDomains)?.likelyAddress
    }
}
