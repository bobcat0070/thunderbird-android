package com.fsck.k9.activity.compose

import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message.RecipientType
import com.fsck.k9.mail.internet.MimeMessage
import org.junit.Test

private const val READER = "riley@home.example"
private const val COLLEAGUE = "jordan@work.example"

class BccConfirmationTest : K9RobolectricTest() {
    @Test
    fun `a message that names only others should be a likely blind copy`() {
        assertThat(isLikelyBlindCopy(message(to = listOf(COLLEAGUE)), listOf(READER))).isTrue()
        assertThat(
            isLikelyBlindCopy(message(to = emptyList(), cc = listOf(COLLEAGUE)), listOf(READER)),
        ).isTrue()
    }

    @Test
    fun `a message that names the reader should not be one`() {
        assertThat(isLikelyBlindCopy(message(to = listOf(COLLEAGUE, "Riley@Home.example")), listOf(READER))).isFalse()
        assertThat(
            isLikelyBlindCopy(message(to = listOf(COLLEAGUE), cc = listOf(READER)), listOf(READER)),
        ).isFalse()
    }

    @Test
    fun `other spellings of the reader's address should count as theirs`() {
        assertThat(
            isLikelyBlindCopy(message(to = listOf(COLLEAGUE, "riley+shop@home.example")), listOf(READER)),
        ).isFalse()
        assertThat(
            isLikelyBlindCopy(message(to = listOf(COLLEAGUE, "rileypark@gmail.com")), listOf("riley.park@gmail.com")),
        ).isFalse()
    }

    @Test
    fun `an address the mail server delivered to should count as the reader's`() {
        val message = message(to = listOf("info@club.example")).apply {
            addHeader("Delivered-To", "info@club.example")
        }

        assertThat(isLikelyBlindCopy(message, listOf(READER))).isFalse()
    }

    @Test
    fun `a blind copy the mail server recorded should still be one`() {
        val message = message(to = listOf(COLLEAGUE)).apply { addHeader("Delivered-To", READER) }

        assertThat(isLikelyBlindCopy(message, listOf(READER))).isTrue()
    }

    @Test
    fun `mailing lists should be left alone`() {
        val message = message(to = listOf("dev@lists.example")).apply { addHeader("List-Id", "<dev.lists.example>") }

        assertThat(isLikelyBlindCopy(message, listOf(READER))).isFalse()
    }

    @Test
    fun `the reader's own mail and mail that names nobody else should be left alone`() {
        assertThat(isLikelyBlindCopy(message(to = listOf(COLLEAGUE), from = READER), listOf(READER))).isFalse()
        assertThat(isLikelyBlindCopy(message(to = emptyList()), listOf(READER))).isFalse()
        assertThat(isLikelyBlindCopy(message(to = listOf("sender@work.example")), listOf(READER))).isFalse()
    }

    @Test
    fun `an address the reader said reaches them should be remembered`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        BccConfirmation.rememberReachesReader(context, "Team@Work.example ")
        BccConfirmation.rememberReachesReader(context, "club@home.example")

        assertThat(BccConfirmation.addressesReachingReader(context))
            .containsExactlyInAnyOrder("team@work.example", "club@home.example")
    }

    private fun message(
        to: List<String>,
        cc: List<String> = emptyList(),
        from: String = "sender@work.example",
    ) = MimeMessage().apply {
        setFrom(Address(from))
        setRecipients(RecipientType.TO, to)
        setRecipients(RecipientType.CC, cc)
    }

    private fun MimeMessage.setRecipients(type: RecipientType, addresses: List<String>) {
        if (addresses.isNotEmpty()) addHeader(type.name.lowercase(), addresses.joinToString())
    }
}
