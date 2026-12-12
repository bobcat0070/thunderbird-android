package com.fsck.k9.ui.messageview

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.Toast
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.internet.MessageExtractor
import com.fsck.k9.mailstore.LocalMessage
import com.fsck.k9.mailstore.hasDmarcFail
import com.fsck.k9.mailstore.senderDomainOf
import com.fsck.k9.message.extractors.SignatureDetails
import com.fsck.k9.message.extractors.findSignatureDetails
import com.fsck.k9.message.extractors.messagePlainText
import com.fsck.k9.ui.R
import net.thunderbird.feature.mail.message.classification.api.MessageClass

/**
 * Offers to save what a sender's signature says about them - phone number, title, company - to the reader's
 * contacts. Read on the device; the contacts app shows the details before anything is saved.
 */
internal object SignatureContact {

    /**
     * Whether the sender's signature is worth offering at all. Never for the reader's own mail, nor for newsletters,
     * whose signatures are a company's, nor for mail the account's server found was not from the domain it claims:
     * a forger's phone number saved under a real sender's name is exactly what a phishing call needs.
     */
    @JvmStatic
    fun mayOffer(
        message: Message,
        isOwnAddress: Boolean,
        authenticationResults: List<String>,
        trustedServerId: String?,
    ): Boolean {
        val senderAddress = message.from?.firstOrNull()?.address ?: return false
        val isNewsletter = message is LocalMessage && message.classification == MessageClass.NEWSLETTER

        return !isOwnAddress && !isNewsletter &&
            !hasDmarcFail(authenticationResults, senderDomainOf(senderAddress), trustedServerId)
    }

    /**
     * Reads the signature of the message's own text. Reads the body, so it belongs off the main thread.
     */
    @JvmStatic
    fun findDetails(message: Message, messageExtractor: MessageExtractor): SignatureDetails? {
        val text = messagePlainText(message, messageExtractor) ?: return null
        return findSignatureDetails(text, message.from?.firstOrNull()?.personal)
    }

    @JvmStatic
    fun text(context: Context, details: SignatureDetails): String {
        val work = listOfNotNull(details.jobTitle, details.company).joinToString(", ")
        val summary = listOfNotNull(details.phone, work.takeIf { it.isNotEmpty() }).joinToString(" · ")
        return context.getString(R.string.message_view_signature_add_to_contacts, summary)
    }

    /**
     * Opens the contacts app on a new or existing contact - the reader picks which - filled in with the sender's
     * name, address and signature details.
     */
    @JvmStatic
    fun addToContacts(context: Context, name: String?, address: String, details: SignatureDetails) {
        val intent = Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
            type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
            name?.takeIf { it.isNotBlank() }?.let { putExtra(ContactsContract.Intents.Insert.NAME, it) }
            putExtra(ContactsContract.Intents.Insert.EMAIL, address)
            details.phone?.let { phone ->
                putExtra(ContactsContract.Intents.Insert.PHONE, phone)
                putExtra(
                    ContactsContract.Intents.Insert.PHONE_TYPE,
                    if (details.isMobile) Phone.TYPE_MOBILE else Phone.TYPE_WORK,
                )
            }
            details.jobTitle?.let { putExtra(ContactsContract.Intents.Insert.JOB_TITLE, it) }
            details.company?.let { putExtra(ContactsContract.Intents.Insert.COMPANY, it) }
        }

        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.message_view_signature_no_contacts_app, Toast.LENGTH_SHORT).show()
        }
    }
}
