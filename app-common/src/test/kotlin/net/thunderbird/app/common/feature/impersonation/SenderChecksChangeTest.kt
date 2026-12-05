package net.thunderbird.app.common.feature.impersonation

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.prop
import kotlin.test.Test
import net.thunderbird.feature.impersonation.SenderChecksChange

private const val SERVER = "mx.example.net"
private const val SENDER = "billing@supplier.example"

class SenderChecksChangeTest {

    private val failed = listOf(
        "$SERVER; spf=pass smtp.mailfrom=freemail.example; dkim=none; dmarc=fail header.from=supplier.example",
    )

    @Test
    fun `failing message from a sender whose mail always passed is a change`() {
        val recentMail = listOf(passed(sentAt = 3_000, id = 3), passed(sentAt = 1_000, id = 1), passed(2_000, id = 2))

        val result = senderChecksChange(SENDER, failed, recentMail, SERVER)

        assertThat(result).isEqualTo(
            SenderChecksChange(
                earlierPasses = 3,
                passingSince = 1_000,
                usualSendingDomains = listOf("supplier.example", "mail.supplier.example"),
                sendingDomains = listOf("freemail.example"),
            ),
        )
    }

    @Test
    fun `message that passed is no change`() {
        val thisMessage = passed(sentAt = 4_000, id = 4)
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) }

        val result = senderChecksChange(SENDER, thisMessage.authenticationResults, recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `best guess from a sender whose mail always passed is no change`() {
        val bestGuess = listOf(
            "$SERVER; spf=pass smtp.mailfrom=supplier.example; dmarc=bestguesspass header.from=supplier.example",
        )
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) }

        val result = senderChecksChange(SENDER, bestGuess, recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `DMARC lookup without an answer is no change`() {
        val noAnswer = listOf("$SERVER; spf=none; dkim=error; dmarc=none header.from=supplier.example")
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) }

        val result = senderChecksChange(SENDER, noAnswer, recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `too few earlier passes are no habit`() {
        val recentMail = listOf(passed(sentAt = 1_000, id = 1), passed(sentAt = 2_000, id = 2))

        val result = senderChecksChange(SENDER, failed, recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `sender whose mail failed before has no habit to break`() {
        val earlierFailure = StoredVerdict(
            sentAt = 500,
            authenticationResults = listOf("$SERVER; dkim=none; dmarc=fail header.from=supplier.example; x=5"),
        )
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) } + earlierFailure

        val result = senderChecksChange(SENDER, failed, recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `copies of the message itself are not earlier mail`() {
        val copy = StoredVerdict(sentAt = 4_000, authenticationResults = listOf(failed.single().replace(" ", "\r\n ")))
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) } + copy

        val result = senderChecksChange(SENDER, failed, recentMail, SERVER)

        assertThat(result).isNotNull().prop(SenderChecksChange::earlierPasses).isEqualTo(3)
    }

    @Test
    fun `mail the account's server did not judge is passed over`() {
        val unjudged = StoredVerdict(sentAt = 500, authenticationResults = listOf("other.example; dmarc=fail"))
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) } + unjudged

        val result = senderChecksChange(SENDER, failed, recentMail, SERVER)

        assertThat(result).isNotNull().prop(SenderChecksChange::passingSince).isEqualTo(1_000)
    }

    @Test
    fun `message the account's server did not judge is no change`() {
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) }

        val result = senderChecksChange(SENDER, listOf("forged.example; dmarc=fail"), recentMail, SERVER)

        assertThat(result).isNull()
    }

    @Test
    fun `nothing is a change while the account's server is unknown`() {
        val recentMail = (1..3).map { passed(sentAt = it * 1_000L, id = it) }

        val result = senderChecksChange(SENDER, failed, recentMail, trustedServerId = null)

        assertThat(result).isNull()
    }

    private fun passed(sentAt: Long, id: Int): StoredVerdict {
        val dkimDomain = if (id == 2) "mail.supplier.example" else "supplier.example"
        return StoredVerdict(
            sentAt = sentAt,
            authenticationResults = listOf(
                "$SERVER; dkim=pass header.d=$dkimDomain header.s=s$id; spf=pass smtp.mailfrom=supplier.example; " +
                    "dmarc=pass header.from=supplier.example",
            ),
        )
    }
}
