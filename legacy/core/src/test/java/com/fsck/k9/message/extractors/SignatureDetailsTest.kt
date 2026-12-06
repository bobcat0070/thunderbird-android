package com.fsck.k9.message.extractors

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class SignatureDetailsTest {

    @Test
    fun `details follow a closing`() {
        val text = """
            Hi,

            The revised quote is attached.

            Best regards,
            Dana Example
            Head of Purchasing
            Supplier Example Ltd
            Mobile: +1 (555) 010-0199
            www.supplier.example
        """.trimIndent()

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isEqualTo(
            SignatureDetails(
                phone = "+1 (555) 010-0199",
                isMobile = true,
                jobTitle = "Head of Purchasing",
                company = "Supplier Example Ltd",
            ),
        )
    }

    @Test
    fun `details follow a signature separator`() {
        val text = "See you then.\n\n-- \nSam Sample\nOffice manager\nNorthwind Traders\nT: 020 7946 0958\n"

        val result = findSignatureDetails(text, senderName = "Sam Sample")

        assertThat(result).isEqualTo(
            SignatureDetails(
                phone = "020 7946 0958",
                isMobile = false,
                jobTitle = "Office manager",
                company = "Northwind Traders",
            ),
        )
    }

    @Test
    fun `quoted earlier mail is not the sender's signature`() {
        val text = """
            Thanks, will do.

            On Mon, 1 Dec 2026 at 10:00, Other Person <other@example.com> wrote:
            > Best regards,
            > Other Person
            > Tel: +44 20 7946 0000
        """.trimIndent()

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }

    @Test
    fun `fax number is not the phone number`() {
        val text = "Regards,\nDana Example\nFax: +1 555 010 0100\nPhone: +1 555 010 0199"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result?.phone).isEqualTo("+1 555 010 0199")
    }

    @Test
    fun `numbers inside sentences are not phone numbers`() {
        val text = "Thanks,\nDana Example\nOrder 4417 8890 12 ships on 2026-12-08"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }

    @Test
    fun `date is not a phone number`() {
        val text = "Cheers,\nDana\n12/05/2026"

        val result = findSignatureDetails(text, senderName = "Dana")

        assertThat(result).isNull()
    }

    @Test
    fun `message without a signature has no details`() {
        val text = "Can you call me back at 555 0100 2233 when you are free? It is about the invoice."

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }

    @Test
    fun `title on its own is no details`() {
        val text = "Best,\nDana Example\nHead of Purchasing"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }

    @Test
    fun `company is found by its legal form`() {
        val text = "Kind regards,\nDana Example\nContoso GmbH\n+49 30 901820"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isEqualTo(
            SignatureDetails(phone = "+49 30 901820", isMobile = false, jobTitle = null, company = "Contoso GmbH"),
        )
    }

    @Test
    fun `signature is found by the sender's name without a closing`() {
        val text = "Let me know.\nDana Example\nAccount Director\nFabrikam Inc.\nm. 555-010-0199"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isEqualTo(
            SignatureDetails(
                phone = "555-010-0199",
                isMobile = true,
                jobTitle = "Account Director",
                company = "Fabrikam Inc.",
            ),
        )
    }

    @Test
    fun `message whose own text is very long is not read for a signature`() {
        val text = "Report follows.\n" + "Line of the report.\n".repeat(5_000) +
            "Best regards,\nDana Example\nTel: +1 555 010 0199"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }

    @Test
    fun `long quoted thread below a short message does not stop the signature being read`() {
        val text = "Thanks!\n\nBest regards,\nDana Example\nTel: +1 555 010 0199\n\n" +
            "On Mon, 1 Dec 2026 at 10:00, Other Person <other@example.com> wrote:\n" +
            "> Earlier mail.\n".repeat(10_000)

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result?.phone).isEqualTo("+1 555 010 0199")
    }

    @Test
    fun `phone pattern is not run over a long line`() {
        val text = "Regards,\nDana Example\nTel: " + "1 ".repeat(5_000) + "x"

        val result = findSignatureDetails(text, senderName = "Dana Example")

        assertThat(result).isNull()
    }
}
